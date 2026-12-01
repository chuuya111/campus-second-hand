-- S12 买家移除订单（软删除标记）
--
-- 设计说明：
-- 1. 只新增 orders 表的两个可空/带默认值列，属于非破坏性结构变更；
-- 2. 不修改任何已有列、不触碰订单状态、金额、取消时间与订单明细；
-- 3. 买家“移除订单”仅把 buyer_removed 置为 1，订单仍完整保留，
--    商家、管理员、历史交易与资金流水查询不受影响；
-- 4. 脚本可重复执行：列已存在时跳过，不会报错。

-- buyer_removed：0 = 未移除，1 = 买家已从普通订单列表移除
SET @buyer_removed_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'orders'
      AND COLUMN_NAME = 'buyer_removed'
);

SET @ddl := IF(
    @buyer_removed_exists = 0,
    'ALTER TABLE orders ADD COLUMN buyer_removed TINYINT NOT NULL DEFAULT 0 COMMENT ''买家侧移除标记：0未移除 1已移除''',
    'SELECT 1'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- buyer_removed_at：买家执行移除的时间，仅用于追溯，不参与业务计算
SET @buyer_removed_at_exists := (
    SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'orders'
      AND COLUMN_NAME = 'buyer_removed_at'
);

SET @ddl := IF(
    @buyer_removed_at_exists = 0,
    'ALTER TABLE orders ADD COLUMN buyer_removed_at DATETIME NULL COMMENT ''买家移除订单时间''',
    'SELECT 1'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
