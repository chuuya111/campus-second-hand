package com.campus.backend.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 管理员订单详情：主订单 + 各商家子订单 + 明细。
 *
 * <p>手续费、费率、商家结算金额全部来自 settlement_record 结算快照，
 * 不使用商家当前等级费率倒推。</p>
 */
@Data
public class AdminOrderDetailResponse {

    private Long orderId;

    private String orderNo;

    private Long buyerId;

    private String buyerName;

    private BigDecimal totalAmount;

    private String status;

    private LocalDateTime createdAt;

    private LocalDateTime paidAt;

    private LocalDateTime completedAt;

    private Integer buyerRemoved;

    private List<AdminSubOrderResponse> subOrders = new ArrayList<>();

    /**
     * 商家子订单。
     */
    @Data
    public static class AdminSubOrderResponse {

        private Long merchantOrderId;

        private String subOrderNo;

        private Long merchantId;

        private String shopName;

        private Integer merchantLevel;

        private String status;

        private BigDecimal totalAmount;

        private LocalDateTime completedAt;

        private BigDecimal totalFeeAmount;

        private BigDecimal totalSellerAmount;

        private String settlementStatus;

        private List<AdminOrderItemResponse> items = new ArrayList<>();
    }

    /**
     * 订单明细（含结算与退款状态）。
     */
    @Data
    public static class AdminOrderItemResponse {

        private Long orderItemId;

        private Long productId;

        private String productName;

        private BigDecimal price;

        private Integer quantity;

        private BigDecimal amount;

        private BigDecimal feeRate;

        private BigDecimal feeAmount;

        private BigDecimal sellerAmount;

        private String settlementStatus;

        private String refundStatus;
    }
}
