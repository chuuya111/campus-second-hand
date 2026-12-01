package com.campus.backend.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商家等级调整历史项。
 */
@Data
public class MerchantLevelHistoryResponse {

    private Long id;

    private Long merchantId;

    private Integer oldLevel;

    private Integer newLevel;

    private BigDecimal oldFeeRate;

    private BigDecimal newFeeRate;

    private Long operatorId;

    private String operatorName;

    private String changeType;

    private String evaluationPeriod;

    private String reason;

    private LocalDateTime createdAt;
}
