package com.campus.backend.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 管理员查看的商家等级评估详情。
 */
@Data
public class AdminMerchantEvaluationResponse {

    private Long merchantId;

    private String shopName;

    private String auditStatus;

    private Integer level;

    private BigDecimal feeRate;

    private LocalDateTime createdAt;

    // ==================== 近 12 个月统计 ====================

    private Integer validReviewCount;

    private BigDecimal averageRating;

    private BigDecimal satisfactionRate;

    private BigDecimal settledAmount;

    private Integer completedOrderCount;

    // ==================== 保护期 ====================

    private boolean protectedNow;

    /** NEW_MERCHANT / MANUAL_CHANGE / null */
    private String protectionType;

    private LocalDateTime protectionUntil;

    // ==================== 最近一次评估 ====================

    private LocalDateTime lastEvaluatedAt;

    private String lastEvaluationPeriod;

    private String lastEvaluationAction;

    private String lastEvaluationReason;

    private Boolean lastRiskFlag;

    private Integer lastRiskStreak;
}
