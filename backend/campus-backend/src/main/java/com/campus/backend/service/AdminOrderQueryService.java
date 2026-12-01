package com.campus.backend.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.campus.backend.dto.AdminOrderDetailResponse;
import com.campus.backend.dto.AdminOrderListItemResponse;
import com.campus.backend.entity.Merchant;
import com.campus.backend.entity.MerchantOrder;
import com.campus.backend.entity.Order;
import com.campus.backend.entity.OrderItem;
import com.campus.backend.entity.ReturnRequest;
import com.campus.backend.entity.SettlementRecord;
import com.campus.backend.entity.User;
import com.campus.backend.exception.NotFoundException;
import com.campus.backend.mapper.MerchantMapper;
import com.campus.backend.mapper.MerchantOrderMapper;
import com.campus.backend.mapper.OrderItemMapper;
import com.campus.backend.mapper.OrderMapper;
import com.campus.backend.mapper.ReturnRequestMapper;
import com.campus.backend.mapper.SettlementRecordMapper;
import com.campus.backend.mapper.UserMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 管理员全平台订单查询服务（只读）。
 *
 * <p>订单详情中的费率、手续费与商家结算金额全部来自 settlement_record 结算快照，
 * 不使用商家当前等级费率倒推历史订单。</p>
 */
@Service
public class AdminOrderQueryService {

    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 50;

    private static final String SETTLEMENT_SETTLED = "SETTLED";
    private static final String SETTLEMENT_UNSETTLED = "UNSETTLED";
    private static final String REFUND_NONE = "NONE";

    private final AdminService adminService;
    private final OrderMapper orderMapper;
    private final MerchantOrderMapper merchantOrderMapper;
    private final OrderItemMapper orderItemMapper;
    private final SettlementRecordMapper settlementRecordMapper;
    private final ReturnRequestMapper returnRequestMapper;
    private final MerchantMapper merchantMapper;
    private final UserMapper userMapper;

    public AdminOrderQueryService(
            AdminService adminService,
            OrderMapper orderMapper,
            MerchantOrderMapper merchantOrderMapper,
            OrderItemMapper orderItemMapper,
            SettlementRecordMapper settlementRecordMapper,
            ReturnRequestMapper returnRequestMapper,
            MerchantMapper merchantMapper,
            UserMapper userMapper) {

        this.adminService = adminService;
        this.orderMapper = orderMapper;
        this.merchantOrderMapper = merchantOrderMapper;
        this.orderItemMapper = orderItemMapper;
        this.settlementRecordMapper = settlementRecordMapper;
        this.returnRequestMapper = returnRequestMapper;
        this.merchantMapper = merchantMapper;
        this.userMapper = userMapper;
    }

    /**
     * 全平台订单分页，不按买家或商家过滤。
     */
    public Map<String, Object> listOrders(
            String authorization,
            String keyword,
            String status,
            Integer page,
            Integer size) {

        adminService.requireAdmin(authorization);

        int currentPage = normalizePage(page);
        int pageSize = normalizeSize(size);
        long offset = (long) (currentPage - 1) * pageSize;

        String normalizedKeyword = normalizeKeyword(keyword);
        String normalizedStatus = normalizeKeyword(status);

        long total = orderMapper.countAdminOrders(
                normalizedKeyword, normalizedStatus);
        List<AdminOrderListItemResponse> list = orderMapper.selectAdminOrders(
                normalizedKeyword, normalizedStatus, offset, pageSize);

        Map<String, Object> data = new LinkedHashMap<>();

        data.put("list", list);
        data.put("total", total);
        data.put("page", currentPage);
        data.put("size", pageSize);
        data.put("totalPages", pageSize <= 0 ? 0 : (total + pageSize - 1) / pageSize);

        return data;
    }

    /**
     * 订单详情：主订单 + 各商家子订单 + 明细（含结算/退款状态）。
     */
    public AdminOrderDetailResponse getOrderDetail(
            String authorization, Long orderId) {

        adminService.requireAdmin(authorization);

        Order order = orderMapper.selectById(orderId);

        if (order == null) {
            throw new NotFoundException("订单不存在");
        }

        AdminOrderDetailResponse response = new AdminOrderDetailResponse();

        response.setOrderId(order.getId());
        response.setOrderNo(order.getOrderNo());
        response.setBuyerId(order.getUserId());
        response.setTotalAmount(order.getTotalAmount());
        response.setStatus(order.getStatus());
        response.setCreatedAt(order.getCreatedAt());
        response.setPaidAt(order.getPaidAt());
        response.setCompletedAt(order.getCompletedAt());
        response.setBuyerRemoved(
                order.getBuyerRemoved() == null ? 0 : order.getBuyerRemoved());

        if (order.getUserId() != null) {
            User buyer = userMapper.selectById(order.getUserId());
            response.setBuyerName(buyer == null ? null : buyer.getUsername());
        }

        List<MerchantOrder> merchantOrders = merchantOrderMapper.selectList(
                new QueryWrapper<MerchantOrder>()
                        .eq("order_id", orderId)
                        .orderByAsc("id"));

        if (merchantOrders.isEmpty()) {
            return response;
        }

        List<Long> merchantOrderIds = merchantOrders.stream()
                .map(MerchantOrder::getId)
                .toList();

        List<OrderItem> allItems =
                orderItemMapper.selectByMerchantOrderIds(merchantOrderIds);

        Map<Long, List<OrderItem>> itemsByMerchantOrder = allItems.stream()
                .collect(Collectors.groupingBy(
                        OrderItem::getMerchantOrderId,
                        LinkedHashMap::new,
                        Collectors.toList()));

        List<Long> itemIds = allItems.stream()
                .map(OrderItem::getId)
                .toList();

        Map<Long, SettlementRecord> settlementByItem = new HashMap<>();
        Map<Long, String> refundStatusByItem = new HashMap<>();

        if (!itemIds.isEmpty()) {
            List<SettlementRecord> settlements =
                    settlementRecordMapper.selectList(
                            new QueryWrapper<SettlementRecord>()
                                    .in("order_item_id", itemIds));

            for (SettlementRecord settlement : settlements) {
                settlementByItem.put(settlement.getOrderItemId(), settlement);
            }

            List<ReturnRequest> returnRequests =
                    returnRequestMapper.selectByOrderItemIds(itemIds);

            for (ReturnRequest request : returnRequests) {
                // 查询按 id 升序，后写入的即最近一次退款申请
                refundStatusByItem.put(
                        request.getOrderItemId(), request.getStatus());
            }
        }

        List<Long> merchantIds = merchantOrders.stream()
                .map(MerchantOrder::getMerchantId)
                .filter(id -> id != null)
                .distinct()
                .toList();

        Map<Long, Merchant> merchantById = merchantIds.isEmpty()
                ? Map.of()
                : merchantMapper.selectBatchIds(merchantIds).stream()
                        .collect(Collectors.toMap(
                                Merchant::getId, Function.identity()));

        List<AdminOrderDetailResponse.AdminSubOrderResponse> subOrders =
                new ArrayList<>(merchantOrders.size());

        for (MerchantOrder merchantOrder : merchantOrders) {

            AdminOrderDetailResponse.AdminSubOrderResponse subOrder =
                    new AdminOrderDetailResponse.AdminSubOrderResponse();

            subOrder.setMerchantOrderId(merchantOrder.getId());
            subOrder.setSubOrderNo(merchantOrder.getSubOrderNo());
            subOrder.setMerchantId(merchantOrder.getMerchantId());
            subOrder.setStatus(merchantOrder.getStatus());
            subOrder.setTotalAmount(merchantOrder.getTotalAmount());
            subOrder.setCompletedAt(merchantOrder.getCompletedAt());

            Merchant merchant = merchantById.get(merchantOrder.getMerchantId());

            if (merchant != null) {
                subOrder.setShopName(merchant.getShopName());
                subOrder.setMerchantLevel(merchant.getLevel());
            }

            List<OrderItem> items = itemsByMerchantOrder.getOrDefault(
                    merchantOrder.getId(), List.of());

            BigDecimal totalFee = BigDecimal.ZERO;
            BigDecimal totalSeller = BigDecimal.ZERO;
            boolean hasSettlement = false;
            boolean allSettled = !items.isEmpty();
            List<AdminOrderDetailResponse.AdminOrderItemResponse> itemResponses =
                    new ArrayList<>(items.size());

            for (OrderItem item : items) {

                AdminOrderDetailResponse.AdminOrderItemResponse itemResponse =
                        new AdminOrderDetailResponse.AdminOrderItemResponse();

                itemResponse.setOrderItemId(item.getId());
                itemResponse.setProductId(item.getProductId());
                itemResponse.setProductName(item.getProductName());
                itemResponse.setPrice(item.getPrice());
                itemResponse.setQuantity(item.getQuantity());
                itemResponse.setAmount(item.getAmount());

                SettlementRecord settlement = settlementByItem.get(item.getId());

                if (settlement != null) {
                    hasSettlement = true;
                    itemResponse.setFeeRate(settlement.getFeeRate());
                    itemResponse.setFeeAmount(settlement.getFeeAmount());
                    itemResponse.setSellerAmount(settlement.getSellerAmount());
                    itemResponse.setSettlementStatus(settlement.getStatus());

                    totalFee = totalFee.add(zeroIfNull(settlement.getFeeAmount()));
                    totalSeller = totalSeller.add(
                            zeroIfNull(settlement.getSellerAmount()));

                    allSettled = allSettled
                            && SETTLEMENT_SETTLED.equals(settlement.getStatus());
                } else {
                    itemResponse.setSettlementStatus(SETTLEMENT_UNSETTLED);
                    allSettled = false;
                }

                itemResponse.setRefundStatus(
                        refundStatusByItem.getOrDefault(item.getId(), REFUND_NONE));

                itemResponses.add(itemResponse);
            }

            subOrder.setItems(itemResponses);

            if (hasSettlement) {
                subOrder.setTotalFeeAmount(totalFee);
                subOrder.setTotalSellerAmount(totalSeller);
            } else {
                subOrder.setTotalFeeAmount(null);
                subOrder.setTotalSellerAmount(null);
            }

            subOrder.setSettlementStatus(
                    allSettled ? SETTLEMENT_SETTLED : SETTLEMENT_UNSETTLED);

            subOrders.add(subOrder);
        }

        response.setSubOrders(subOrders);

        return response;
    }

    private String normalizeKeyword(String value) {

        if (value == null) {
            return null;
        }

        String trimmed = value.trim();

        return trimmed.isEmpty() ? null : trimmed;
    }

    private int normalizePage(Integer page) {

        return page == null || page < 1 ? 1 : page;
    }

    private int normalizeSize(Integer size) {

        if (size == null || size < 1) {
            return DEFAULT_PAGE_SIZE;
        }

        return Math.min(size, MAX_PAGE_SIZE);
    }

    private BigDecimal zeroIfNull(BigDecimal value) {

        return value == null ? BigDecimal.ZERO : value;
    }
}
