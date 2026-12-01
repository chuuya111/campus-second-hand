-- ============================================================
-- 平台资金流水表
-- 数据库：campus_second_hand
-- 说明：本表用于记录平台中间账户的资金变动明细。
--       订单核心模块不产生资金变动，本表在支付、结算阶段使用。
--       使用 CREATE TABLE IF NOT EXISTS，不会删除或重建已有表。
-- ============================================================

CREATE TABLE IF NOT EXISTS `platform_flow` (
    -- 流水主键，自增
    `id`                   BIGINT        NOT NULL AUTO_INCREMENT COMMENT '平台资金流水ID',
    -- 平台账户ID，对应 platform_account.id
    `platform_account_id`  BIGINT        NOT NULL                COMMENT '平台账户ID，关联 platform_account.id',
    -- 关联主订单ID，可空（平台调整类流水不关联订单）
    `order_id`             BIGINT        DEFAULT NULL            COMMENT '关联主订单ID，关联 orders.id',
    -- 关联结算记录ID，可空（订单支付入账不关联结算）
    `settlement_record_id` BIGINT        DEFAULT NULL            COMMENT '关联结算记录ID，关联 settlement_record.id',
    -- 资金变动金额，正数入账、负数出账
    `amount`               DECIMAL(14,2) NOT NULL                COMMENT '变动金额，正数入账，负数出账',
    -- 资金变动类型：ORDER_PAYMENT / MERCHANT_SETTLEMENT / PLATFORM_ADJUSTMENT
    `record_type`          VARCHAR(30)   NOT NULL                COMMENT '变动类型：ORDER_PAYMENT订单支付入账，MERCHANT_SETTLEMENT商家结算出账，PLATFORM_ADJUSTMENT平台调整',
    -- 变动前平台账户余额
    `balance_before`       DECIMAL(14,2) NOT NULL                COMMENT '变动前余额',
    -- 变动后平台账户余额
    `balance_after`        DECIMAL(14,2) NOT NULL                COMMENT '变动后余额',
    -- 变动说明
    `description`          VARCHAR(255)  DEFAULT NULL            COMMENT '变动说明',
    -- 创建时间
    `created_at`           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',

    PRIMARY KEY (`id`),

    KEY `fk_platform_flow_account` (`platform_account_id`),
    KEY `fk_platform_flow_order` (`order_id`),
    KEY `fk_platform_flow_settlement` (`settlement_record_id`),

    CONSTRAINT `fk_platform_flow_account` FOREIGN KEY (`platform_account_id`) REFERENCES `platform_account` (`id`),
    CONSTRAINT `fk_platform_flow_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`),
    CONSTRAINT `fk_platform_flow_settlement` FOREIGN KEY (`settlement_record_id`) REFERENCES `settlement_record` (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='平台资金流水表';
