package com.campus.backend.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 退货申请展示数据（买家/商家共用）。
 */
@Data
public class ReturnRequestResponse {

    private Long id;

    private Long orderItemId;

    private Long orderId;

    private String orderNo;

    private Long merchantOrderId;

    private String subOrderNo;

    private Long merchantId;

    private String shopName;

    private String productName;

    private BigDecimal amount;

    private String reason;

    private String status;

    private String merchantRemark;

    private LocalDateTime createdAt;

    private LocalDateTime auditTime;
}
