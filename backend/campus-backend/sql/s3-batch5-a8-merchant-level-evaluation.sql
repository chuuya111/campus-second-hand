-- =============================================================
-- A8 第二阶段：商家动态等级评估
-- 包含：
--   1) merchant_level_evaluation 评估记录表（含周期唯一约束）
--   2) merchant_level_history 补充 change_type / evaluation_period，
--      并将 operator_id 调整为可空（自动调级无管理员操作人）
--
-- 执行顺序依赖：
--   - 本脚本必须在 A8-1（s3-batch4-a8-merchant-level-history.sql）之后执行，
--     但脚本自身也具备“历史表不存在时按最终结构建表”的能力；
--   - A8-1 单独执行后，实体/Mapper 所需的 change_type、evaluation_period
--     与可空 operator_id 尚不完整，不能视为迁移完成。
--
-- 幂等性：
--   - 建表使用 CREATE TABLE IF NOT EXISTS；
--   - change_type / evaluation_period 先查 information_schema 再决定是否补列；
--   - operator_id 先查 is_nullable，仅在为 NO 时执行 MODIFY；
--   - 可重复执行，不会重复建表或报错。
--
-- 脚本可重复执行；尚未在开发库执行，需项目经理批准后执行
-- =============================================================

-- -------------------------------------------------------------
-- 0. 执行前检查：相关表与列是否存在
-- -------------------------------------------------------------
SELECT DATABASE() AS current_database;

SELECT table_name, column_name, is_nullable
FROM information_schema.columns
WHERE table_schema = DATABASE()
  AND table_name IN ('merchant', 'merchant_level_history')
  AND column_name IN ('id', 'change_type', 'evaluation_period', 'operator_id')
ORDER BY table_name, column_name;

SELECT COUNT(*) AS history_table_exists
FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND table_name = 'merchant_level_history';

SELECT COUNT(*) AS evaluation_table_exists
FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND table_name = 'merchant_level_evaluation';

-- -------------------------------------------------------------
-- 1. 等级历史表（若第一阶段脚本未执行，则按最新结构创建）
--    最终结构与实体 MerchantLevelHistory 一致：
--    operator_id 可空，含 change_type / evaluation_period
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `merchant_level_history` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '等级变更历史ID',
  `merchant_id` bigint NOT NULL COMMENT '商家ID',
  `old_level` tinyint NOT NULL COMMENT '原等级（1-5）',
  `new_level` tinyint NOT NULL COMMENT '新等级（1-5）',
  `old_fee_rate` decimal(5,4) NOT NULL COMMENT '原手续费率快照',
  `new_fee_rate` decimal(5,4) NOT NULL COMMENT '新手续费率快照',
  `operator_id` bigint DEFAULT NULL COMMENT '操作管理员ID；自动调级为NULL',
  `change_type` varchar(20) NOT NULL DEFAULT 'MANUAL'
    COMMENT '变更类型：MANUAL管理员手动，AUTO自动评估',
  `evaluation_period` char(7) DEFAULT NULL COMMENT '自动调级所属评估周期 yyyy-MM',
  `reason` varchar(255) NOT NULL COMMENT '调整原因',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '变更时间',
  PRIMARY KEY (`id`),
  KEY `idx_merchant_level_history_merchant` (`merchant_id`, `created_at`),
  KEY `idx_merchant_level_history_operator` (`operator_id`),
  CONSTRAINT `fk_merchant_level_history_merchant`
    FOREIGN KEY (`merchant_id`) REFERENCES `merchant` (`id`),
  CONSTRAINT `fk_merchant_level_history_operator`
    FOREIGN KEY (`operator_id`) REFERENCES `sys_user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='商家等级调整历史';

-- 1.1 已存在旧版历史表（A8-1）时补充 change_type
SET @a8_change_type_exists := (
  SELECT COUNT(*)
  FROM information_schema.columns
  WHERE table_schema = DATABASE()
    AND table_name = 'merchant_level_history'
    AND column_name = 'change_type'
);

SET @ddl = IF(
  @a8_change_type_exists = 0,
  'ALTER TABLE `merchant_level_history` ADD COLUMN `change_type` varchar(20) NOT NULL DEFAULT ''MANUAL'' COMMENT ''变更类型：MANUAL管理员手动，AUTO自动评估'' AFTER `operator_id`',
  'SELECT ''change_type already exists'''
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 1.2 已存在旧版历史表（A8-1）时补充 evaluation_period
SET @a8_evaluation_period_exists := (
  SELECT COUNT(*)
  FROM information_schema.columns
  WHERE table_schema = DATABASE()
    AND table_name = 'merchant_level_history'
    AND column_name = 'evaluation_period'
);

SET @ddl = IF(
  @a8_evaluation_period_exists = 0,
  'ALTER TABLE `merchant_level_history` ADD COLUMN `evaluation_period` char(7) DEFAULT NULL COMMENT ''自动调级所属评估周期 yyyy-MM'' AFTER `change_type`',
  'SELECT ''evaluation_period already exists'''
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 1.3 operator_id 允许为空（自动调级无管理员操作人）
SET @a8_operator_nullable := (
  SELECT is_nullable
  FROM information_schema.columns
  WHERE table_schema = DATABASE()
    AND table_name = 'merchant_level_history'
    AND column_name = 'operator_id'
);

SET @ddl = IF(
  @a8_operator_nullable = 'NO',
  'ALTER TABLE `merchant_level_history` MODIFY COLUMN `operator_id` bigint DEFAULT NULL COMMENT ''操作管理员ID；自动调级为NULL''',
  'SELECT ''operator_id 已可空，跳过'''
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- -------------------------------------------------------------
-- 2. 评估记录表
--    uk_eval_merchant_period 保证同一商家同一周期只处理一次，
--    从而保证定时任务重复触发、服务重启后不会重复累计。
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `merchant_level_evaluation` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '评估记录ID',
  `merchant_id` bigint NOT NULL COMMENT '商家ID',
  `period` char(7) NOT NULL COMMENT '评估周期 yyyy-MM',
  `evaluated_at` datetime NOT NULL COMMENT '评估时间',
  `valid_review_count` int NOT NULL DEFAULT 0 COMMENT '近12个月有效评价数',
  `average_rating` decimal(3,2) DEFAULT NULL COMMENT '近12个月有效评价平均星级',
  `satisfaction_rate` decimal(5,2) DEFAULT NULL COMMENT '满意度=平均星级/5*100',
  `settled_amount` decimal(14,2) NOT NULL DEFAULT 0.00
    COMMENT '近12个月已结算交易额（已扣除成功退款）',
  `completed_order_count` int NOT NULL DEFAULT 0 COMMENT '近12个月完成并结算订单数',
  `risk_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '本次是否出现降级风险',
  `risk_streak` int NOT NULL DEFAULT 0 COMMENT '当前连续降级风险次数',
  `action` varchar(20) NOT NULL DEFAULT 'NONE'
    COMMENT '处理结果：UPGRADE/DOWNGRADE/NONE/PROTECTED',
  `old_level` tinyint NOT NULL COMMENT '评估前等级',
  `new_level` tinyint NOT NULL COMMENT '评估后等级',
  `old_fee_rate` decimal(5,4) NOT NULL COMMENT '评估前费率',
  `new_fee_rate` decimal(5,4) NOT NULL COMMENT '评估后费率',
  `reason` varchar(500) NOT NULL COMMENT '评估说明（含触发条件与统计数据）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_eval_merchant_period` (`merchant_id`, `period`),
  KEY `idx_eval_period` (`period`),
  KEY `idx_eval_merchant_evaluated` (`merchant_id`, `evaluated_at`),
  CONSTRAINT `fk_eval_merchant`
    FOREIGN KEY (`merchant_id`) REFERENCES `merchant` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='商家动态等级月度评估记录';

-- -------------------------------------------------------------
-- 2.1 评估表周期重复检查（必须返回 0 行）
--     评估表已由 uk_eval_merchant_period 保证唯一；此处用于执行后复核。
-- -------------------------------------------------------------
SELECT merchant_id, period, COUNT(*) AS duplicate_count
FROM merchant_level_evaluation
GROUP BY merchant_id, period
HAVING COUNT(*) > 1;

-- -------------------------------------------------------------
-- 3. 执行后验证
-- -------------------------------------------------------------
SHOW CREATE TABLE `merchant_level_history`;
SHOW CREATE TABLE `merchant_level_evaluation`;

SELECT column_name, column_type, is_nullable, column_default
FROM information_schema.columns
WHERE table_schema = DATABASE()
  AND table_name = 'merchant_level_history'
ORDER BY ordinal_position;

SELECT index_name, non_unique, seq_in_index, column_name
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'merchant_level_history'
ORDER BY index_name, seq_in_index;

SELECT column_name, column_type, is_nullable, column_default
FROM information_schema.columns
WHERE table_schema = DATABASE()
  AND table_name = 'merchant_level_evaluation'
ORDER BY ordinal_position;

SELECT index_name, non_unique, seq_in_index, column_name
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'merchant_level_evaluation'
ORDER BY index_name, seq_in_index;

SELECT COUNT(*) AS evaluation_table_exists
FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND table_name = 'merchant_level_evaluation';

-- 验证 operator_id 已可空：应返回 YES
SELECT is_nullable
FROM information_schema.columns
WHERE table_schema = DATABASE()
  AND table_name = 'merchant_level_history'
  AND column_name = 'operator_id';

-- -------------------------------------------------------------
-- 4. 回滚说明（人工执行，谨慎）
--    回滚前先备份两张表数据。
-- -------------------------------------------------------------
-- DROP TABLE IF EXISTS `merchant_level_evaluation`;
-- ALTER TABLE `merchant_level_history` DROP COLUMN `evaluation_period`;
-- ALTER TABLE `merchant_level_history` DROP COLUMN `change_type`;
-- ALTER TABLE `merchant_level_history`
--   MODIFY COLUMN `operator_id` bigint NOT NULL;
