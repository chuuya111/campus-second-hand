package com.campus.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商家等级调整历史。
 *
 * <p>只记录等级真正发生变化的操作；原/新费率均保存快照，
 * 不修改历史结算记录。</p>
 */
@Data
@TableName("merchant_level_history")
public class MerchantLevelHistory {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("merchant_id")
    private Long merchantId;

    @TableField("old_level")
    private Integer oldLevel;

    @TableField("new_level")
    private Integer newLevel;

    @TableField("old_fee_rate")
    private BigDecimal oldFeeRate;

    @TableField("new_fee_rate")
    private BigDecimal newFeeRate;

    @TableField("operator_id")
    private Long operatorId;

    /** MANUAL：管理员手动调级；AUTO：月度自动评估调级 */
    @TableField("change_type")
    private String changeType;

    /** 自动调级所属评估周期 yyyy-MM，手动调级为空 */
    @TableField("evaluation_period")
    private String evaluationPeriod;

    private String reason;

    @TableField("created_at")
    private LocalDateTime createdAt;
}
