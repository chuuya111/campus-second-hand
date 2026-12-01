package com.campus.backend.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 平台资金流水行，直接映射 platform_flow。
 */
@Data
public class PlatformFlowResponse {

    private Long id;

    private Long orderId;

    private String orderNo;

    private BigDecimal amount;

    private String recordType;

    private BigDecimal balanceBefore;

    private BigDecimal balanceAfter;

    private String description;

    private LocalDateTime createdAt;
}
