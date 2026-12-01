-- =====================================================================
-- S5-8-14 资金测试专用数据（仅允许在 campus_second_hand_test 中执行）
-- 统一标识前缀：S5814_TEST_
-- 本脚本只包含 INSERT，不包含 UPDATE / DELETE / DDL，不复制开发库任何数据
-- =====================================================================

-- 1. 平台账户：id=1，余额 0.00
INSERT INTO platform_account (id, account_name, balance)
VALUES (1, 'S5814_TEST_平台账户', 0.00);

-- 2. 测试用户：两个买家 + 两个商家用户（真实角色 USER，状态 ACTIVE）
INSERT INTO sys_user (username, password, real_name, phone, email, role, status, created_at, updated_at) VALUES
('S5814_TEST_buyer_rich', '$2a$10$3DDotMwMDNBfRxsvk0L0f.Lr2DiNemDf7IB86OQBkt0gOaNZ6HYOC', 'S5814 充足买家', '13800008141', 's5814_buyer_rich@test.local', 'USER', 'ACTIVE', NOW(), NOW()),
('S5814_TEST_buyer_poor', '$2a$10$3DDotMwMDNBfRxsvk0L0f.Lr2DiNemDf7IB86OQBkt0gOaNZ6HYOC', 'S5814 余额不足买家', '13800008142', 's5814_buyer_poor@test.local', 'USER', 'ACTIVE', NOW(), NOW()),
('S5814_TEST_merchant_1', '$2a$10$3DDotMwMDNBfRxsvk0L0f.Lr2DiNemDf7IB86OQBkt0gOaNZ6HYOC', 'S5814 商家用户一', '13800008143', 's5814_merchant_1@test.local', 'USER', 'ACTIVE', NOW(), NOW()),
('S5814_TEST_merchant_2', '$2a$10$3DDotMwMDNBfRxsvk0L0f.Lr2DiNemDf7IB86OQBkt0gOaNZ6HYOC', 'S5814 商家用户二', '13800008144', 's5814_merchant_2@test.local', 'USER', 'ACTIVE', NOW(), NOW());

-- 3. 测试商家：绑定专用测试用户，审核通过，fee_rate 取合法值（0 至 1 之间）
INSERT INTO merchant (user_id, shop_name, shop_description, id_card_image, business_license_image, level, fee_rate, satisfaction_rate, audit_status, created_at)
SELECT u.id, 'S5814_TEST_店铺一', 'S5-8-14 资金测试专用商家一', 'https://example.com/s5814/id_card_1.png', 'https://example.com/s5814/license_1.png', 1, 0.0500, 100.00, 'APPROVED', NOW()
FROM sys_user u WHERE u.username = 'S5814_TEST_merchant_1';

INSERT INTO merchant (user_id, shop_name, shop_description, id_card_image, business_license_image, level, fee_rate, satisfaction_rate, audit_status, created_at)
SELECT u.id, 'S5814_TEST_店铺二', 'S5-8-14 资金测试专用商家二', 'https://example.com/s5814/id_card_2.png', 'https://example.com/s5814/license_2.png', 1, 0.0300, 100.00, 'APPROVED', NOW()
FROM sys_user u WHERE u.username = 'S5814_TEST_merchant_2';

-- 4. 测试钱包：充足买家 500.00，余额不足买家 1.00，商家钱包 0.00
INSERT INTO wallet (user_id, balance)
SELECT id, 500.00 FROM sys_user WHERE username = 'S5814_TEST_buyer_rich';

INSERT INTO wallet (user_id, balance)
SELECT id, 1.00 FROM sys_user WHERE username = 'S5814_TEST_buyer_poor';

INSERT INTO wallet (user_id, balance)
SELECT id, 0.00 FROM sys_user WHERE username = 'S5814_TEST_merchant_1';

INSERT INTO wallet (user_id, balance)
SELECT id, 0.00 FROM sys_user WHERE username = 'S5814_TEST_merchant_2';

-- 5. 测试分类：供商品挂载，状态启用
INSERT INTO category (name, parent_id, sort_order, status, created_at)
VALUES ('S5814_TEST_分类', NULL, 0, 1, NOW());

-- 6. 测试商品：每个商家一件，审核通过后处于在售状态、库存充足
INSERT INTO product (merchant_id, category_id, name, description, price, stock, sales, condition_level, negotiable, status, created_at, updated_at, deleted, deleted_at)
SELECT m.id, c.id, 'S5814_TEST_商品A', 'S5-8-14 资金测试专用商品A', 100.00, 10, 0, '九成新', 0, 'ON_SALE', NOW(), NOW(), 0, NULL
FROM merchant m
JOIN sys_user u ON u.id = m.user_id
JOIN category c ON c.name = 'S5814_TEST_分类'
WHERE u.username = 'S5814_TEST_merchant_1';

INSERT INTO product (merchant_id, category_id, name, description, price, stock, sales, condition_level, negotiable, status, created_at, updated_at, deleted, deleted_at)
SELECT m.id, c.id, 'S5814_TEST_商品B', 'S5-8-14 资金测试专用商品B', 50.00, 5, 0, '九成新', 0, 'ON_SALE', NOW(), NOW(), 0, NULL
FROM merchant m
JOIN sys_user u ON u.id = m.user_id
JOIN category c ON c.name = 'S5814_TEST_分类'
WHERE u.username = 'S5814_TEST_merchant_2';

-- 7. 商品图片
INSERT INTO product_image (product_id, image_url, sort_order)
SELECT p.id, 'https://example.com/s5814/product_a.png', 0
FROM product p WHERE p.name = 'S5814_TEST_商品A';

INSERT INTO product_image (product_id, image_url, sort_order)
SELECT p.id, 'https://example.com/s5814/product_b.png', 0
FROM product p WHERE p.name = 'S5814_TEST_商品B';

-- 8. 商品审核记录：审核通过（与商品在售状态一致）
INSERT INTO product_audit (product_id, audit_status, audit_remark, auditor_id, audit_time, created_at)
SELECT p.id, 'APPROVED', 'S5-8-14 资金测试预置审核通过', NULL, NOW(), NOW()
FROM product p WHERE p.name = 'S5814_TEST_商品A';

INSERT INTO product_audit (product_id, audit_status, audit_remark, auditor_id, audit_time, created_at)
SELECT p.id, 'APPROVED', 'S5-8-14 资金测试预置审核通过', NULL, NOW(), NOW()
FROM product p WHERE p.name = 'S5814_TEST_商品B';

-- 9. 第二个启用分类：供商品分页测试验证按分类筛选
INSERT INTO category (name, parent_id, sort_order, status, created_at)
VALUES ('S5814_TEST_分类B', NULL, 0, 1, NOW());

-- 10. 测试管理员：供管理员分类列表等只读接口测试使用（密码同测试买家）
INSERT INTO sys_user (username, password, real_name, phone, email, role, status, created_at, updated_at) VALUES
('S5814_TEST_admin', '$2a$10$3DDotMwMDNBfRxsvk0L0f.Lr2DiNemDf7IB86OQBkt0gOaNZ6HYOC', 'S5814 测试管理员', '13800008145', 's5814_admin@test.local', 'ADMIN', 'ACTIVE', NOW(), NOW());
