
package com.campus.backend.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.backend.dto.MerchantOrderDetailResponse;
import com.campus.backend.dto.OrderItemResponse;
import com.campus.backend.dto.ReceiptConfirmResponse;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.entity.ProductImage;
import com.campus.backend.entity.User;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.ProductImageMapper;
import com.campus.backend.mapper.UserMapper;
import com.campus.backend.utils.JwtUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class MerchantOrderService {

    private static final String STATUS_PAID = "PAID";
    private static final String STATUS_COMPLETED = "COMPLETED";
    private static final String STATUS_CANCELLED = "CANCELLED";
    private static final String AUDIT_APPROVED = "APPROVED";

    /** 自动确认收货期限：支付后 7 天 */
    public static final int AUTO_CONFIRM_DAYS = 7;

    private final MerchantOrderMapper merchantOrderMapper;
    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final ProductImageMapper productImageMapper;
    private final MerchantMapper merchantMapper;
    private final UserMapper userMapper;
    private final SettlementService settlementService;
    private final JwtUtil jwtUtil;

    public MerchantOrderService(
            MerchantOrderMapper merchantOrderMapper,
            OrderMapper orderMapper,
            OrderItemMapper orderItemMapper,
            ProductImageMapper productImageMapper,
            MerchantMapper merchantMapper,
            UserMapper userMapper,
            SettlementService settlementService,
            JwtUtil jwtUtil) {

        this.merchantOrderMapper = merchantOrderMapper;
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.productImageMapper = productImageMapper;
        this.merchantMapper = merchantMapper;
        this.userMapper = userMapper;
        this.settlementService = settlementService;
        this.jwtUtil = jwtUtil;
    }

    /**
     * 商家分页查询自己的子订单
     */
    public Map<String, Object> getMerchantOrders(
            String token,
            String status,
            Integer page,
            Integer size) {

        Long userId = getCurrentUserId(token);
        Merchant merchant = getApprovedMerchant(userId);

        int pageNo = page == null ? 1 : page;
        int pageSize = size == null ? 10 : size;

        if (pageNo < 1) {
            throw new IllegalArgumentException("页码必须大于0");
        }

        if (pageSize < 1 || pageSize > 50) {
            throw new IllegalArgumentException("每页数量必须在1到50之间");
        }

        LambdaQueryWrapper<MerchantOrder> countWrapper =
                new LambdaQueryWrapper<MerchantOrder>()
                        .eq(MerchantOrder::getMerchantId, merchant.getId());

        if (status != null && !status.isBlank()) {
            countWrapper.eq(MerchantOrder::getStatus, status);
        }

        long total = merchantOrderMapper.selectCount(countWrapper);

        long offset = (long) (pageNo - 1) * pageSize;

        LambdaQueryWrapper<MerchantOrder> listWrapper =
                new LambdaQueryWrapper<MerchantOrder>()
                        .eq(MerchantOrder::getMerchantId, merchant.getId());

        if (status != null && !status.isBlank()) {
            listWrapper.eq(MerchantOrder::getStatus, status);
        }

        listWrapper.orderByDesc(MerchantOrder::getCreatedAt)
                .orderByDesc(MerchantOrder::getId)
                .last("LIMIT " + offset + ", " + pageSize);

        List<MerchantOrder> merchantOrders = merchantOrderMapper.selectList(listWrapper);

        Map<Long, Order> orderMap = loadOrderMap(merchantOrders);
        Map<Long, List<OrderItemResponse>> itemsMap = loadItemsMap(merchantOrders);

        List<MerchantOrderDetailResponse> list = new ArrayList<>();

        for (MerchantOrder merchantOrder : merchantOrders) {
            list.add(toResponse(
                    merchantOrder,
                    orderMap.get(merchantOrder.getOrderId()),
                    merchant,
                    itemsMap.getOrDefault(merchantOrder.getId(), new ArrayList<>())
            ));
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
     * 商家查看自己的子订单详情
     */
    public MerchantOrderDetailResponse getMerchantOrderDetail(
            String token,
            Long merchantOrderId) {

        Long userId = getCurrentUserId(token);
        Merchant merchant = getApprovedMerchant(userId);

        if (merchantOrderId == null) {
            throw new IllegalArgumentException("商家订单ID不能为空");
        }

        MerchantOrder merchantOrder =
                merchantOrderMapper.selectById(merchantOrderId);

        if (merchantOrder == null) {
            throw new IllegalArgumentException("商家订单不存在");
        }

        if (!merchant.getId().equals(merchantOrder.getMerchantId())) {
            throw new IllegalArgumentException("无权查看该商家订单");
        }

        Order order = orderMapper.selectById(merchantOrder.getOrderId());

        List<OrderItemResponse> items = loadItems(merchantOrder.getId());

        return toResponse(merchantOrder, order, merchant, items);
    }

    /**
     * 买家确认校园自提收货
     * 只有主订单所属买家可以确认，且子订单必须处于 PAID
     */
    @Transactional(rollbackFor = Exception.class)
    public ReceiptConfirmResponse confirmReceipt(
            String token,
            Long merchantOrderId) {

        Long userId = getCurrentUserId(token);

        if (merchantOrderId == null) {
            throw new IllegalArgumentException("商家订单ID不能为空");
        }

        return confirmReceiptInternal(merchantOrderId, userId);
    }

    /**
     * 自动确认收货。
     *
     * <p>只处理已支付且支付时间超过 7 天的商家子订单，复用与手动确认完全相同的
     * 行锁、条件更新、结算和主订单同步逻辑，不绕过任何资金校验。</p>
     *
     * <p>支付时同一主订单下的所有子订单在同一次支付事务中被置为 PAID，
     * 因此以主订单 paid_at 作为每个子订单的支付时间；7 天期限按子订单
     * 逐条判断，不使用主订单完成时间。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public ReceiptConfirmResponse autoConfirmReceipt(Long merchantOrderId) {

        if (merchantOrderId == null) {
            throw new IllegalArgumentException("商家订单ID不能为空");
        }

        MerchantOrder snapshot = merchantOrderMapper.selectById(merchantOrderId);

        if (snapshot == null) {
            throw new IllegalArgumentException("商家订单不存在");
        }

        if (!STATUS_PAID.equals(snapshot.getStatus())) {
            throw new IllegalArgumentException("当前订单状态不允许自动确认收货");
        }

        Order snapshotOrder = orderMapper.selectById(snapshot.getOrderId());

        if (snapshotOrder == null) {
            throw new IllegalArgumentException("主订单不存在");
        }

        if (!STATUS_PAID.equals(snapshotOrder.getStatus())) {
            throw new IllegalArgumentException("主订单状态不允许自动确认收货");
        }

        if (snapshotOrder.getPaidAt() == null) {
            throw new IllegalArgumentException("订单缺少支付时间，无法自动确认收货");
        }

        LocalDateTime deadline = snapshotOrder.getPaidAt()
                .plusDays(AUTO_CONFIRM_DAYS);

        if (LocalDateTime.now().isBefore(deadline)) {
            throw new IllegalArgumentException("未达到自动确认收货期限");
        }

        return confirmReceiptInternal(merchantOrderId, null);
    }

    /**
     * 确认收货核心逻辑：手动确认与自动确认共用。
     *
     * @param expectedBuyerUserId 手动确认时为当前买家用户ID；自动确认传 null
     */
    private ReceiptConfirmResponse confirmReceiptInternal(
            Long merchantOrderId,
            Long expectedBuyerUserId) {

        MerchantOrder merchantOrder =
                merchantOrderMapper.selectById(merchantOrderId);

        if (merchantOrder == null) {
            throw new IllegalArgumentException("商家订单不存在");
        }

        // 统一先锁定主订单行，再锁定子订单行，降低死锁概率
        Order order = orderMapper.selectByIdForUpdate(merchantOrder.getOrderId());

        if (order == null) {
            throw new IllegalArgumentException("主订单不存在");
        }

        if (expectedBuyerUserId != null
                && !expectedBuyerUserId.equals(order.getUserId())) {
            throw new IllegalArgumentException("无权确认该订单");
        }

        if (STATUS_CANCELLED.equals(order.getStatus())) {
            throw new IllegalArgumentException("订单已取消，无法确认收货");
        }

        // 自动确认只允许处理主订单仍为 PAID 的情况，避免已退款/已完成订单被误确认
        if (expectedBuyerUserId == null
                && !STATUS_PAID.equals(order.getStatus())) {
            throw new IllegalArgumentException("主订单状态不允许自动确认收货");
        }

        MerchantOrder locked =
                merchantOrderMapper.selectByIdForUpdate(merchantOrderId);

        if (locked == null) {
            throw new IllegalArgumentException("商家订单不存在");
        }

        if (STATUS_COMPLETED.equals(locked.getStatus())) {
            throw new IllegalArgumentException("该订单已确认收货，请勿重复确认");
        }

        if (!STATUS_PAID.equals(locked.getStatus())) {
            throw new IllegalArgumentException("当前订单状态不允许确认收货");
        }

        LocalDateTime completedAt = LocalDateTime.now();

        // 条件更新：PAID -> COMPLETED，防止重复确认
        int updated = merchantOrderMapper.confirmReceipt(
                locked.getId(),
                completedAt
        );

        if (updated != 1) {
            throw new IllegalArgumentException("确认收货失败，请稍后重试");
        }

        // 收货成功后在同一事务内结算该子订单，失败则整体回滚
        settlementService.settleMerchantOrder(locked.getId());

        // 全部子订单完成时才同步主订单，否则主订单保持 PAID
        int uncompleted = merchantOrderMapper.countUncompletedByOrderId(
                order.getId()
        );

        String orderStatus = order.getStatus();

        if (uncompleted == 0) {

            int orderUpdated = orderMapper.completeOrder(
                    order.getId(),
                    completedAt
            );

            if (orderUpdated != 1) {
                throw new IllegalArgumentException("主订单状态同步失败，请稍后重试");
            }

            orderStatus = STATUS_COMPLETED;
        }

        ReceiptConfirmResponse response = new ReceiptConfirmResponse();
        response.setMerchantOrderId(locked.getId());
        response.setSubOrderNo(locked.getSubOrderNo());
        response.setMerchantOrderStatus(STATUS_COMPLETED);
        response.setOrderId(order.getId());
        response.setOrderNo(order.getOrderNo());
        response.setOrderStatus(orderStatus);
        response.setCompletedAt(completedAt);

        return response;
    }

    /**
     * 获取当前用户对应的已审核通过商家
     */
    private Merchant getApprovedMerchant(Long userId) {

        Merchant merchant = merchantMapper.selectOne(
                new LambdaQueryWrapper<Merchant>()
                        .eq(Merchant::getUserId, userId)
        );

        if (merchant == null) {
            throw new IllegalArgumentException("当前账号不是商家，无法访问商家订单");
        }

        if (!AUDIT_APPROVED.equals(merchant.getAuditStatus())) {
            throw new IllegalArgumentException("商家资质未通过审核，无法访问商家订单");
        }

        return merchant;
    }

    /**
     * 批量加载主订单，用于展示订单编号
     */
    private Map<Long, Order> loadOrderMap(List<MerchantOrder> merchantOrders) {

        Map<Long, Order> orderMap = new HashMap<>();

        if (merchantOrders.isEmpty()) {
            return orderMap;
        }

        Set<Long> orderIds = new HashSet<>();

        for (MerchantOrder merchantOrder : merchantOrders) {
            orderIds.add(merchantOrder.getOrderId());
        }

        for (Order order : orderMapper.selectBatchIds(orderIds)) {
            orderMap.put(order.getId(), order);
        }

        return orderMap;
    }

    /**
     * 批量加载子订单明细（含商品首图）
     */
    private Map<Long, List<OrderItemResponse>> loadItemsMap(
            List<MerchantOrder> merchantOrders) {

        Map<Long, List<OrderItemResponse>> itemsMap = new HashMap<>();

        if (merchantOrders.isEmpty()) {
            return itemsMap;
        }

        List<Long> merchantOrderIds = new ArrayList<>();

        for (MerchantOrder merchantOrder : merchantOrders) {
            merchantOrderIds.add(merchantOrder.getId());
        }

        List<OrderItem> orderItems = orderItemMapper.selectList(
                new LambdaQueryWrapper<OrderItem>()
                        .in(OrderItem::getMerchantOrderId, merchantOrderIds)
                        .orderByAsc(OrderItem::getId)
        );

        Map<Long, String> imageMap = loadFirstImageMap(orderItems);

        for (OrderItem orderItem : orderItems) {

            itemsMap.computeIfAbsent(
                    orderItem.getMerchantOrderId(),
                    key -> new ArrayList<>()
            ).add(toItemResponse(orderItem, imageMap));
        }

        return itemsMap;
    }

    /**
     * 加载单个子订单明细
     */
    private List<OrderItemResponse> loadItems(Long merchantOrderId) {

        List<OrderItem> orderItems = orderItemMapper.selectList(
                new LambdaQueryWrapper<OrderItem>()
                        .eq(OrderItem::getMerchantOrderId, merchantOrderId)
                        .orderByAsc(OrderItem::getId)
        );

        Map<Long, String> imageMap = loadFirstImageMap(orderItems);

        List<OrderItemResponse> items = new ArrayList<>();

        for (OrderItem orderItem : orderItems) {
            items.add(toItemResponse(orderItem, imageMap));
        }

        return items;
    }

    private OrderItemResponse toItemResponse(
            OrderItem orderItem,
            Map<Long, String> imageMap) {

        OrderItemResponse item = new OrderItemResponse();
        item.setOrderItemId(orderItem.getId());
        item.setProductId(orderItem.getProductId());
        item.setProductName(orderItem.getProductName());
        item.setPrice(orderItem.getPrice());
        item.setQuantity(orderItem.getQuantity());
        item.setAmount(orderItem.getAmount());
        item.setImageUrl(imageMap.get(orderItem.getProductId()));

        return item;
    }

    private MerchantOrderDetailResponse toResponse(
            MerchantOrder merchantOrder,
            Order order,
            Merchant merchant,
            List<OrderItemResponse> items) {

        MerchantOrderDetailResponse response =
                new MerchantOrderDetailResponse();

        response.setMerchantOrderId(merchantOrder.getId());
        response.setOrderId(merchantOrder.getOrderId());
        response.setOrderNo(order == null ? null : order.getOrderNo());
        response.setMerchantId(merchantOrder.getMerchantId());
        response.setShopName(merchant == null ? null : merchant.getShopName());
        response.setSubOrderNo(merchantOrder.getSubOrderNo());
        response.setTotalAmount(merchantOrder.getTotalAmount());
        response.setStatus(merchantOrder.getStatus());
        response.setCreatedAt(merchantOrder.getCreatedAt());
        response.setCompletedAt(merchantOrder.getCompletedAt());
        response.setItems(items);

        return response;
    }

    /**
     * 查询商品首图，商品无图片时返回 null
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
            throw new IllegalArgumentException("账号状态异常，无法操作商家订单");
        }

        return user.getId();
    }
}
