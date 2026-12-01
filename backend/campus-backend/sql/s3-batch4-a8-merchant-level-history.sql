-- =============================================================
-- A8 第一阶段：商家等级调整历史表
-- 可重复执行（CREATE TABLE IF NOT EXISTS），尚未在开发库执行
-- 执行前请确认已备份，并经项目经理批准
--
-- 执行顺序依赖：
--   - 本脚本只创建 A8-1 版本结构（无 change_type / evaluation_period，
--     operator_id 为 NOT NULL）；
--   - 必须随后继续执行 A8-2
--     （s3-batch5-a8-merchant-level-evaluation.sql），由其补充上述字段
--     并将 operator_id 调整为可空；
--   - 仅执行本脚本不能视为 A8 迁移完成。
-- =============================================================

SELECT DATABASE() AS current_database;

-- 1. 执行前检查：表是否已存在（存在则跳过建表，不会重复创建）
SELECT COUNT(*) AS table_exists
FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND table_name = 'merchant_level_history';

-- 2. 建表
CREATE TABLE IF NOT EXISTS `merchant_level_history` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '等级变更历史ID',
  `merchant_id` bigint NOT NULL COMMENT '商家ID',
  `old_level` tinyint NOT NULL COMMENT '原等级（1-5）',
  `new_level` tinyint NOT NULL COMMENT '新等级（1-5）',
  `old_fee_rate` decimal(5,4) NOT NULL COMMENT '原手续费率快照',
  `new_fee_rate` decimal(5,4) NOT NULL COMMENT '新手续费率快照',
  `operator_id` bigint NOT NULL COMMENT '操作管理员用户ID',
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

-- 3. 执行后验证
--    注意：此处为 A8-1 结构；change_type / evaluation_period 与可空
--    operator_id 由后续 A8-2 脚本补齐，验证时不应将其视为缺失错误。
SHOW CREATE TABLE `merchant_level_history`;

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

-- 4. 回滚（仅在需要撤销本次迁移时人工执行）
-- DROP TABLE IF EXISTS `merchant_level_history`;
