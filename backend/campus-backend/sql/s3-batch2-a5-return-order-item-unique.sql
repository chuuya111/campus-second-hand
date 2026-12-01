-- =============================================================
-- 批次 2 / A5 加固：return_request.order_item_id 唯一约束
--
-- 目的：
--   为“同一订单明细只能有一条退货申请”提供数据库级最终防线，
--   防止同一 order_item 并发重复申请进而导致重复退款。
--
-- 幂等与结构校验策略：
--   1) 索引不存在 -> 创建 uk_return_order_item(order_item_id)；
--   2) 索引已存在且“唯一、单列 order_item_id”结构正确 -> 跳过；
--   3) 索引同名但结构不正确 -> 中止执行并明确报错，要求人工处理；
--   4) 存在重复 order_item_id -> 中止执行，不进行任何 DDL。
--
-- 前置条件：
--   1. 已通过 SELECT DATABASE() 确认当前连接的是目标库；
--   2. 执行账号具备 ALTER、CREATE ROUTINE、DROP ROUTINE 权限
--     （脚本会临时创建一个仅用于报错的存储过程，执行完即删除）。
--
-- 安全说明：
--   - 本脚本只新增唯一索引，不修改/删除任何历史退货申请；
--   - 不修改订单、钱包、结算记录和任何资金流水；
--   - 脚本可重复执行：索引已存在且结构正确时自动跳过；
--   - 禁止在开发库直接执行，需由项目经理确认目标库后再执行。
-- =============================================================

SELECT DATABASE() AS current_database;

-- -------------------------------------------------------------
-- 1. 重复数据检查（必须返回 0 行）
-- -------------------------------------------------------------
SELECT order_item_id, COUNT(*) AS duplicate_count
FROM return_request
GROUP BY order_item_id
HAVING COUNT(*) > 1;

-- 1.1 重复数据门禁：存在重复则中止，避免 DDL 因 1062 中途失败
SET @a5_duplicate_count := (
    SELECT COUNT(*)
    FROM (
        SELECT order_item_id
        FROM return_request
        GROUP BY order_item_id
        HAVING COUNT(*) > 1
    ) dup
);

SET @a5_guard_sql := IF(
    @a5_duplicate_count > 0,
    'CALL `__a5_abort_duplicate`()',
    'SELECT ''A5 duplicate check passed'' AS result'
);

-- 先创建“中止过程”，再用动态 SQL 按条件调用：
-- 过程体为单条 SIGNAL 语句，无需 DELIMITER。
DROP PROCEDURE IF EXISTS `__a5_abort_duplicate`;
DROP PROCEDURE IF EXISTS `__a5_abort_structure`;

CREATE PROCEDURE `__a5_abort_duplicate`()
  SIGNAL SQLSTATE '45000'
  SET MESSAGE_TEXT = 'A5 中止：return_request 存在重复 order_item_id，请先人工核对退货数据';

PREPARE a5_guard_stmt FROM @a5_guard_sql;
EXECUTE a5_guard_stmt;
DEALLOCATE PREPARE a5_guard_stmt;

-- -------------------------------------------------------------
-- 2. 现有同名索引结构快照
-- -------------------------------------------------------------
SELECT index_name, non_unique, seq_in_index, column_name, index_type
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'return_request'
  AND index_name = 'uk_return_order_item'
ORDER BY seq_in_index;

SET @a5_index_exists := (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'return_request'
      AND index_name = 'uk_return_order_item'
);

-- 结构正确判定：恰好 1 列、唯一索引、列名为 order_item_id
SET @a5_structure_ok := (
    SELECT IF(
        COUNT(*) = 1
        AND SUM(non_unique = 0) = 1
        AND SUM(seq_in_index = 1 AND column_name = 'order_item_id') = 1,
        1, 0)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'return_request'
      AND index_name = 'uk_return_order_item'
);

-- -------------------------------------------------------------
-- 3. 同名索引但结构不正确 -> 中止并明确报错，要求人工处理
-- -------------------------------------------------------------
CREATE PROCEDURE `__a5_abort_structure`()
  SIGNAL SQLSTATE '45000'
  SET MESSAGE_TEXT = 'A5 中止：uk_return_order_item 已存在但结构不是“唯一单列 order_item_id”，请人工核验后重试';

SET @a5_structure_guard_sql := IF(
    @a5_index_exists > 0 AND @a5_structure_ok = 0,
    'CALL `__a5_abort_structure`()',
    'SELECT ''A5 index structure check passed'' AS result'
);
PREPARE a5_structure_stmt FROM @a5_structure_guard_sql;
EXECUTE a5_structure_stmt;
DEALLOCATE PREPARE a5_structure_stmt;

-- -------------------------------------------------------------
-- 4. 幂等新增唯一索引：仅当索引不存在时创建
-- -------------------------------------------------------------
SET @a5_ddl := IF(
    @a5_index_exists = 0,
    'ALTER TABLE return_request ADD UNIQUE KEY uk_return_order_item (order_item_id)',
    'SELECT ''uk_return_order_item 已存在且结构正确，跳过'' AS result'
);
PREPARE a5_stmt FROM @a5_ddl;
EXECUTE a5_stmt;
DEALLOCATE PREPARE a5_stmt;

-- -------------------------------------------------------------
-- 5. 执行后校验：应返回 1 行，NON_UNIQUE = 0，COLUMN_NAME = order_item_id
-- -------------------------------------------------------------
SELECT index_name, non_unique, seq_in_index, column_name
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'return_request'
  AND index_name = 'uk_return_order_item'
ORDER BY seq_in_index;

-- 清理临时中止过程
DROP PROCEDURE IF EXISTS `__a5_abort_duplicate`;
DROP PROCEDURE IF EXISTS `__a5_abort_structure`;

-- -------------------------------------------------------------
-- 回滚（人工执行，谨慎）：
--   ALTER TABLE return_request DROP INDEX uk_return_order_item;
-- -------------------------------------------------------------
