package com.campus.backend.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 商家近 12 个月统计指标。
 */
@Data
public class MerchantEvaluationStats {

    /** 有效评价数量（已排除退款成功的评价） */
    private int validReviewCount;

    /** 有效评价平均星级，无有效评价时为 null */
    private BigDecimal averageRating;

    /** 满意度 = 平均星级 ÷ 5 × 100%，无有效评价时为 null */
    private BigDecimal satisfactionRate;

    /** 已结算交易额（已扣除成功退款金额） */
    private BigDecimal settledAmount;

    /** 完成并结算的订单数 */
    private int completedOrderCount;
}
