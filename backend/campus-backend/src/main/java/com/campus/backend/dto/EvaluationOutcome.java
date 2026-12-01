package com.campus.backend.dto;

/**
 * 单个商家一次自动评估的处理结果。
 */
public enum EvaluationOutcome {

    /** 升级一级 */
    UPGRADE,

    /** 降级一级 */
    DOWNGRADE,

    /** 已评估但等级不变 */
    NONE,

    /** 处于保护期，跳过自动调级 */
    SKIP_PROTECTED,

    /** 本周期已处理过（幂等跳过） */
    ALREADY_PROCESSED
}
