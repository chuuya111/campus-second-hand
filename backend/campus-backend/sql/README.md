# 数据库脚本说明

本目录用于新环境的数据库初始化。正式交付脚本为：

| 文件 | 用途 | 是否含数据 |
|---|---|---|
| `schema.sql` | 19 张表的完整结构（由开发库 `mysqldump --no-data` 导出） | 否 |
| `init-data.sql` | 基础分类与平台主账户占位数据 | 是（仅基础数据） |
| `cart.sql` | 早期单独维护的购物车表脚本，历史文件 | 是/结构 |
| `platform_flow.sql` | 早期单独维护的平台流水表脚本，历史文件 | 结构 |

新环境只需要 `schema.sql` + `init-data.sql`，其余两个文件为历史留存，不要重复导入。

> `schema.sql` 基于 `mysqldump --no-data` 导出，并清除了表级自增计数起点（保留字段自增属性），
> 使新环境的自增 ID 从 1 开始，避免沿用开发库的历史编号。

## 1. 环境要求

- MySQL 8.0 及以上（已在 8.0.45 验证导出）。
- 字符集：`utf8mb4`，排序规则 `utf8mb4_0900_ai_ci`（与脚本一致）。
- 时区：`Asia/Shanghai`（UTC+08:00）。应用 JDBC 连接串使用 `serverTimezone=Asia/Shanghai`。
- 需要具备建库、建表、建外键权限的账号。

## 2. 创建空数据库

```sql
CREATE DATABASE `campus_second_hand`
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_ai_ci;
```

> 注意：`schema.sql` 由 mysqldump 生成，每个表前带 `DROP TABLE IF EXISTS`。
> 只能导入到**新建的空库**；请勿对已有数据的库执行，否则会删除同名表。

## 3. 导入顺序

```bash
# 1) 建表（19 张表，含主键、索引、唯一约束、外键、自增、默认值）
mysql -h 127.0.0.1 -P 3306 -u root -p campus_second_hand < schema.sql

# 2) 基础数据（商品分类 + 平台主账户，可重复执行）
mysql -h 127.0.0.1 -P 3306 -u root -p campus_second_hand < init-data.sql
```

## 4. 导入后的检查

```sql
-- 应为 19
SELECT COUNT(*) FROM information_schema.tables
WHERE table_schema = 'campus_second_hand';

-- 19 张表名
SHOW TABLES;

-- 外键数量应为 30（与导出时一致）
SELECT COUNT(*) FROM information_schema.referential_constraints
WHERE constraint_schema = 'campus_second_hand';

-- 唯一索引 28 个 = 19 个主键 + 9 个业务唯一索引
SELECT COUNT(DISTINCT table_name, index_name) FROM information_schema.statistics
WHERE table_schema = 'campus_second_hand' AND non_unique = 0;

-- 平台主账户应为 1 行，余额 0.00
SELECT id, account_name, balance FROM platform_account;

-- 基础分类应为 4 行
SELECT id, name, sort_order, status FROM category ORDER BY sort_order;
```

19 张表：`cart`、`category`、`merchant`、`merchant_order`、`order_item`、`orders`、
`platform_account`、`platform_flow`、`points_record`、`product`、`product_audit`、
`product_image`、`return_request`、`review`、`settlement_record`、`sys_user`、
`user_audit`、`wallet`、`wallet_record`。

## 5. 管理员初始化缺口（重要）

出于安全原因，`init-data.sql` **不创建管理员账号，也不包含任何密码哈希**。首次部署后按以下步骤开通：

1. 通过前端注册页注册一个普通账号（注册后状态为 `PENDING`，需审核）。
2. 由数据库管理员执行（用户名替换为实际注册的用户名）：

   ```sql
   UPDATE sys_user
   SET role = 'ADMIN', status = 'ACTIVE'
   WHERE username = '你的管理员用户名';
   ```

3. 退出后重新登录，即可看到管理员入口（用户审核、商家审核、商品审核、分类管理）。

> 不要在生产环境使用弱密码；本项目不提供默认管理员账号或默认密码。

## 6. 测试库与演示库的区别

| 库名 | 用途 | 说明 |
|---|---|---|
| `campus_second_hand` | 演示/验收库 | 由本目录脚本初始化，用于启动演示 |
| `campus_second_hand_test` | 自动化测试库 | 由 `application-test.properties` 指向，含 `S5814_TEST_` 测试种子，**不得用于演示，也不要手工清理** |

- 测试种子脚本 `src/test/resources/sql/s5814_test_data.sql` 仅供自动化测试使用，**不可作为正式初始化数据导入演示库**。
- 不要从开发库直接整库复制用户、钱包、订单、资金流水、平台余额、结算记录到新环境。
- 本目录脚本**未在独立空库中实际导入验证**（本轮禁止在现有开发库/测试库执行初始化，也未创建临时库）。交付前建议由验收人按上述步骤在空库执行一次并核对第 4 节结果。
