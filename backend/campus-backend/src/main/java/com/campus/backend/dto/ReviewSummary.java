package com.campus.backend.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 评价统计摘要。
 *
 * <p>星级均值、好评率、满意度是不同指标：
 * averageRating 为星级均值，positiveRate 为有效评价中 rating >= 4 的比例，
 * satisfactionRate 为有效评价平均星级 ÷ 5 × 100%。</p>
 */
@Data
public class ReviewSummary {

    /** 评价数量：该范围全部评价记录数 */
    private long reviewCount;

    /** 有效评价数量：排除对应订单明细已通过退款的评价 */
    private long validReviewCount;

    /** 有效评价中的好评数量（rating >= 4） */
    private long positiveCount;

    /** 有效评价星级均值，保留两位小数 */
    private BigDecimal averageRating;

    /** 有效评价好评率（百分比），保留两位小数 */
    private BigDecimal positiveRate;

    /**
     * 商家满意度（百分比）= 有效评价平均星级 ÷ 5 × 100%，保留两位小数。
     * 无有效评价时为 null，前端展示“暂无评价数据”，不得当作真实 0 分。
     */
    private BigDecimal satisfactionRate;
}
