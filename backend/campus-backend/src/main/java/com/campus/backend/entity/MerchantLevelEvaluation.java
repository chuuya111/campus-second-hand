package com.campus.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商家动态等级月度评估记录。
 *
 * <p>(merchant_id, period) 唯一约束保证同一商家同一评估周期只处理一次，
 * 用于定时任务幂等与连续降级风险计数。</p>
 */
@Data
@TableName("merchant_level_evaluation")
public class MerchantLevelEvaluation {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("merchant_id")
    private Long merchantId;

    /** 评估周期 yyyy-MM */
    private String period;

    @TableField("evaluated_at")
    private LocalDateTime evaluatedAt;

    @TableField("valid_review_count")
    private Integer validReviewCount;

    @TableField("average_rating")
    private BigDecimal averageRating;

    @TableField("satisfaction_rate")
    private BigDecimal satisfactionRate;

    @TableField("settled_amount")
    private BigDecimal settledAmount;

    @TableField("completed_order_count")
    private Integer completedOrderCount;

    @TableField("risk_flag")
    private Boolean riskFlag;

    @TableField("risk_streak")
    private Integer riskStreak;

    /** UPGRADE / DOWNGRADE / NONE / PROTECTED */
    private String action;

    @TableField("old_level")
    private Integer oldLevel;

    @TableField("new_level")
    private Integer newLevel;

    @TableField("old_fee_rate")
    private BigDecimal oldFeeRate;

    @TableField("new_fee_rate")
    private BigDecimal newFeeRate;

    private String reason;

    @TableField("created_at")
    private LocalDateTime createdAt;
}
