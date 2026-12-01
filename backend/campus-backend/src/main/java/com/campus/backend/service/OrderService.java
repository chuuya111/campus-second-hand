
package com.campus.backend.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.backend.dto.MerchantOrderResponse;
import com.campus.backend.dto.OrderBuyNowRequest;
import com.campus.backend.dto.OrderCreateRequest;
import com.campus.backend.dto.OrderCreateResponse;
import com.campus.backend.dto.OrderDetailResponse;
import com.campus.backend.dto.OrderItemResponse;
import com.campus.backend.dto.OrderPayResponse;
import com.campus.backend.dto.OrderSummaryResponse;
import com.campus.backend.entity.CartItem;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.dto.PointsMigrationProbe;
import com.campus.backend.entity.PlatformAccount;
import com.campus.backend.entity.PlatformFlow;
import com.campus.backend.entity.PointsAccount;
import com.campus.backend.entity.Product;
import com.campus.backend.entity.ProductImage;
import com.campus.backend.entity.User;
import com.campus.backend.entity.Wallet;
import com.campus.backend.entity.WalletRecord;
import com.campus.backend.exception.BusinessException;
import com.campus.backend.mapper.CartItemMapper;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.PlatformAccountMapper;
import com.campus.backend.mapper.PlatformFlowMapper;
import com.campus.backend.mapper.ProductImageMapper;
import com.campus.backend.mapper.ProductMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.mapper.WalletRecordMapper;
import com.campus.backend.utils.JwtUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class OrderService {

    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_PAID = "PAID";
    private static final String STATUS_COMPLETED = "COMPLETED";
    private static final String STATUS_CANCELLED = "CANCELLED";

    private static final Set<String> VALID_STATUSES = Set.of(
            STATUS_PENDING,
            STATUS_PAID,
            STATUS_COMPLETED,
            STATUS_CANCELLED,
            "REFUNDING",
            "REFUNDED"
    );

    private static final DateTimeFormatter ORDER_NO_FORMATTER =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    // 平台中间账户固定使用 ID=1 的记录
    private static final Long PLATFORM_ACCOUNT_ID = 1L;

    // 单个商品单次购买数量上限，与购物车保持一致
    private static final int MAX_QUANTITY = 999;

    private static final String WALLET_RECORD_TYPE_PAY = "PAY";

    private static final String PLATFORM_FLOW_TYPE_ORDER_PAYMENT = "ORDER_PAYMENT";

    private final OrderMapper orderMapper;
    private final MerchantOrderMapper merchantOrderMapper;
    private final OrderItemMapper orderItemMapper;
    private final CartItemMapper cartItemMapper;
    private final ProductMapper productMapper;
    private final ProductImageMapper productImageMapper;
    private final MerchantMapper merchantMapper;
    private final UserMapper userMapper;
    private final WalletRecordMapper walletRecordMapper;
    private final PlatformAccountMapper platformAccountMapper;
    private final PlatformFlowMapper platformFlowMapper;
    private final WalletService walletService;
    private final JwtUtil jwtUtil;
    private final PointsAccountService pointsAccountService;
    private final PlatformReserveService platformReserveService;

    /**
     * 当前数据库积分迁移状态缓存。
     *
     * <p>首次支付时只读探测 information_schema 并缓存；迁移完成后需重启应用刷新。
     * 并发首次探测通过同步块串行化，避免不同请求看到不一致状态。</p>
     */
    private volatile MigrationState migrationState;

    /**
     * 积分迁移三态。
     */
    public enum MigrationState {
        /** 未开始迁移：新增结构为 0，旧支付结构完整 */
        LEGACY,
        /** 迁移完整：支付链路依赖的新增列/表/唯一索引全部存在 */
        READY,
        /** 部分迁移或结构异常：拒绝所有支付，需管理员处理 */
        PARTIAL_OR_INVALID
    }

    public OrderService(
            OrderMapper orderMapper,
            MerchantOrderMapper merchantOrderMapper,
            OrderItemMapper orderItemMapper,
            CartItemMapper cartItemMapper,
            ProductMapper productMapper,
            ProductImageMapper productImageMapper,
            MerchantMapper merchantMapper,
            UserMapper userMapper,
            WalletRecordMapper walletRecordMapper,
            PlatformAccountMapper platformAccountMapper,
            PlatformFlowMapper platformFlowMapper,
            WalletService walletService,
            JwtUtil jwtUtil,
            PointsAccountService pointsAccountService,
            PlatformReserveService platformReserveService) {

        this.orderMapper = orderMapper;
        this.merchantOrderMapper = merchantOrderMapper;
        this.orderItemMapper = orderItemMapper;
        this.cartItemMapper = cartItemMapper;
        this.productMapper = productMapper;
        this.productImageMapper = productImageMapper;
        this.merchantMapper = merchantMapper;
        this.userMapper = userMapper;
        this.walletRecordMapper = walletRecordMapper;
        this.platformAccountMapper = platformAccountMapper;
        this.platformFlowMapper = platformFlowMapper;
        this.walletService = walletService;
        this.jwtUtil = jwtUtil;
        this.pointsAccountService = pointsAccountService;
        this.platformReserveService = platformReserveService;
    }

    /**
     * 创建订单
     * 1. 锁定购物车行
     * 2. 用数据库价格重新计算金额
     * 3. 按商家拆单
     * 4. 条件扣减库存
     * 5. 删除已结算购物车记录
     */
    @Transactional(rollbackFor = Exception.class)
    public OrderCreateResponse createOrder(
            String token,
            OrderCreateRequest request) {

        Long userId = getCurrentUserId(token);

        List<Long> requestedIds = request == null
                ? null
                : request.getCartItemIds();

        List<Long> cartIds = null;

        if (requestedIds != null) {

            if (requestedIds.isEmpty()) {
                throw new IllegalArgumentException("请选择要结算的购物车商品");
            }

            Set<Long> idSet = new LinkedHashSet<>();

            for (Long id : requestedIds) {
                if (id == null) {
                    throw new IllegalArgumentException("购物车商品ID不能为空");
                }
                idSet.add(id);
            }

            cartIds = new ArrayList<>(idSet);
        }

        // 锁定本次结算的购物车行，防止并发重复提交
        LambdaQueryWrapper<CartItem> cartWrapper =
                new LambdaQueryWrapper<CartItem>()
                        .eq(CartItem::getUserId, userId);

        if (cartIds != null) {
            cartWrapper.in(CartItem::getId, cartIds);
        } else {
            cartWrapper.eq(CartItem::getSelected, 1);
        }

        cartWrapper.orderByAsc(CartItem::getId);
        cartWrapper.last("FOR UPDATE");

        List<CartItem> cartItems = cartItemMapper.selectList(cartWrapper);

        if (cartItems.isEmpty()) {
            throw new IllegalArgumentException(
                    cartIds != null
                            ? "购物车记录不存在或不属于当前用户"
                            : "购物车中没有可结算的商品"
            );
        }

        if (cartIds != null && cartItems.size() != cartIds.size()) {
            throw new IllegalArgumentException("购物车记录不存在或不属于当前用户");
        }

        // 指定购物车记录时，必须逐条校验为当前用户已勾选的记录，
        // 安全判断只以数据库 selected 字段为准，不依赖前端勾选状态
        for (CartItem cartItem : cartItems) {

            if (!userId.equals(cartItem.getUserId())) {
                throw new IllegalArgumentException("购物车记录不存在或不属于当前用户");
            }

            if (cartItem.getSelected() == null || cartItem.getSelected() != 1) {
                throw new IllegalArgumentException("购物车商品未勾选，无法结算");
            }
        }

        OrderCreateResponse response = createOrderCore(userId, cartItems, true);

        // 删除本次已生成订单的购物车记录，未结算记录保留
        int deleted = cartItemMapper.delete(
                new LambdaQueryWrapper<CartItem>()
                        .eq(CartItem::getUserId, userId)
                        .in(CartItem::getId, cartIdsOf(cartItems))
        );

        if (deleted != cartItems.size()) {
            throw new IllegalArgumentException("购物车数据已变化，请重新提交订单");
        }

        return response;
    }

    /**
     * 立即购买：不经过购物车，按商品与数量直接创建订单。
     * 复用购物车结算的商品校验、拆单、金额计算与库存扣减内核。
     */
    @Transactional(rollbackFor = Exception.class)
    public OrderCreateResponse buyNow(String token, OrderBuyNowRequest request) {

        Long userId = getCurrentUserId(token);

        if (request == null || request.getProductId() == null) {
            throw new IllegalArgumentException("商品ID不能为空");
        }

        Integer quantity = request.getQuantity();

        if (quantity == null || quantity < 1) {
            throw new IllegalArgumentException("购买数量必须大于0");
        }

        if (quantity > MAX_QUANTITY) {
            throw new IllegalArgumentException(
                    "单个商品最多只能购买 " + MAX_QUANTITY + " 件");
        }

        CartItem purchaseItem = new CartItem();
        purchaseItem.setProductId(request.getProductId());
        purchaseItem.setQuantity(quantity);

        List<CartItem> purchaseItems = new ArrayList<>(1);
        purchaseItems.add(purchaseItem);

        return createOrderCore(userId, purchaseItems, false);
    }

    /**
     * 订单创建公共内核：校验商品与库存、按商家拆单、服务端计算金额、
     * 创建主订单/子订单/明细并条件扣减库存。
     * 购物车结算与立即购买共用，保证两条链路规则完全一致。
     */
    private OrderCreateResponse createOrderCore(
            Long userId,
            List<CartItem> cartItems,
            boolean fromCart) {

        // 批量查询商品，校验状态与库存
        List<Long> productIds = new ArrayList<>();
        for (CartItem cartItem : cartItems) {
            productIds.add(cartItem.getProductId());
        }

        Map<Long, Product> productMap = new HashMap<>();
        for (Product product : productMapper.selectBatchIds(productIds)) {
            productMap.put(product.getId(), product);
        }

        for (CartItem cartItem : cartItems) {

            if (cartItem.getQuantity() == null || cartItem.getQuantity() < 1) {
                throw new IllegalArgumentException(
                        fromCart ? "购物车商品数量非法" : "购买数量必须大于0"
                );
            }

            Product product = productMap.get(cartItem.getProductId());

            if (product == null) {
                throw new IllegalArgumentException(
                        fromCart ? "购物车中存在已不存在的商品" : "商品不存在"
                );
            }

            if (product.getDeleted() != null && product.getDeleted() == 1) {
                throw new IllegalArgumentException(
                        "商品「" + product.getName() + "」已删除，无法下单"
                );
            }

            if (!"ON_SALE".equals(product.getStatus())) {
                throw new IllegalArgumentException(
                        "商品「" + product.getName() + "」已下架，无法下单"
                );
            }

            if (product.getStock() == null
                    || product.getStock() < cartItem.getQuantity()) {
                throw new IllegalArgumentException(
                        "商品「" + product.getName() + "」库存不足，仅剩 "
                                + (product.getStock() == null ? 0 : product.getStock())
                                + " 件"
                );
            }
        }

        // 按商家分组，实现跨商家拆单
        Map<Long, List<CartItem>> itemsByMerchant = new LinkedHashMap<>();

        for (CartItem cartItem : cartItems) {
            Long merchantId = productMap.get(cartItem.getProductId()).getMerchantId();

            if (merchantId == null) {
                throw new IllegalArgumentException("商品缺少所属商家，无法下单");
            }

            itemsByMerchant.computeIfAbsent(
                    merchantId,
                    key -> new ArrayList<>()
            ).add(cartItem);
        }

        List<Long> merchantIds = new ArrayList<>(itemsByMerchant.keySet());

        Map<Long, Merchant> merchantMap = new HashMap<>();
        for (Merchant merchant : merchantMapper.selectBatchIds(merchantIds)) {
            merchantMap.put(merchant.getId(), merchant);
        }

        for (Long merchantId : merchantIds) {
            if (!merchantMap.containsKey(merchantId)) {
                throw new IllegalArgumentException("商家不存在，无法下单");
            }
        }

        // 使用数据库当前价格计算金额
        BigDecimal totalAmount = BigDecimal.ZERO;

        for (CartItem cartItem : cartItems) {
            Product product = productMap.get(cartItem.getProductId());
            totalAmount = totalAmount.add(
                    product.getPrice().multiply(
                            BigDecimal.valueOf(cartItem.getQuantity())
                    )
            );
        }

        // 创建主订单
        String orderNo = generateOrderNo();

        Order order = new Order();
        order.setOrderNo(orderNo);
        order.setUserId(userId);
        order.setTotalAmount(totalAmount);
        order.setStatus(STATUS_PENDING);
        order.setCreatedAt(LocalDateTime.now());

        orderMapper.insert(order);

        // 创建商家子订单与订单明细
        List<MerchantOrderResponse> merchantResponses = new ArrayList<>();

        int merchantIndex = 0;

        for (Map.Entry<Long, List<CartItem>> entry : itemsByMerchant.entrySet()) {

            merchantIndex++;

            Long merchantId = entry.getKey();
            Merchant merchant = merchantMap.get(merchantId);

            List<CartItem> merchantCartItems = entry.getValue();

            BigDecimal merchantTotal = BigDecimal.ZERO;

            for (CartItem cartItem : merchantCartItems) {
                merchantTotal = merchantTotal.add(
                        productMap.get(cartItem.getProductId())
                                .getPrice()
                                .multiply(BigDecimal.valueOf(cartItem.getQuantity()))
                );
            }

            MerchantOrder merchantOrder = new MerchantOrder();
            merchantOrder.setOrderId(order.getId());
            merchantOrder.setMerchantId(merchantId);
            merchantOrder.setSubOrderNo(orderNo + "-" + merchantIndex);
            merchantOrder.setTotalAmount(merchantTotal);
            merchantOrder.setStatus(STATUS_PENDING);
            merchantOrder.setCreatedAt(LocalDateTime.now());

            merchantOrderMapper.insert(merchantOrder);

            List<OrderItemResponse> itemResponses = new ArrayList<>();

            for (CartItem cartItem : merchantCartItems) {

                Product product = productMap.get(cartItem.getProductId());

                BigDecimal amount = product.getPrice().multiply(
                        BigDecimal.valueOf(cartItem.getQuantity())
                );

                OrderItem orderItem = new OrderItem();
                orderItem.setMerchantOrderId(merchantOrder.getId());
                orderItem.setProductId(product.getId());
                orderItem.setProductName(product.getName());
                orderItem.setPrice(product.getPrice());
                orderItem.setQuantity(cartItem.getQuantity());
                orderItem.setAmount(amount);
                orderItem.setCreatedAt(LocalDateTime.now());

                orderItemMapper.insert(orderItem);

                OrderItemResponse itemResponse = new OrderItemResponse();
                itemResponse.setOrderItemId(orderItem.getId());
                itemResponse.setProductId(product.getId());
                itemResponse.setProductName(product.getName());
                itemResponse.setPrice(product.getPrice());
                itemResponse.setQuantity(cartItem.getQuantity());
                itemResponse.setAmount(amount);

                itemResponses.add(itemResponse);
            }

            MerchantOrderResponse merchantResponse = new MerchantOrderResponse();
            merchantResponse.setMerchantOrderId(merchantOrder.getId());
            merchantResponse.setSubOrderNo(merchantOrder.getSubOrderNo());
            merchantResponse.setMerchantId(merchantId);
            merchantResponse.setShopName(merchant.getShopName());
            merchantResponse.setTotalAmount(merchantTotal);
            merchantResponse.setStatus(STATUS_PENDING);
            merchantResponse.setItems(itemResponses);

            merchantResponses.add(merchantResponse);
        }

        // 条件扣减库存，按 productId 升序降低死锁概率
        List<CartItem> stockItems = new ArrayList<>(cartItems);
        stockItems.sort(Comparator.comparing(CartItem::getProductId));

        for (CartItem cartItem : stockItems) {

            Product product = productMap.get(cartItem.getProductId());

            int affected = productMapper.deductStock(
                    cartItem.getProductId(),
                    cartItem.getQuantity()
            );

            if (affected != 1) {
                throw new IllegalArgumentException(
                        "商品「" + product.getName() + "」库存不足或已下架，请刷新后重试"
                );
            }
        }

        OrderCreateResponse response = new OrderCreateResponse();
        response.setOrderId(order.getId());
        response.setOrderNo(order.getOrderNo());
        response.setTotalAmount(order.getTotalAmount());
        response.setStatus(order.getStatus());
        response.setMerchantOrders(merchantResponses);

        return response;
    }

    /**
     * 分页查询当前用户的订单
     */
    public Map<String, Object> getMyOrders(
            String token,
            String status,
            Integer page,
            Integer size,
            Boolean removed) {

        Long userId = getCurrentUserId(token);

        String statusFilter = null;

        if (status != null && !status.trim().isEmpty()) {

            statusFilter = status.trim();

            if (!VALID_STATUSES.contains(statusFilter)) {
                throw new IllegalArgumentException("订单状态参数不正确");
            }
        }

        int pageNo = page == null ? 1 : page;
        int pageSize = size == null ? 10 : size;

        if (pageNo < 1) {
            throw new IllegalArgumentException("页码必须大于0");
        }

        if (pageSize < 1 || pageSize > 50) {
            throw new IllegalArgumentException("每页数量必须在1到50之间");
        }

        // 默认只返回未移除订单；removed = true 时返回买家已移除的订单
        int removedFlag = Boolean.TRUE.equals(removed) ? 1 : 0;

        LambdaQueryWrapper<Order> countWrapper =
                new LambdaQueryWrapper<Order>()
                        .eq(Order::getUserId, userId)
                        .eq(Order::getBuyerRemoved, removedFlag);

        if (statusFilter != null) {
            countWrapper.eq(Order::getStatus, statusFilter);
        }

        long total = orderMapper.selectCount(countWrapper);

        LambdaQueryWrapper<Order> listWrapper =
                new LambdaQueryWrapper<Order>()
                        .eq(Order::getUserId, userId)
                        .eq(Order::getBuyerRemoved, removedFlag);

        if (statusFilter != null) {
            listWrapper.eq(Order::getStatus, statusFilter);
        }

        long offset = (long) (pageNo - 1) * pageSize;

        listWrapper.orderByDesc(Order::getCreatedAt)
                .orderByDesc(Order::getId)
                .last("LIMIT " + offset + ", " + pageSize);

        List<Order> orders = orderMapper.selectList(listWrapper);

        // 统计每个主订单下的商家子订单数量
        Map<Long, Integer> merchantOrderCountMap = new HashMap<>();

        if (!orders.isEmpty()) {

            List<Long> orderIds = new ArrayList<>();

            for (Order order : orders) {
                orderIds.add(order.getId());
            }

            List<MerchantOrder> merchantOrders = merchantOrderMapper.selectList(
                    new LambdaQueryWrapper<MerchantOrder>()
                            .in(MerchantOrder::getOrderId, orderIds)
            );

            for (MerchantOrder merchantOrder : merchantOrders) {
                merchantOrderCountMap.merge(
                        merchantOrder.getOrderId(),
                        1,
                        Integer::sum
                );
            }
        }

        List<OrderSummaryResponse> list = new ArrayList<>();

        for (Order order : orders) {

            OrderSummaryResponse summary = new OrderSummaryResponse();
            summary.setOrderId(order.getId());
            summary.setOrderNo(order.getOrderNo());
            summary.setTotalAmount(order.getTotalAmount());
            summary.setStatus(order.getStatus());
            summary.setCreatedAt(order.getCreatedAt());
            summary.setPaidAt(order.getPaidAt());
            summary.setCompletedAt(order.getCompletedAt());
            summary.setMerchantOrderCount(
                    merchantOrderCountMap.getOrDefault(order.getId(), 0)
            );

            list.add(summary);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("list", list);
        data.put("total", total);
        data.put("page", pageNo);
        data.put("size", pageSize);
        data.put("totalPages", (total + pageSize - 1) / pageSize);

        return data;
    }

    /**
     * 查询订单详情（仅本人可查看）
     */
    public OrderDetailResponse getOrderDetail(String token, Long orderId) {

        Long userId = getCurrentUserId(token);

        if (orderId == null) {
            throw new IllegalArgumentException("订单ID不能为空");
        }

        Order order = orderMapper.selectById(orderId);

        if (order == null) {
            throw new IllegalArgumentException("订单不存在");
        }

        if (!userId.equals(order.getUserId())) {
            throw new IllegalArgumentException("无权查看该订单");
        }

        List<MerchantOrder> merchantOrders = merchantOrderMapper.selectList(
                new LambdaQueryWrapper<MerchantOrder>()
                        .eq(MerchantOrder::getOrderId, order.getId())
                        .orderByAsc(MerchantOrder::getId)
        );

        Map<Long, Merchant> merchantMap = new HashMap<>();

        if (!merchantOrders.isEmpty()) {

            List<Long> merchantIds = new ArrayList<>();

            for (MerchantOrder merchantOrder : merchantOrders) {
                merchantIds.add(merchantOrder.getMerchantId());
            }

            for (Merchant merchant : merchantMapper.selectBatchIds(merchantIds)) {
                merchantMap.put(merchant.getId(), merchant);
            }
        }

        List<OrderItem> orderItems = new ArrayList<>();

        if (!merchantOrders.isEmpty()) {

            List<Long> merchantOrderIds = new ArrayList<>();

            for (MerchantOrder merchantOrder : merchantOrders) {
                merchantOrderIds.add(merchantOrder.getId());
            }

            orderItems = orderItemMapper.selectList(
                    new LambdaQueryWrapper<OrderItem>()
                            .in(OrderItem::getMerchantOrderId, merchantOrderIds)
                            .orderByAsc(OrderItem::getId)
            );
        }

        Map<Long, String> imageMap = loadFirstImageMap(orderItems);
        Map<Long, List<OrderItem>> itemsByMerchantOrder = new HashMap<>();

        for (OrderItem orderItem : orderItems) {
            itemsByMerchantOrder.computeIfAbsent(
                    orderItem.getMerchantOrderId(),
                    key -> new ArrayList<>()
            ).add(orderItem);
        }

        List<MerchantOrderResponse> merchantResponses = new ArrayList<>();

        for (MerchantOrder merchantOrder : merchantOrders) {

            Merchant merchant = merchantMap.get(merchantOrder.getMerchantId());
            List<OrderItemResponse> itemResponses = new ArrayList<>();

            for (OrderItem orderItem : itemsByMerchantOrder.getOrDefault(
                    merchantOrder.getId(),
                    new ArrayList<>())) {

                OrderItemResponse itemResponse = new OrderItemResponse();
                itemResponse.setOrderItemId(orderItem.getId());
                itemResponse.setProductId(orderItem.getProductId());
                itemResponse.setProductName(orderItem.getProductName());
                itemResponse.setPrice(orderItem.getPrice());
                itemResponse.setQuantity(orderItem.getQuantity());
                itemResponse.setAmount(orderItem.getAmount());
                itemResponse.setImageUrl(
                        imageMap.get(orderItem.getProductId())
                );

                itemResponses.add(itemResponse);
            }

            MerchantOrderResponse merchantResponse = new MerchantOrderResponse();
            merchantResponse.setMerchantOrderId(merchantOrder.getId());
            merchantResponse.setSubOrderNo(merchantOrder.getSubOrderNo());
            merchantResponse.setMerchantId(merchantOrder.getMerchantId());
            merchantResponse.setShopName(merchant == null ? null : merchant.getShopName());
            merchantResponse.setTotalAmount(merchantOrder.getTotalAmount());
            merchantResponse.setStatus(merchantOrder.getStatus());
            merchantResponse.setCompletedAt(merchantOrder.getCompletedAt());
            merchantResponse.setItems(itemResponses);

            merchantResponses.add(merchantResponse);
        }

        OrderDetailResponse detail = new OrderDetailResponse();
        detail.setOrderId(order.getId());
        detail.setOrderNo(order.getOrderNo());
        detail.setTotalAmount(order.getTotalAmount());
        detail.setStatus(order.getStatus());
        detail.setCreatedAt(order.getCreatedAt());
        detail.setPaidAt(order.getPaidAt());
        detail.setCompletedAt(order.getCompletedAt());
        detail.setMerchantOrders(merchantResponses);

        return detail;
    }

    /**
     * 取消未支付订单，并恢复商品库存
     */
    @Transactional(rollbackFor = Exception.class)
    public void cancelOrder(String token, Long orderId) {

        Long userId = getCurrentUserId(token);

        if (orderId == null) {
            throw new IllegalArgumentException("订单ID不能为空");
        }

        // 条件更新：只有本人且处于待支付状态的订单才能取消
        int updated = orderMapper.cancelPendingOrder(orderId, userId);

        if (updated != 1) {
            reportCancelFailure(orderId, userId);
        }

        List<MerchantOrder> merchantOrders = merchantOrderMapper.selectList(
                new LambdaQueryWrapper<MerchantOrder>()
                        .eq(MerchantOrder::getOrderId, orderId)
        );

        List<Long> merchantOrderIds = new ArrayList<>();

        for (MerchantOrder merchantOrder : merchantOrders) {
            merchantOrderIds.add(merchantOrder.getId());
        }

        List<OrderItem> orderItems = new ArrayList<>();

        if (!merchantOrderIds.isEmpty()) {
            orderItems = orderItemMapper.selectList(
                    new LambdaQueryWrapper<OrderItem>()
                            .in(OrderItem::getMerchantOrderId, merchantOrderIds)
            );
        }

        if (orderItems.isEmpty()) {
            throw new IllegalArgumentException("订单明细不存在，无法取消订单");
        }

        // 恢复库存，任何一条失败都会回滚订单状态
        for (OrderItem orderItem : orderItems) {

            int affected = productMapper.restoreStock(
                    orderItem.getProductId(),
                    orderItem.getQuantity()
            );

            if (affected != 1) {
                throw new IllegalArgumentException("商品库存恢复失败，请稍后重试");
            }
        }

        // 商家子订单状态同步取消
        merchantOrderMapper.update(
                null,
                new LambdaUpdateWrapper<MerchantOrder>()
                        .eq(MerchantOrder::getOrderId, orderId)
                        .set(MerchantOrder::getStatus, STATUS_CANCELLED)
        );
    }

    /**
     * 买家移除订单（软删除）
     *
     * <p>仅允许买家移除本人、已取消、从未支付且不存在任何资金流水的订单。
     * 只写入 buyer_removed 标记，不修改订单状态、金额、商品快照、
     * 取消时间，也不触碰库存、钱包、积分、平台流水、退款与结算。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void removeBuyerOrder(String token, Long orderId) {

        Long userId = getCurrentUserId(token);

        if (orderId == null) {
            throw new IllegalArgumentException("订单ID不能为空");
        }

        Order order = orderMapper.selectById(orderId);

        if (order == null) {
            throw new IllegalArgumentException("订单不存在");
        }

        // 归属校验：不允许操作他人订单
        if (!userId.equals(order.getUserId())) {
            throw new IllegalArgumentException("无权操作该订单");
        }

        if (!STATUS_CANCELLED.equals(order.getStatus())) {

            if (STATUS_PENDING.equals(order.getStatus())) {
                throw new IllegalArgumentException("订单尚未取消，不能移除");
            }

            if (STATUS_PAID.equals(order.getStatus())
                    || STATUS_COMPLETED.equals(order.getStatus())) {
                throw new IllegalArgumentException("订单已支付，不能移除");
            }

            if ("REFUNDING".equals(order.getStatus())
                    || "REFUNDED".equals(order.getStatus())) {
                throw new IllegalArgumentException("订单已退款，不能移除");
            }

            throw new IllegalArgumentException("当前订单状态不允许移除");
        }

        // 取消后仍存在支付时间，说明发生过支付，禁止移除
        if (order.getPaidAt() != null) {
            throw new IllegalArgumentException("订单已支付，不能移除");
        }

        if (order.getBuyerRemoved() != null && order.getBuyerRemoved() == 1) {
            throw new IllegalArgumentException("订单已移除，请刷新列表");
        }

        // 资金安全校验：钱包流水或平台流水任一存在都视为发生过实际资金往来
        Long walletRecordCount = walletRecordMapper.selectCount(
                new LambdaQueryWrapper<WalletRecord>()
                        .eq(WalletRecord::getOrderId, orderId)
        );

        if (walletRecordCount != null && walletRecordCount > 0) {
            throw new IllegalArgumentException("订单存在资金流水，不能移除");
        }

        Long platformFlowCount = platformFlowMapper.selectCount(
                new LambdaQueryWrapper<PlatformFlow>()
                        .eq(PlatformFlow::getOrderId, orderId)
        );

        if (platformFlowCount != null && platformFlowCount > 0) {
            throw new IllegalArgumentException("订单存在资金流水，不能移除");
        }

        // 条件更新再次校验归属、状态、支付时间与资金流水，防止并发绕过
        int updated = orderMapper.markBuyerRemoved(
                orderId, userId, LocalDateTime.now());

        if (updated != 1) {
            throw new IllegalArgumentException("订单状态已变化，请刷新后重试");
        }
    }

    /**
     * 余额支付订单（不使用积分，兼容原有调用方）
     */
    @Transactional(rollbackFor = Exception.class)
    public OrderPayResponse payOrder(String token, Long orderId) {
        return payOrder(token, orderId, 0);
    }

    /**
     * 余额支付订单，支持积分抵扣。
     *
     * <p>金额规则：</p>
     * <ul>
     *   <li>100 积分抵扣 1 元，只允许使用 100 的整数倍积分；</li>
     *   <li>抵扣金额不得超过订单应付金额，整单现金支付金额至少 0.01 元；</li>
     *   <li>积分抵扣按明细原始金额比例分摊，尾差给最后一个明细；</li>
     *   <li>钱包只扣实际现金支付金额，平台现金与 held 只增加实际现金支付金额；</li>
     *   <li>补贴准备金只在存在积分抵扣的明细上创建，由 PlatformReserveService 维护。</li>
     * </ul>
     *
     * <p>锁顺序：主订单 → 商家子订单（ID 升序）→ 订单明细（ID 升序）→ 买家钱包
     * → 买家积分账户 → 平台账户 → 补贴台账。</p>
     *
     * <p>钱包扣款、积分扣减、订单状态、平台账户、补贴台账、钱包流水与平台流水
     * 在同一事务内完成；订单状态条件更新保证重复支付只成功一次。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public OrderPayResponse payOrder(String token, Long orderId, Integer pointsUsed) {

        Long userId = getCurrentUserId(token);

        if (orderId == null) {
            throw new IllegalArgumentException("订单ID不能为空");
        }

        int usePoints = pointsUsed == null ? 0 : pointsUsed;

        // 先校验积分数合法性，再进入任何数据库锁定
        PointsDiscountAllocator.calculateDiscountAmount(usePoints);

        // 迁移三态判断必须在任何资金与业务写操作之前完成
        MigrationState currentMigrationState = getMigrationState();

        if (currentMigrationState == MigrationState.PARTIAL_OR_INVALID) {
            throw new BusinessException(
                    "数据库积分迁移状态异常：请管理员检查并完成迁移后重启应用");
        }

        if (currentMigrationState == MigrationState.LEGACY && usePoints > 0) {
            throw new BusinessException("积分支付尚未启用：请先执行积分系统数据库迁移并重启应用");
        }

        boolean migrated = currentMigrationState == MigrationState.READY;

        // 1. 锁定主订单行，串行化支付与取消的并发操作
        Order order = orderMapper.selectByIdForUpdate(orderId);

        if (order == null) {
            throw new IllegalArgumentException("订单不存在");
        }

        if (!userId.equals(order.getUserId())) {
            throw new IllegalArgumentException("无权支付该订单");
        }

        validatePayableStatus(order.getStatus());

        BigDecimal totalAmount = order.getTotalAmount();

        if (totalAmount == null || totalAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("订单金额异常，无法支付");
        }

        // 2. 商家子订单统一按 ID 升序加锁
        List<MerchantOrder> merchantOrders =
                merchantOrderMapper.selectByOrderIdForUpdate(order.getId());

        if (merchantOrders == null || merchantOrders.isEmpty()) {
            throw new IllegalArgumentException("商家子订单不存在，支付失败");
        }

        List<Long> merchantOrderIds = new ArrayList<>(merchantOrders.size());
        Map<Long, Long> merchantIdByMerchantOrder = new HashMap<>();

        for (MerchantOrder merchantOrder : merchantOrders) {

            if (!STATUS_PENDING.equals(merchantOrder.getStatus())) {
                throw new IllegalArgumentException("商家子订单已支付，请勿重复支付");
            }

            merchantOrderIds.add(merchantOrder.getId());
            merchantIdByMerchantOrder.put(merchantOrder.getId(), merchantOrder.getMerchantId());
        }

        // 3. 订单明细统一按 ID 升序加锁
        List<OrderItem> orderItems =
                orderItemMapper.selectByMerchantOrderIdsForUpdate(merchantOrderIds);

        if (orderItems == null || orderItems.isEmpty()) {
            throw new IllegalArgumentException("订单明细不存在，支付失败");
        }

        BigDecimal itemTotalAmount = BigDecimal.ZERO;

        for (OrderItem orderItem : orderItems) {
            itemTotalAmount = itemTotalAmount.add(orderItem.getAmount());
        }

        if (itemTotalAmount.compareTo(totalAmount) != 0) {
            throw new IllegalArgumentException("订单金额与明细金额不一致，支付失败");
        }

        // 积分分摊：金额完全由后端计算，前端只提交积分数量
        List<PointsDiscountAllocator.Allocation> allocations =
                PointsDiscountAllocator.allocate(orderItems, usePoints);

        BigDecimal discountAmount =
                PointsDiscountAllocator.calculateDiscountAmount(usePoints);

        BigDecimal cashPayAmount = totalAmount.subtract(discountAmount);

        // 4. 锁定并扣减钱包余额，只扣实际现金支付金额
        Wallet wallet = walletService.lockWallet(userId);
        walletService.deductBalance(wallet.getId(), userId, cashPayAmount);

        // 5. 锁定积分账户，校验余额后扣减积分；扣减与流水由积分服务在同一事务内完成
        if (usePoints > 0) {

            PointsAccount pointsAccount = pointsAccountService.lockAccount(userId);

            int pointsBalance = pointsAccount.getBalance() == null
                    ? 0
                    : pointsAccount.getBalance();

            if (pointsBalance < usePoints) {
                throw new IllegalArgumentException("积分余额不足，无法使用该积分数量");
            }

            pointsAccountService.deductPoints(
                    userId,
                    usePoints,
                    "ORDER_POINTS_DEDUCT",
                    "ORDER-POINTS-" + order.getId(),
                    "订单积分抵扣：" + order.getOrderNo(),
                    order.getId(),
                    null,
                    "SYSTEM"
            );
        }

        LocalDateTime paidAt = LocalDateTime.now();

        // 钱包支付流水：amount 为实际现金支付的负数
        WalletRecord walletRecord = new WalletRecord();
        walletRecord.setUserId(userId);
        walletRecord.setOrderId(order.getId());
        walletRecord.setAmount(cashPayAmount.negate());
        walletRecord.setRecordType(WALLET_RECORD_TYPE_PAY);
        walletRecord.setDescription("订单支付：" + order.getOrderNo());
        walletRecord.setCreatedAt(paidAt);

        walletRecordMapper.insert(walletRecord);

        // 6. 平台账户：现金入账与 held 增加各一次
        PlatformAccount platformAccount =
                platformAccountMapper.selectByIdForUpdate(PLATFORM_ACCOUNT_ID);

        if (platformAccount == null) {
            throw new IllegalArgumentException("平台账户不存在，支付失败");
        }

        BigDecimal balanceBefore = platformAccount.getBalance() == null
                ? BigDecimal.ZERO
                : platformAccount.getBalance();

        int platformUpdated = migrated
                ? platformAccountMapper.receivePayment(
                        PLATFORM_ACCOUNT_ID,
                        cashPayAmount)
                : platformAccountMapper.addBalance(
                        PLATFORM_ACCOUNT_ID,
                        cashPayAmount
                );

        if (platformUpdated != 1) {
            throw new IllegalArgumentException("平台账户入账失败，支付已回滚");
        }

        // 7. 逐明细预留积分补贴准备金（零抵扣明细不创建台账）
        if (usePoints > 0) {

            for (PointsDiscountAllocator.Allocation allocation : allocations) {

                if (allocation.getPointsUsed() <= 0) {
                    continue;
                }

                Long merchantId = merchantIdByMerchantOrder.get(allocation.getMerchantOrderId());

                if (merchantId == null) {
                    throw new IllegalArgumentException("订单明细与商家子订单不匹配，支付失败");
                }

                platformReserveService.reservePointsSubsidy(
                        order.getId(),
                        allocation.getMerchantOrderId(),
                        allocation.getOrderItemId(),
                        merchantId,
                        allocation.getPointsUsed(),
                        allocation.getDiscountAmount()
                );
            }
        }

        BigDecimal balanceAfter = balanceBefore.add(cashPayAmount);

        // 平台收款流水：只记录实际现金流入，不记录积分抵扣或准备金变化
        PlatformFlow platformFlow = new PlatformFlow();
        platformFlow.setPlatformAccountId(PLATFORM_ACCOUNT_ID);
        platformFlow.setOrderId(order.getId());
        platformFlow.setSettlementRecordId(null);
        platformFlow.setAmount(cashPayAmount);
        platformFlow.setRecordType(PLATFORM_FLOW_TYPE_ORDER_PAYMENT);
        platformFlow.setBalanceBefore(balanceBefore);
        platformFlow.setBalanceAfter(balanceAfter);
        platformFlow.setDescription("订单收款：" + order.getOrderNo());
        platformFlow.setCreatedAt(paidAt);

        platformFlowMapper.insert(platformFlow);

        // 主订单状态 PENDING -> PAID，条件更新防重复支付
        // 迁移后：无论是否使用积分，都写入完整支付快照（含零积分）
        // 迁移前：沿用旧条件更新，不引用新列
        int orderUpdated = migrated
                ? orderMapper.payPendingOrderWithPoints(
                        order.getId(),
                        userId,
                        paidAt,
                        usePoints,
                        discountAmount,
                        cashPayAmount)
                : orderMapper.payPendingOrder(
                        order.getId(),
                        userId,
                        paidAt);

        if (orderUpdated != 1) {
            throw new IllegalArgumentException("订单已支付，请勿重复支付");
        }

        // 商家子订单状态同步为 PAID
        int merchantUpdated = merchantOrderMapper.markPaidByOrderId(order.getId());

        if (merchantUpdated != merchantOrders.size()) {
            throw new IllegalArgumentException("商家子订单状态更新失败，支付已回滚");
        }

        // 迁移后：零积分与积分支付统一回写子订单/明细完整快照
        if (migrated) {
            updatePointsAmounts(order.getId(), merchantOrders, allocations);
        }

        // 支付成功后按订单明细累计商品销量
        Map<Long, Integer> quantityByProduct = new LinkedHashMap<>();

        for (OrderItem orderItem : orderItems) {
            quantityByProduct.merge(
                    orderItem.getProductId(),
                    orderItem.getQuantity(),
                    Integer::sum
            );
        }

        for (Map.Entry<Long, Integer> entry : quantityByProduct.entrySet()) {

            int affected = productMapper.increaseSales(
                    entry.getKey(),
                    entry.getValue()
            );

            if (affected != 1) {
                throw new IllegalArgumentException("商品销量更新失败，支付已回滚");
            }
        }

        OrderPayResponse response = new OrderPayResponse();
        response.setOrderId(order.getId());
        response.setOrderNo(order.getOrderNo());
        response.setPayAmount(cashPayAmount);
        response.setPointsUsed(usePoints);
        response.setPointsDiscountAmount(discountAmount);
        response.setCashPayAmount(cashPayAmount);
        response.setStatus(STATUS_PAID);
        response.setPaidAt(paidAt);

        return response;
    }

    /**
     * 回写含积分抵扣支付的子订单与明细金额快照。
     *
     * <p>调用时子订单状态必须已为 PAID；任一更新失败立即抛异常回滚整个支付事务。</p>
     */
    private void updatePointsAmounts(
            Long orderId,
            List<MerchantOrder> merchantOrders,
            List<PointsDiscountAllocator.Allocation> allocations) {

        Map<Long, BigDecimal[]> totalsByMerchantOrder = new LinkedHashMap<>();

        for (PointsDiscountAllocator.Allocation allocation : allocations) {

            BigDecimal[] totals = totalsByMerchantOrder.computeIfAbsent(
                    allocation.getMerchantOrderId(),
                    key -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO}
            );

            totals[0] = totals[0].add(allocation.getDiscountAmount());
            totals[1] = totals[1].add(allocation.getCashPayAmount());
        }

        for (MerchantOrder merchantOrder : merchantOrders) {

            BigDecimal[] totals = totalsByMerchantOrder.get(merchantOrder.getId());

            if (totals == null) {
                throw new IllegalArgumentException("商家子订单缺少明细，支付失败");
            }

            int updated = merchantOrderMapper.updatePointsAmounts(
                    merchantOrder.getId(),
                    orderId,
                    totals[0],
                    totals[1]
            );

            if (updated != 1) {
                throw new IllegalArgumentException("商家子订单金额更新失败，支付已回滚");
            }
        }

        for (PointsDiscountAllocator.Allocation allocation : allocations) {

            int updated = orderItemMapper.updatePointsAmounts(
                    allocation.getOrderItemId(),
                    allocation.getDiscountAmount(),
                    allocation.getCashPayAmount(),
                    allocation.getPointsUsed()
            );

            if (updated != 1) {
                throw new IllegalArgumentException("订单明细金额更新失败，支付已回滚");
            }
        }
    }

    private static final int EXPECTED_PLATFORM_ACCOUNT_COLUMNS = 7;
    private static final int EXPECTED_ORDERS_COLUMNS = 3;
    private static final int EXPECTED_MERCHANT_ORDER_COLUMNS = 3;
    private static final int EXPECTED_ORDER_ITEM_COLUMNS = 8;
    private static final int EXPECTED_SETTLEMENT_RECORD_COLUMNS = 2;
    private static final int EXPECTED_POINTS_TABLES = 2;
    private static final int EXPECTED_ACCOUNT_COLUMNS = 5;
    private static final int EXPECTED_RECORD_COLUMNS = 6;
    private static final int EXPECTED_SUBSIDY_COLUMNS = 18;
    private static final int EXPECTED_LEGACY_TABLES = 7;
    private static final int EXPECTED_LEGACY_COLUMNS = 12;

    /**
     * 获取迁移状态：首次只读探测并缓存，之后直接返回缓存值。
     *
     * <p>并发首次探测使用同步块串行化，避免不同请求得到不一致状态。
     * 迁移完成后必须重启应用刷新缓存；缓存的 PARTIAL_OR_INVALID 只会拒绝支付，
     * 不会造成资金写入。</p>
     */
    public MigrationState getMigrationState() {

        MigrationState cached = migrationState;

        if (cached != null) {
            return cached;
        }

        synchronized (this) {

            cached = migrationState;

            if (cached == null) {

                cached = detectMigrationState();
                migrationState = cached;
            }

            return cached;
        }
    }

    /**
     * 只读探测 information_schema 判定迁移状态。
     *
     * <p>查询失败一律返回 PARTIAL_OR_INVALID（安全拒绝），绝不降级为 LEGACY。</p>
     */
    private MigrationState detectMigrationState() {

        try {

            PointsMigrationProbe probe = platformAccountMapper.probePointsMigration();

            return classify(probe);

        } catch (Exception exception) {
            // 探测失败时安全拒绝支付，避免把异常库结构当作旧结构继续写资金
            return MigrationState.PARTIAL_OR_INVALID;
        }
    }

    /**
     * 根据探测计数判定三态。
     *
     * <ul>
     *   <li>新增结构全部齐全 → READY；</li>
     *   <li>新增结构为 0 且旧结构完整 → LEGACY；</li>
     *   <li>其余（部分存在、计数异常、旧结构缺失）→ PARTIAL_OR_INVALID。</li>
     * </ul>
     */
    public static MigrationState classify(PointsMigrationProbe probe) {

        if (probe == null) {
            return MigrationState.PARTIAL_OR_INVALID;
        }

        boolean legacyComplete = count(probe.getLegacyTables()) == EXPECTED_LEGACY_TABLES
                && count(probe.getLegacyColumns()) == EXPECTED_LEGACY_COLUMNS;

        boolean newStructureComplete =
                count(probe.getPlatformAccountColumns()) == EXPECTED_PLATFORM_ACCOUNT_COLUMNS
                && count(probe.getOrdersColumns()) == EXPECTED_ORDERS_COLUMNS
                && count(probe.getMerchantOrderColumns()) == EXPECTED_MERCHANT_ORDER_COLUMNS
                && count(probe.getOrderItemColumns()) == EXPECTED_ORDER_ITEM_COLUMNS
                && count(probe.getSettlementRecordColumns()) == EXPECTED_SETTLEMENT_RECORD_COLUMNS
                && count(probe.getPointsTables()) == EXPECTED_POINTS_TABLES
                && count(probe.getAccountColumns()) == EXPECTED_ACCOUNT_COLUMNS
                && count(probe.getRecordColumns()) == EXPECTED_RECORD_COLUMNS
                && count(probe.getSubsidyColumns()) == EXPECTED_SUBSIDY_COLUMNS
                && count(probe.getAccountUserIndex()) == 1
                && count(probe.getRecordBusinessNoIndex()) == 1
                && count(probe.getSubsidyOrderItemIndex()) == 1;

        // READY 必须同时满足：新增结构完整 + 旧业务结构完整
        if (newStructureComplete && legacyComplete) {
            return MigrationState.READY;
        }

        int existingNewObjects = count(probe.getPlatformAccountColumns())
                + count(probe.getOrdersColumns())
                + count(probe.getMerchantOrderColumns())
                + count(probe.getOrderItemColumns())
                + count(probe.getSettlementRecordColumns())
                + count(probe.getPointsTables())
                + count(probe.getAccountColumns())
                + count(probe.getRecordColumns())
                + count(probe.getSubsidyColumns())
                + count(probe.getAccountUserIndex())
                + count(probe.getRecordBusinessNoIndex())
                + count(probe.getSubsidyOrderItemIndex());

        if (existingNewObjects == 0 && legacyComplete) {
            return MigrationState.LEGACY;
        }

        return MigrationState.PARTIAL_OR_INVALID;
    }

    private static int count(Integer value) {
        return value == null ? 0 : value;
    }

    /**
     * 校验订单是否允许支付
     */
    private void validatePayableStatus(String status) {

        if (STATUS_PAID.equals(status) || STATUS_COMPLETED.equals(status)) {
            throw new IllegalArgumentException("订单已支付，请勿重复支付");
        }

        if (STATUS_CANCELLED.equals(status)) {
            throw new IllegalArgumentException("订单已取消，无法支付");
        }

        if (!STATUS_PENDING.equals(status)) {
            throw new IllegalArgumentException("当前订单状态不允许支付");
        }
    }

    /**
     * 取消失败时给出准确原因
     */
    private void reportCancelFailure(Long orderId, Long userId) {

        Order order = orderMapper.selectById(orderId);

        if (order == null) {
            throw new IllegalArgumentException("订单不存在");
        }

        if (!userId.equals(order.getUserId())) {
            throw new IllegalArgumentException("无权取消该订单");
        }

        if (STATUS_CANCELLED.equals(order.getStatus())) {
            throw new IllegalArgumentException("订单已取消，请勿重复取消");
        }

        if (STATUS_PAID.equals(order.getStatus())
                || STATUS_COMPLETED.equals(order.getStatus())) {
            throw new IllegalArgumentException("当前订单已支付或已完成，不能取消");
        }

        throw new IllegalArgumentException("当前订单状态不允许取消");
    }

    /**
     * 查询商品首图
     */
    private Map<Long, String> loadFirstImageMap(List<OrderItem> orderItems) {

        Map<Long, String> imageMap = new HashMap<>();

        if (orderItems.isEmpty()) {
            return imageMap;
        }

        Set<Long> productIds = new HashSet<>();

        for (OrderItem orderItem : orderItems) {
            productIds.add(orderItem.getProductId());
        }

        List<ProductImage> images = productImageMapper.selectList(
                new LambdaQueryWrapper<ProductImage>()
                        .in(ProductImage::getProductId, productIds)
                        .orderByAsc(ProductImage::getSortOrder)
        );

        for (ProductImage image : images) {
            imageMap.putIfAbsent(image.getProductId(), image.getImageUrl());
        }

        return imageMap;
    }

    /**
     * 从已校验的 JWT 中获取当前登录用户
     */
    private Long getCurrentUserId(String token) {

        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("请先登录");
        }

        Long userId;

        try {
            userId = jwtUtil.getUserId(token);
        } catch (Exception e) {
            throw new IllegalArgumentException("登录凭证无效或已过期");
        }

        User user = userMapper.selectById(userId);

        if (user == null) {
            throw new IllegalArgumentException("用户不存在");
        }

        if (!"ACTIVE".equals(user.getStatus())) {
            throw new IllegalArgumentException("账号状态异常，无法操作订单");
        }

        return user.getId();
    }

    /**
     * 购物车记录 ID 列表
     */
    private List<Long> cartIdsOf(List<CartItem> cartItems) {

        List<Long> ids = new ArrayList<>();

        for (CartItem cartItem : cartItems) {
            ids.add(cartItem.getId());
        }

        return ids;
    }

    /**
     * 生成订单编号：OD + 毫秒时间戳 + 3位随机数
     */
    private String generateOrderNo() {

        return "OD"
                + LocalDateTime.now().format(ORDER_NO_FORMATTER)
                + String.format(
                        "%03d",
                        ThreadLocalRandom.current().nextInt(1000)
                );
    }
}
