-- =============================================================
-- 第七阶段：商品原价（original_price）与尺寸（size）字段扩展
--
-- 目的：
--   1) product 新增 original_price decimal(10,2) NULL，仅用于展示优惠前价格；
--   2) product 新增 size varchar(100) NULL，允许为空；
--   3) 已有商品保持 NULL，读取时按“无原价/未填写尺寸”兼容展示。
--
-- 安全说明：
--   - 只新增可空列，不修改、不删除、不回填任何历史商品数据；
--   - 不修改订单、订单明细、购物车、钱包、结算记录和资金流水；
--   - 不改动 price 字段及其业务含义，下单与支付继续使用 price；
--   - 脚本幂等：列已存在且类型正确时自动跳过；
--   - 列同名但类型不符时中止执行，要求人工核验。
--
-- 前置条件：
--   1) 当前连接必须是 campus_second_hand 或 campus_second_hand_test；
--   2) 执行账号需要 ALTER、CREATE ROUTINE、DROP ROUTINE 权限
--      （脚本会临时创建仅用于报错的存储过程，执行完即删除）。
--
-- 执行方式：
--   需在同一会话内逐条执行（用户变量为会话级）。
--   开发库执行须由项目经理确认后再进行。
-- =============================================================

SELECT DATABASE() AS current_database;

-- -------------------------------------------------------------
-- 0. 临时中止过程（过程体为单条 SIGNAL，无需 DELIMITER）
-- -------------------------------------------------------------
DROP PROCEDURE IF EXISTS `__s7_abort_database`;
DROP PROCEDURE IF EXISTS `__s7_abort_missing_table`;
DROP PROCEDURE IF EXISTS `__s7_abort_original_price_structure`;
DROP PROCEDURE IF EXISTS `__s7_abort_size_structure`;

CREATE PROCEDURE `__s7_abort_database`()
  SIGNAL SQLSTATE '45000'
  SET MESSAGE_TEXT = 'S7 中止：当前数据库不是 campus_second_hand 或 campus_second_hand_test';

CREATE PROCEDURE `__s7_abort_missing_table`()
  SIGNAL SQLSTATE '45000'
  SET MESSAGE_TEXT = 'S7 中止：当前数据库缺少 product 表';

CREATE PROCEDURE `__s7_abort_original_price_structure`()
  SIGNAL SQLSTATE '45000'
  SET MESSAGE_TEXT = 'S7 中止：product.original_price 已存在但类型不是 decimal(10,2)，请人工核验';

CREATE PROCEDURE `__s7_abort_size_structure`()
  SIGNAL SQLSTATE '45000'
  SET MESSAGE_TEXT = 'S7 中止：product.size 已存在但类型不是 varchar(100)，请人工核验';

-- -------------------------------------------------------------
-- 1. 数据库名称校验
-- -------------------------------------------------------------
SET @s7_database := IFNULL(DATABASE(), '');

SET @s7_database_guard := IF(
    @s7_database IN ('campus_second_hand', 'campus_second_hand_test'),
    'SELECT ''S7 database check passed'' AS result',
    'CALL `__s7_abort_database`()'
);
PREPARE s7_database_stmt FROM @s7_database_guard;
EXECUTE s7_database_stmt;
DEALLOCATE PREPARE s7_database_stmt;

-- -------------------------------------------------------------
-- 2. product 表存在性校验
-- -------------------------------------------------------------
SET @s7_product_exists := (
    SELECT COUNT(*)
    FROM information_schema.tables
    WHERE table_schema = @s7_database
      AND table_name = 'product'
);

SET @s7_table_guard := IF(
    @s7_product_exists = 1,
    'SELECT ''S7 product table check passed'' AS result',
    'CALL `__s7_abort_missing_table`()'
);
PREPARE s7_table_stmt FROM @s7_table_guard;
EXECUTE s7_table_stmt;
DEALLOCATE PREPARE s7_table_stmt;

-- -------------------------------------------------------------
-- 3. 执行前字段快照
-- -------------------------------------------------------------
SELECT column_name, column_type, is_nullable, column_default, column_comment
FROM information_schema.columns
WHERE table_schema = @s7_database
  AND table_name = 'product'
  AND column_name IN ('original_price', 'size')
ORDER BY column_name;

SET @s7_original_price_exists := (
    SELECT COUNT(*)
    FROM information_schema.columns
    WHERE table_schema = @s7_database
      AND table_name = 'product'
      AND column_name = 'original_price'
);

SET @s7_original_price_ok := (
    SELECT IF(
        COUNT(*) = 1 AND SUM(column_type = 'decimal(10,2)') = 1,
        1, 0)
    FROM information_schema.columns
    WHERE table_schema = @s7_database
      AND table_name = 'product'
      AND column_name = 'original_price'
);

SET @s7_size_exists := (
    SELECT COUNT(*)
    FROM information_schema.columns
    WHERE table_schema = @s7_database
      AND table_name = 'product'
      AND column_name = 'size'
);

SET @s7_size_ok := (
    SELECT IF(
        COUNT(*) = 1 AND SUM(column_type = 'varchar(100)') = 1,
        1, 0)
    FROM information_schema.columns
    WHERE table_schema = @s7_database
      AND table_name = 'product'
      AND column_name = 'size'
);

SET @s7_structure_guard := IF(
    (@s7_original_price_exists > 0 AND @s7_original_price_ok = 0),
    'CALL `__s7_abort_original_price_structure`()',
    IF(
        (@s7_size_exists > 0 AND @s7_size_ok = 0),
        'CALL `__s7_abort_size_structure`()',
        'SELECT ''S7 column structure check passed'' AS result'
    )
);
PREPARE s7_structure_stmt FROM @s7_structure_guard;
EXECUTE s7_structure_stmt;
DEALLOCATE PREPARE s7_structure_stmt;

-- -------------------------------------------------------------
-- 4. 幂等新增字段（只新增可空列，不回填数据）
-- -------------------------------------------------------------
SET @s7_original_price_ddl := IF(
    @s7_original_price_exists = 0,
    'ALTER TABLE `product` ADD COLUMN `original_price` decimal(10,2) DEFAULT NULL COMMENT ''商品原价，仅用于展示优惠前价格，可为空'' AFTER `price`',
    'SELECT ''product.original_price 已存在，跳过'' AS result'
);
PREPARE s7_original_price_stmt FROM @s7_original_price_ddl;
EXECUTE s7_original_price_stmt;
DEALLOCATE PREPARE s7_original_price_stmt;

SET @s7_size_ddl := IF(
    @s7_size_exists = 0,
    'ALTER TABLE `product` ADD COLUMN `size` varchar(100) DEFAULT NULL COMMENT ''商品尺寸，可为空'' AFTER `condition_level`',
    'SELECT ''product.size 已存在，跳过'' AS result'
);
PREPARE s7_size_stmt FROM @s7_size_ddl;
EXECUTE s7_size_stmt;
DEALLOCATE PREPARE s7_size_stmt;

-- -------------------------------------------------------------
-- 5. 执行后验校：应返回 2 行，类型分别为 decimal(10,2) / varchar(100)
-- -------------------------------------------------------------
SELECT column_name, column_type, is_nullable, column_default
FROM information_schema.columns
WHERE table_schema = @s7_database
  AND table_name = 'product'
  AND column_name IN ('original_price', 'size')
ORDER BY column_name;

SHOW CREATE TABLE `product`;

-- 旧数据兼容性确认：只统计，不修改
SELECT
    COUNT(*) AS total_products,
    SUM(original_price IS NULL) AS original_price_null_count,
    SUM(size IS NULL) AS size_null_count
FROM `product`;

-- 清理临时中止过程
DROP PROCEDURE IF EXISTS `__s7_abort_database`;
DROP PROCEDURE IF EXISTS `__s7_abort_missing_table`;
DROP PROCEDURE IF EXISTS `__s7_abort_original_price_structure`;
DROP PROCEDURE IF EXISTS `__s7_abort_size_structure`;

-- -------------------------------------------------------------
-- 回滚（人工执行，谨慎；会丢失已录入的原价与尺寸数据）：
--   ALTER TABLE product DROP COLUMN original_price;
--   ALTER TABLE product DROP COLUMN size;
-- -------------------------------------------------------------
