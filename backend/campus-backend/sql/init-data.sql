-- =============================================================
-- 校园二手交易平台 基础初始化数据（init-data.sql）
-- 适用环境：MySQL 8.0+，字符集 utf8mb4，时区 Asia/Shanghai
-- 执行顺序：先执行 schema.sql 建表，再执行本文件
-- -------------------------------------------------------------
-- 说明：
-- 1. 本文件只包含“新环境可安全重建”的基础数据：
--    - 4 个无重复的常用商品分类
--    - 1 条平台主账户占位记录（余额 0.00，支付/结算流程的前置条件）
-- 2. 不包含任何用户、钱包、订单、资金流水、结算记录、商品等业务数据，
--    不复制开发库/测试库中的余额、密码哈希或任何测试种子数据。
-- 3. 所有插入均带 NOT EXISTS 条件，可重复执行，不会产生重复分类或重复平台账户。
-- 4. 出于安全考虑，本文件不创建管理员账号，管理员开通方式见 sql/README.md。
-- =============================================================

SET NAMES utf8mb4;

-- -------------------------------------------------------------
-- 1. 基础商品分类（仅保留名称不重复的 4 个常用分类）
-- -------------------------------------------------------------
INSERT INTO `category` (`name`, `parent_id`, `sort_order`, `status`)
SELECT '数码产品', NULL, 1, 1 FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `category` WHERE `name` = '数码产品' AND `parent_id` IS NULL
);

INSERT INTO `category` (`name`, `parent_id`, `sort_order`, `status`)
SELECT '书籍教材', NULL, 2, 1 FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `category` WHERE `name` = '书籍教材' AND `parent_id` IS NULL
);

INSERT INTO `category` (`name`, `parent_id`, `sort_order`, `status`)
SELECT '生活用品', NULL, 3, 1 FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `category` WHERE `name` = '生活用品' AND `parent_id` IS NULL
);

INSERT INTO `category` (`name`, `parent_id`, `sort_order`, `status`)
SELECT '运动用品', NULL, 4, 1 FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `category` WHERE `name` = '运动用品' AND `parent_id` IS NULL
);

-- -------------------------------------------------------------
-- 2. 平台主账户占位记录（支付、结算代码固定读取 id = 1）
--    余额固定为 0.00，不属于业务资金数据；已存在则跳过。
-- -------------------------------------------------------------
INSERT INTO `platform_account` (`id`, `account_name`, `balance`)
SELECT 1, '平台主账户', 0.00 FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM `platform_account` WHERE `id` = 1
);
