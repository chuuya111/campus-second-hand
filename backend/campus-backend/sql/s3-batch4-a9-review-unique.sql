-- =============================================================
-- A9 买卖双方评价系统：review 表约束与索引迁移脚本
--
-- 目标索引：
--   1) UNIQUE uk_review_order_item_type (order_item_id, review_type)
--   2) KEY    idx_review_type_reviewee_created
--             (review_type, reviewee_id, created_at)
--
-- 幂等与结构校验策略：
--   - 执行前检查重复评价；存在重复则中止，不进行任何 DDL；
--   - 每个索引单独判断：不存在则创建；已存在且结构正确则跳过；
--     同名但结构不正确则中止并明确报错；
--   - 两个索引互不依赖，第一个成功、第二个失败后可直接安全重跑。
--
-- 前置条件：
--   1. 已通过 SELECT DATABASE() 确认当前连接的是目标库；
--   2. 执行账号具备 ALTER、CREATE ROUTINE、DROP ROUTINE 权限
--     （脚本会临时创建仅用于报错的存储过程，执行完即删除）。
--
-- 状态：仅提交脚本，尚未在开发库/测试库执行
-- 执行前必须：1) 备份；2) 重复数据检查结果为空；3) 经项目经理批准
-- =============================================================

SELECT DATABASE() AS current_database;

-- -------------------------------------------------------------
-- 1. 执行前重复数据检查（必须返回 0 行）
--    同一订单明细 + 同一评价方向只允许一条评价。
-- -------------------------------------------------------------
SELECT order_item_id, review_type, COUNT(*) AS duplicate_count
FROM review
GROUP BY order_item_id, review_type
HAVING COUNT(*) > 1;

-- 1.1 重复数据门禁：存在重复则中止，避免唯一索引创建失败
SET @a9_duplicate_count := (
    SELECT COUNT(*)
    FROM (
        SELECT order_item_id, review_type
        FROM review
        GROUP BY order_item_id, review_type
        HAVING COUNT(*) > 1
    ) dup
);

-- 临时中止过程（单条 SIGNAL，无需 DELIMITER）
DROP PROCEDURE IF EXISTS `__a9_abort_duplicate`;
DROP PROCEDURE IF EXISTS `__a9_abort_uk_structure`;
DROP PROCEDURE IF EXISTS `__a9_abort_idx_structure`;

CREATE PROCEDURE `__a9_abort_duplicate`()
  SIGNAL SQLSTATE '45000'
  SET MESSAGE_TEXT = 'A9 中止：review 存在重复 (order_item_id, review_type)，请先人工核对评价数据';

SET @a9_guard_sql := IF(
    @a9_duplicate_count > 0,
    'CALL `__a9_abort_duplicate`()',
    'SELECT ''A9 duplicate check passed'' AS result'
);
PREPARE a9_guard_stmt FROM @a9_guard_sql;
EXECUTE a9_guard_stmt;
DEALLOCATE PREPARE a9_guard_stmt;

-- -------------------------------------------------------------
-- 2. 唯一索引 uk_review_order_item_type (order_item_id, review_type)
-- -------------------------------------------------------------
SELECT index_name, non_unique, seq_in_index, column_name
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'review'
  AND index_name = 'uk_review_order_item_type'
ORDER BY seq_in_index;

SET @a9_uk_exists := (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'review'
      AND index_name = 'uk_review_order_item_type'
);

SET @a9_uk_ok := (
    SELECT IF(
        COUNT(*) = 2
        AND SUM(non_unique = 0) = 2
        AND SUM(seq_in_index = 1 AND column_name = 'order_item_id') = 1
        AND SUM(seq_in_index = 2 AND column_name = 'review_type') = 1,
        1, 0)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'review'
      AND index_name = 'uk_review_order_item_type'
);

CREATE PROCEDURE `__a9_abort_uk_structure`()
  SIGNAL SQLSTATE '45000'
  SET MESSAGE_TEXT = 'A9 中止：uk_review_order_item_type 已存在但结构不是 (order_item_id, review_type)，请人工核验后重试';

SET @a9_uk_guard_sql := IF(
    @a9_uk_exists > 0 AND @a9_uk_ok = 0,
    'CALL `__a9_abort_uk_structure`()',
    'SELECT ''A9 unique index structure check passed'' AS result'
);
PREPARE a9_uk_guard_stmt FROM @a9_uk_guard_sql;
EXECUTE a9_uk_guard_stmt;
DEALLOCATE PREPARE a9_uk_guard_stmt;

SET @a9_uk_ddl := IF(
    @a9_uk_exists = 0,
    'ALTER TABLE review ADD UNIQUE KEY uk_review_order_item_type (order_item_id, review_type)',
    'SELECT ''uk_review_order_item_type 已存在且结构正确，跳过'' AS result'
);
PREPARE a9_uk_stmt FROM @a9_uk_ddl;
EXECUTE a9_uk_stmt;
DEALLOCATE PREPARE a9_uk_stmt;

-- -------------------------------------------------------------
-- 3. 查询索引 idx_review_type_reviewee_created
--    (review_type, reviewee_id, created_at)
-- -------------------------------------------------------------
SELECT index_name, non_unique, seq_in_index, column_name
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'review'
  AND index_name = 'idx_review_type_reviewee_created'
ORDER BY seq_in_index;

SET @a9_idx_exists := (
    SELECT COUNT(*)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'review'
      AND index_name = 'idx_review_type_reviewee_created'
);

SET @a9_idx_ok := (
    SELECT IF(
        COUNT(*) = 3
        AND SUM(non_unique = 1) = 3
        AND SUM(seq_in_index = 1 AND column_name = 'review_type') = 1
        AND SUM(seq_in_index = 2 AND column_name = 'reviewee_id') = 1
        AND SUM(seq_in_index = 3 AND column_name = 'created_at') = 1,
        1, 0)
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'review'
      AND index_name = 'idx_review_type_reviewee_created'
);

CREATE PROCEDURE `__a9_abort_idx_structure`()
  SIGNAL SQLSTATE '45000'
  SET MESSAGE_TEXT = 'A9 中止：idx_review_type_reviewee_created 已存在但结构不是 (review_type, reviewee_id, created_at)，请人工核验后重试';

SET @a9_idx_guard_sql := IF(
    @a9_idx_exists > 0 AND @a9_idx_ok = 0,
    'CALL `__a9_abort_idx_structure`()',
    'SELECT ''A9 query index structure check passed'' AS result'
);
PREPARE a9_idx_guard_stmt FROM @a9_idx_guard_sql;
EXECUTE a9_idx_guard_stmt;
DEALLOCATE PREPARE a9_idx_guard_stmt;

SET @a9_idx_ddl := IF(
    @a9_idx_exists = 0,
    'ALTER TABLE review ADD KEY idx_review_type_reviewee_created (review_type, reviewee_id, created_at)',
    'SELECT ''idx_review_type_reviewee_created 已存在且结构正确，跳过'' AS result'
);
PREPARE a9_idx_stmt FROM @a9_idx_ddl;
EXECUTE a9_idx_stmt;
DEALLOCATE PREPARE a9_idx_stmt;

-- -------------------------------------------------------------
-- 4. 执行后验证：应返回 5 行
--    uk_review_order_item_type: NON_UNIQUE=0，(order_item_id, review_type)
--    idx_review_type_reviewee_created: NON_UNIQUE=1，
--      (review_type, reviewee_id, created_at)
-- -------------------------------------------------------------
SELECT index_name, non_unique, seq_in_index, column_name
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'review'
  AND index_name IN ('uk_review_order_item_type',
                     'idx_review_type_reviewee_created')
ORDER BY index_name, seq_in_index;

-- 清理临时中止过程
DROP PROCEDURE IF EXISTS `__a9_abort_duplicate`;
DROP PROCEDURE IF EXISTS `__a9_abort_uk_structure`;
DROP PROCEDURE IF EXISTS `__a9_abort_idx_structure`;

-- -------------------------------------------------------------
-- 5. 回滚（仅在需要撤销本次迁移时人工执行）
--    ALTER TABLE review DROP INDEX uk_review_order_item_type;
--    ALTER TABLE review DROP INDEX idx_review_type_reviewee_created;
-- -------------------------------------------------------------
