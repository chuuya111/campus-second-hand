package com.campus.backend.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 管理员全平台订单列表项。
 */
@Data
public class AdminOrderListItemResponse {

    private Long orderId;

    private String orderNo;

    private Long buyerId;

    private String buyerName;

    private BigDecimal totalAmount;

    private String status;

    private LocalDateTime createdAt;

    private LocalDateTime paidAt;

    private LocalDateTime completedAt;

    private Integer subOrderCount;

    private String merchantNames;
}
