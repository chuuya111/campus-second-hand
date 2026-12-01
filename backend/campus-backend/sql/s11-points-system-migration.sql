-- =============================================================
-- 第十一阶段 11-2 批次1：积分体系数据库迁移草案
--
-- 重要说明：
--   1) 本文件仅为 SQL 草案，尚未执行，必须经项目经理审查批准后再执行。
--   2) 只新增结构、索引与新列回填，不修改任何历史金额、状态、钱包流水、
--      平台流水；不删除任何历史数据。
--   3) 幂等：所有新增表/列/索引均先检查存在性；已存在且结构正确则跳过，
--      同名但结构不符则主动中止，要求人工核验。
--   4) 数据库名称仅允许 campus_second_hand / campus_second_hand_test。
--   5) 执行账号需 CREATE、ALTER、INDEX 权限。
--   6) 对账使用 platform_flow.id 水位线 opening_flow_id，不依赖 datetime 精度；
--      因此要求迁移在同一维护窗口内完成，期间暂停订单/结算/退款等写入，
--      保证基线快照与水位线处于同一静止状态。
--   7) 本脚本不创建任何存储过程/函数/触发器/事件，不在目标库留下持久对象。
--      中止方式：先输出中止原因，再引用 information_schema 中不存在的表，
--      由客户端检测到错误后立即停止。禁止使用 mysql --force / -f 执行。
--   8) MySQL 执行 DDL 会隐式提交，本脚本无法包裹在单一事务中，因此不具备
--      整份脚本的整体回滚保证；中断时已执行的 DDL/DML 可能已经生效。
--      恢复必须按第 8 节流程人工核验，不得假定"重跑即可复原"。
--   9) 首次执行与重复执行必须区分（标志见第 1.1 节 @s11_is_first_run）：
--      - 首次执行（platform_account.opening_at 为空）才写入迁移基线、
--        才把历史已完成明细标记为 LEGACY_EXCLUDED；
--      - 重复执行只做幂等补齐，允许存在合法非零准备金，但要求
--        platform_account.reserved_amount 与 points_subsidy_record 中
--        RESERVED 台账合计严格一致，不一致立即中止且不得自动修改金额。
--      历史明细与"迁移后流水"的边界都沿用迁移时点（opening_at /
--      opening_flow_id），因此第 6 条的停写窗口不可省略。
--
-- 执行方式：
--   需在同一会话内逐条执行（会话变量与 PREPARE 语句仅在当前会话有效）。
--   必须使用遇错即停的客户端（mysql 客户端默认行为），禁止 --force。
--   建议维护窗口执行，执行前完成全量备份并记录 binlog 位点。
--
-- 本脚本覆盖：
--   - 新增 points_account、points_subsidy_record；
--   - 扩展 points_record / orders / merchant_order / order_item /
--     settlement_record / platform_account / platform_flow；
--   - 回填新列（不覆盖任何已有非空值）；
--   - 历史已完成明细标记 LEGACY_EXCLUDED（不补发历史积分）；
--   - 初始化 held_amount、迁移期初基线 opening_* 与流水水位线 opening_flow_id；
--   - 迁移后校验与对账 SQL。
-- =============================================================

-- 会话字符集与排序规则处理（必须先于任何 information_schema 比较执行）：
--
-- (1) MySQL 8.0 的 information_schema 字符串列 collation 不一致：
--     table_schema / table_name / column_name / index_name / constraint_name /
--     referenced_table_name 等为 utf8mb3_tolower_ci；
--     column_type / column_default / delete_rule / update_rule 为 utf8mb3_bin；
--     extra / is_nullable 为 utf8mb3_general_ci。
--     为此在顶部 SET NAMES utf8mb4，统一本会话字面量与结果集编码，
--     使输出/中文说明在任何客户端默认连接下保持一致。
--
-- (2) 仅靠 SET NAMES 不能解决“库名比较”的 ERROR 1267：
--     用户变量 @s11_database 继承 DATABASE() 的 utf8mb3_general_ci，
--     其 coercibility=2（IMPLICIT）；而 information_schema.referential_constraints
--     的 constraint_schema / table_name 为 utf8mb3_tolower_ci，同为 IMPLICIT。
--     两个 IMPLICIT 且 collation 不同的操作数比较，必然触发
--     ERROR 1267 Illegal mix of collations（上一轮正式迁移即在第 369 行中止）。
--     解决方案：本脚本所有“元数据 schema 列 = 库名”的比较统一写为
--     `table_schema=DATABASE()` / `constraint_schema=DATABASE()`。
--     依据 coercibility 规则：DATABASE() 为系统常量（coercibility=3），
--     弱于列（2），因此以列自身 collation 完成比较、函数结果被隐式转换，
--     对 tolower_ci / bin / general_ci 各类列均不会再报 1267，且无需追加 COLLATE。
--     （用户变量仍保留用于白名单判断与输出，但不再参与对元数据列的比较。）
--
-- (3) 不得对字面量机械追加 COLLATE utf8mb3_*：在 utf8mb4 连接下会触发
--     ERROR 1253 (COLLATION ... is not valid for CHARACTER SET 'utf8mb4')。
SET NAMES utf8mb4 COLLATE utf8mb4_0900_ai_ci;

SELECT DATABASE() AS current_database;

-- -------------------------------------------------------------
-- 1. 数据库名称与基础表校验（全部只读；必须先于任何建表/改表操作）
--
-- 误选其他数据库的安全分析：
--   1) 本节只读取 DATABASE() 与 information_schema，不创建、不修改任何对象；
--   2) 库名不在白名单时，先输出中止原因，再执行一条必然失败的 SELECT
--      （引用 information_schema 中不存在的表），客户端遇错立即停止；
--   3) 第 2 节起才出现 CREATE TABLE / ALTER TABLE，因此校验失败时目标库
--      不会新增表、列、索引，也不会回填任何数据；
--   4) 脚本不创建存储过程/函数/触发器/事件，误选库不会留下持久对象；
--   5) 退出时仅可能留下会话级 PREPARE 语句，随会话结束自动释放。
--   6) 前提：客户端必须遇错即停；使用 --force 会忽略错误继续执行，
--      属于禁止操作，不在本脚本的安全保证范围内。
-- -------------------------------------------------------------
SET @s11_database := IFNULL(DATABASE(), '');

SET @s11_db_ok := IF(
    @s11_database IN ('campus_second_hand', 'campus_second_hand_test'),
    1, 0
);

SET @s11_sql := IF(@s11_db_ok = 1,
  'SELECT ''S11 database check passed'' AS result',
  'SELECT ''S11 中止：当前数据库不是 campus_second_hand 或 campus_second_hand_test'' AS abort_reason');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_sql := IF(@s11_db_ok = 1,
  'SELECT 1 AS proceed',
  'SELECT * FROM information_schema.`__s11_abort_invalid_database__`');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_required_tables := (
    SELECT COUNT(*)
    FROM information_schema.tables
    WHERE table_schema = DATABASE()
      AND table_name IN (
          'sys_user', 'merchant', 'orders', 'merchant_order', 'order_item',
          'settlement_record', 'return_request', 'wallet', 'wallet_record',
          'platform_account', 'platform_flow', 'points_record'
      )
);

SET @s11_sql := IF(@s11_required_tables = 12,
  'SELECT ''S11 base table check passed'' AS result',
  'SELECT ''S11 中止：缺少基础业务表，请先确认数据库版本与结构'' AS abort_reason');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_sql := IF(@s11_required_tables = 12,
  'SELECT 1 AS proceed',
  'SELECT * FROM information_schema.`__s11_abort_missing_tables__`');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_platform_account_count := (SELECT COUNT(*) FROM `platform_account`);

SET @s11_sql := IF(@s11_platform_account_count = 1,
  'SELECT ''S11 platform account check passed'' AS result',
  'SELECT ''S11 中止：platform_account 必须且只能有一行，请人工核对'' AS abort_reason');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_sql := IF(@s11_platform_account_count = 1,
  'SELECT 1 AS proceed',
  'SELECT * FROM information_schema.`__s11_abort_platform_account_count__`');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- -------------------------------------------------------------
-- 1.1 迁移基线状态前置检查（只读；必须先于所有 DDL/DML）
--
-- 目的：阻止"尚未写入迁移基线，却已存在积分补贴台账记录"的异常状态进入
-- 后续建表/改表/回填阶段。
-- 本检查只读取 information_schema 与现有数据，不创建、不修改任何对象或数据。
-- opening_at 列可能尚未由第 3 节创建，因此先判断列是否存在；不存在时
-- 视为全部账户均未初始化。
-- 检查项：
--   A. 未初始化基线却已存在 points_subsidy_record 记录；
--   B. 未初始化基线却 reserved_amount 非零（列不存在时跳过该检查）。
-- 两项均只中止，不自动把任何金额改为 0。
-- -------------------------------------------------------------
SET @s11_subsidy_table_exists := (
    SELECT COUNT(*) FROM information_schema.tables
    WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
);

SET @s11_opening_col_exists := (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='platform_account'
      AND column_name='opening_at'
);

SET @s11_sql := IF(@s11_subsidy_table_exists = 0,
  'SELECT 0 INTO @s11_subsidy_count',
  'SELECT COUNT(*) INTO @s11_subsidy_count FROM `points_subsidy_record`');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_sql := IF(@s11_opening_col_exists = 0,
  'SELECT COUNT(*) INTO @s11_uninitialized FROM `platform_account`',
  'SELECT COUNT(*) INTO @s11_uninitialized FROM `platform_account` WHERE `opening_at` IS NULL');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- 首次执行标志（只读，不写入任何数据）：
--   platform_account 只有一行（第 1 节已校验），因此
--   "opening_at 列不存在" 或 "该行 opening_at 为空" 即为首次迁移。
-- 该标志用于区分首次初始化与重复执行，后续只影响：
--   1) 第 6.3 节是否把历史已完成明细标记 LEGACY_EXCLUDED；
--   2) 第 7 节准备金校验中"首次执行不得残留非零准备金"这一项。
SET @s11_is_first_run := IF(@s11_opening_col_exists = 0, 1,
  IF(@s11_uninitialized = 1, 1, 0));

SET @s11_sql := IF(@s11_uninitialized = 0 OR @s11_subsidy_count = 0,
  'SELECT ''S11 platform baseline precheck passed'' AS result',
  'SELECT ''S11 中止：尚未写入迁移基线却已存在补贴记录，请人工核验'' AS abort_reason');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_sql := IF(@s11_uninitialized = 0 OR @s11_subsidy_count = 0,
  'SELECT 1 AS proceed',
  'SELECT * FROM information_schema.`__s11_abort_unexpected_subsidy__`');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- 资金状态检查：未初始化基线却存在非零准备金。
-- reserved_amount 列可能尚未创建，先判断列存在性再决定是否查询；
-- 只中止，不修改任何金额，避免把未知历史资金状态当作 0 处理。
SET @s11_reserved_col_exists := (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema=DATABASE() AND table_name='platform_account'
      AND column_name='reserved_amount'
);

SET @s11_sql := IF(@s11_reserved_col_exists = 0,
  'SELECT 0 INTO @s11_stale_reserved',
  IF(@s11_opening_col_exists = 0,
    'SELECT COUNT(*) INTO @s11_stale_reserved FROM `platform_account` WHERE (`reserved_amount` IS NULL OR `reserved_amount` <> 0)',
    'SELECT COUNT(*) INTO @s11_stale_reserved FROM `platform_account` WHERE `opening_at` IS NULL AND (`reserved_amount` IS NULL OR `reserved_amount` <> 0)'));
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_sql := IF(@s11_stale_reserved = 0,
  'SELECT ''S11 uninitialized reserved check passed'' AS result',
  'SELECT ''S11 中止：platform_account 未初始化迁移基线但 reserved_amount 为空或非零，请人工核验历史资金状态'' AS abort_reason');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_sql := IF(@s11_stale_reserved = 0,
  'SELECT 1 AS proceed',
  'SELECT * FROM information_schema.`__s11_abort_uninitialized_reserved__`');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- -------------------------------------------------------------
-- 2. 新增表
-- -------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `points_account` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '积分账户ID',
  `user_id` bigint NOT NULL COMMENT '用户ID，关联 sys_user.id',
  `balance` int NOT NULL DEFAULT '0' COMMENT '当前积分余额，允许负数',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_points_account_user` (`user_id`),
  CONSTRAINT `fk_points_account_user` FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户积分账户';

CREATE TABLE IF NOT EXISTS `points_subsidy_record` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '补贴记录ID',
  `order_id` bigint NOT NULL COMMENT '主订单ID',
  `merchant_order_id` bigint NOT NULL COMMENT '子订单ID',
  `order_item_id` bigint NOT NULL COMMENT '商品明细ID',
  `settlement_record_id` bigint DEFAULT NULL COMMENT '结算记录ID',
  `merchant_id` bigint NOT NULL COMMENT '商家ID',
  `points_used` int NOT NULL DEFAULT '0' COMMENT '该明细分摊积分',
  `subsidy_amount` decimal(10,2) NOT NULL DEFAULT '0.00' COMMENT '平台承担补贴金额',
  `status` varchar(20) NOT NULL DEFAULT 'ACCRUED' COMMENT 'ACCRUED/SETTLED/REVERSED',
  `reserve_amount` decimal(10,2) NOT NULL DEFAULT '0.00' COMMENT '准备金预留金额',
  `reserve_status` varchar(20) NOT NULL DEFAULT 'RESERVED' COMMENT 'RESERVED/RELEASED',
  `reserved_at` datetime DEFAULT NULL COMMENT '预留时间',
  `released_at` datetime DEFAULT NULL COMMENT '释放时间',
  `release_settlement_id` bigint DEFAULT NULL COMMENT '释放对应结算记录',
  `settled_at` datetime DEFAULT NULL COMMENT '结算确认时间',
  `reversed_at` datetime DEFAULT NULL COMMENT '退款冲销时间',
  `return_request_id` bigint DEFAULT NULL COMMENT '冲销关联退款单',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_subsidy_order_item` (`order_item_id`),
  UNIQUE KEY `uk_subsidy_release_settlement` (`release_settlement_id`),
  KEY `idx_subsidy_order` (`order_id`),
  KEY `idx_subsidy_merchant_status` (`merchant_id`,`status`),
  KEY `idx_subsidy_settlement` (`settlement_record_id`),
  KEY `idx_subsidy_reserve_status` (`reserve_status`,`reserved_at`),
  -- return_request_id 必须显式建索引：
  --   否则 InnoDB 会为外键 fk_subsidy_return 自动生成一个索引，
  --   使“禁止非预期额外索引”的严格校验无法稳定判定（自动索引命名随版本变化）。
  KEY `idx_subsidy_return` (`return_request_id`),
  CONSTRAINT `fk_subsidy_order` FOREIGN KEY (`order_id`) REFERENCES `orders` (`id`),
  CONSTRAINT `fk_subsidy_order_item` FOREIGN KEY (`order_item_id`) REFERENCES `order_item` (`id`),
  CONSTRAINT `fk_subsidy_merchant` FOREIGN KEY (`merchant_id`) REFERENCES `merchant` (`id`),
  CONSTRAINT `fk_subsidy_settlement` FOREIGN KEY (`settlement_record_id`) REFERENCES `settlement_record` (`id`),
  CONSTRAINT `fk_subsidy_release_settlement` FOREIGN KEY (`release_settlement_id`) REFERENCES `settlement_record` (`id`),
  CONSTRAINT `fk_subsidy_return` FOREIGN KEY (`return_request_id`) REFERENCES `return_request` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='平台积分补贴与准备金台账';

-- -------------------------------------------------------------
-- 2.1 新建表结构完整性校验（只读；CREATE TABLE IF NOT EXISTS 不会修复已有同名表）
--
-- 规则：
--   1) 表不存在：已由本节 CREATE TABLE IF NOT EXISTS 按设计创建；
--   2) 表已存在且字段/类型/NULL/默认值/自增/主键/索引/外键全部一致：继续；
--   3) 任一不一致：先输出实际与期望签名，再主动中止。
--      不删除、不重建、不覆盖已有表，不修改任何业务数据；
--      不得把失败降级为警告后继续执行。
--   4) 索引为"闭集"校验：除预期索引外不得存在任何额外索引；
--      出现额外索引同样输出差异（actual_extra_indexes）并中止。
--      points_subsidy_record 显式建立 idx_subsidy_return，避免 InnoDB 为
--      外键 fk_subsidy_return 自动生成命名不稳定的索引。
-- 实现方式：把 information_schema 中的实际结构拼成签名串，与期望签名串
-- 逐字符比较；不使用任何存储过程/函数/触发器。
-- -------------------------------------------------------------

-- 2.1.1 points_account 字段结构
-- 签名口径：column_name:column_type:is_nullable:默认值（NULL 记为 ~，统一大写；
-- CURRENT_TIMESTAMP() 归一为 CURRENT_TIMESTAMP），按 ordinal_position 排序。
SET @s11_pa_cols_expected := 'id:bigint:NO:~,user_id:bigint:NO:~,balance:int:NO:0,created_at:datetime:NO:CURRENT_TIMESTAMP,updated_at:datetime:NO:CURRENT_TIMESTAMP';

SET @s11_pa_cols := (
  SELECT GROUP_CONCAT(
      CONCAT(column_name, ':', column_type, ':', is_nullable, ':',
             REPLACE(UPPER(IFNULL(column_default, '~')),
                     'CURRENT_TIMESTAMP()', 'CURRENT_TIMESTAMP'))
      ORDER BY ordinal_position SEPARATOR ',')
  FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='points_account'
);

-- 自增属性：只允许 id 为 auto_increment
SET @s11_pa_autoinc := (
  SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='points_account'
    AND column_name='id' AND LOWER(extra) LIKE '%auto_increment%'
);

-- updated_at 必须具备 ON UPDATE CURRENT_TIMESTAMP
SET @s11_pa_onupdate := (
  SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='points_account'
    AND column_name='updated_at' AND LOWER(extra) LIKE '%on update%'
);

-- 主键结构：PRIMARY(id)
SET @s11_pa_pk := (
  SELECT GROUP_CONCAT(CONCAT(column_name, ':', seq_in_index) ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_account' AND index_name='PRIMARY'
);

-- user_id 唯一索引
SET @s11_pa_idx := (
  SELECT GROUP_CONCAT(
      CONCAT(column_name, ':', seq_in_index, ':', non_unique, ':', IFNULL(sub_part, ''))
      ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_account'
    AND index_name='uk_points_account_user'
);

-- 全部索引清单与非预期额外索引（用于严格禁止额外索引）
SET @s11_pa_idx_expected := 'PRIMARY,uk_points_account_user';

SET @s11_pa_idx_all := (
  SELECT GROUP_CONCAT(index_name ORDER BY index_name SEPARATOR ',') FROM (
    SELECT DISTINCT index_name FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='points_account'
  ) t
);

SET @s11_pa_idx_extra := (
  SELECT GROUP_CONCAT(index_name ORDER BY index_name SEPARATOR ',') FROM (
    SELECT DISTINCT index_name FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='points_account'
      AND index_name NOT IN ('PRIMARY', 'uk_points_account_user')
  ) t
);

-- 缺失的预期索引（仅用于输出差异；缺失时同样会被下面的守卫判为 0 而中止）
SET @s11_pa_idx_missing := (
  SELECT GROUP_CONCAT(e.name ORDER BY e.name SEPARATOR ',')
  FROM (
    SELECT 'PRIMARY' AS name UNION ALL
    SELECT 'uk_points_account_user'
  ) e
  LEFT JOIN (
    SELECT DISTINCT index_name FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='points_account'
  ) a ON a.index_name = e.name
  WHERE a.index_name IS NULL
);

-- 用户外键及其引用关系
SET @s11_pa_fk_total := (
  SELECT COUNT(*) FROM information_schema.key_column_usage
  WHERE table_schema=DATABASE() AND table_name='points_account'
    AND referenced_table_name IS NOT NULL
);

SET @s11_pa_fk_match := (
  SELECT COUNT(*) FROM information_schema.key_column_usage
  WHERE table_schema=DATABASE() AND table_name='points_account'
    AND CONCAT(constraint_name, ':', column_name, ':', referenced_table_name, ':', referenced_column_name)
        = 'fk_points_account_user:user_id:sys_user:id'
);

-- 引用规则不得为 CASCADE / SET NULL（MySQL 对默认规则可能报 RESTRICT 或 NO ACTION）
SET @s11_pa_fk_rule_bad := (
  SELECT COUNT(*) FROM information_schema.referential_constraints
  WHERE constraint_schema=DATABASE() AND table_name='points_account'
    AND (delete_rule NOT IN ('RESTRICT', 'NO ACTION')
      OR update_rule NOT IN ('RESTRICT', 'NO ACTION'))
);

SET @s11_pa_ok := IF(
    @s11_pa_cols = @s11_pa_cols_expected
    AND @s11_pa_autoinc = 1
    AND @s11_pa_onupdate = 1
    AND @s11_pa_pk = 'id:1'
    AND @s11_pa_idx = 'user_id:1:0:'
    AND @s11_pa_idx_extra IS NULL
    AND @s11_pa_fk_total = 1
    AND @s11_pa_fk_match = 1
    AND @s11_pa_fk_rule_bad = 0,
    1, 0);

SELECT @s11_pa_cols AS actual_columns,
       @s11_pa_cols_expected AS expected_columns,
       @s11_pa_autoinc AS actual_autoinc,
       @s11_pa_onupdate AS actual_onupdate,
       @s11_pa_pk AS actual_pk,
       @s11_pa_idx AS actual_user_index,
       @s11_pa_idx_all AS actual_all_indexes,
       @s11_pa_idx_expected AS expected_all_indexes,
       @s11_pa_idx_extra AS actual_extra_indexes,
       @s11_pa_idx_missing AS actual_missing_indexes,
       @s11_pa_fk_total AS actual_fk_total,
       @s11_pa_fk_match AS actual_fk_match,
       @s11_pa_fk_rule_bad AS actual_fk_rule_bad;

SET @s11_sql := IF(@s11_pa_ok = 1,
  'SELECT ''S11 points_account structure check passed'' AS result',
  'SELECT ''S11 中止：points_account 结构不完整或与设计不一致（见上方 actual_/expected_ 签名），请人工核验'' AS abort_reason');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_sql := IF(@s11_pa_ok = 1,
  'SELECT 1 AS proceed',
  'SELECT * FROM information_schema.`__s11_abort_points_account_structure__`');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- 2.1.2 points_subsidy_record 字段结构（18 个字段全量校验）
SET @s11_ss_cols_expected := 'id:bigint:NO:~,order_id:bigint:NO:~,merchant_order_id:bigint:NO:~,order_item_id:bigint:NO:~,settlement_record_id:bigint:YES:~,merchant_id:bigint:NO:~,points_used:int:NO:0,subsidy_amount:decimal(10,2):NO:0.00,status:varchar(20):NO:ACCRUED,reserve_amount:decimal(10,2):NO:0.00,reserve_status:varchar(20):NO:RESERVED,reserved_at:datetime:YES:~,released_at:datetime:YES:~,release_settlement_id:bigint:YES:~,settled_at:datetime:YES:~,reversed_at:datetime:YES:~,return_request_id:bigint:YES:~,created_at:datetime:NO:CURRENT_TIMESTAMP';

SET @s11_ss_cols := (
  SELECT GROUP_CONCAT(
      CONCAT(column_name, ':', column_type, ':', is_nullable, ':',
             REPLACE(UPPER(IFNULL(column_default, '~')),
                     'CURRENT_TIMESTAMP()', 'CURRENT_TIMESTAMP'))
      ORDER BY ordinal_position SEPARATOR ',')
  FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
);

-- 自增属性：只允许 id 为 auto_increment
SET @s11_ss_autoinc := (
  SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
    AND column_name='id' AND LOWER(extra) LIKE '%auto_increment%'
);

-- 主键结构：PRIMARY(id)
SET @s11_ss_pk := (
  SELECT GROUP_CONCAT(CONCAT(column_name, ':', seq_in_index) ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record' AND index_name='PRIMARY'
);

-- 全部预期的唯一索引与普通索引（逐个“索引名=签名”比对）
SET @s11_ss_idx_expected := 'PRIMARY,idx_subsidy_merchant_status,idx_subsidy_order,idx_subsidy_reserve_status,idx_subsidy_return,idx_subsidy_settlement,uk_subsidy_order_item,uk_subsidy_release_settlement';

SET @s11_ss_idx_count := (
  SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
    AND index_name IN ('uk_subsidy_order_item', 'uk_subsidy_release_settlement',
                       'idx_subsidy_order', 'idx_subsidy_merchant_status',
                       'idx_subsidy_settlement', 'idx_subsidy_reserve_status',
                       'idx_subsidy_return')
);

SET @s11_ss_idx_bad := (
  SELECT COUNT(*) FROM (
    SELECT CONCAT(index_name, '=',
                  GROUP_CONCAT(CONCAT(column_name, ':', seq_in_index, ':', non_unique, ':', IFNULL(sub_part, ''))
                               ORDER BY seq_in_index SEPARATOR ',')) AS sig
    FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
      AND index_name IN ('uk_subsidy_order_item', 'uk_subsidy_release_settlement',
                         'idx_subsidy_order', 'idx_subsidy_merchant_status',
                         'idx_subsidy_settlement', 'idx_subsidy_reserve_status',
                         'idx_subsidy_return')
    GROUP BY index_name
  ) t
  WHERE t.sig NOT IN (
    'uk_subsidy_order_item=order_item_id:1:0:',
    'uk_subsidy_release_settlement=release_settlement_id:1:0:',
    'idx_subsidy_order=order_id:1:1:',
    'idx_subsidy_merchant_status=merchant_id:1:1:,status:2:1:',
    'idx_subsidy_settlement=settlement_record_id:1:1:',
    'idx_subsidy_reserve_status=reserve_status:1:1:,reserved_at:2:1:',
    'idx_subsidy_return=return_request_id:1:1:'
  )
);

-- 全部索引清单与非预期额外索引（严格禁止额外索引）
SET @s11_ss_idx_all := (
  SELECT GROUP_CONCAT(index_name ORDER BY index_name SEPARATOR ',') FROM (
    SELECT DISTINCT index_name FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
  ) t
);

SET @s11_ss_idx_extra := (
  SELECT GROUP_CONCAT(index_name ORDER BY index_name SEPARATOR ',') FROM (
    SELECT DISTINCT index_name FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
      AND index_name NOT IN (
        'PRIMARY', 'uk_subsidy_order_item', 'uk_subsidy_release_settlement',
        'idx_subsidy_order', 'idx_subsidy_merchant_status',
        'idx_subsidy_settlement', 'idx_subsidy_reserve_status',
        'idx_subsidy_return'
      )
  ) t
);

-- 缺失的预期索引（仅用于输出差异；缺失时同样会被守卫中的数量/签名判定中止）
SET @s11_ss_idx_missing := (
  SELECT GROUP_CONCAT(e.name ORDER BY e.name SEPARATOR ',')
  FROM (
    SELECT 'PRIMARY' AS name UNION ALL
    SELECT 'uk_subsidy_order_item' UNION ALL
    SELECT 'uk_subsidy_release_settlement' UNION ALL
    SELECT 'idx_subsidy_order' UNION ALL
    SELECT 'idx_subsidy_merchant_status' UNION ALL
    SELECT 'idx_subsidy_settlement' UNION ALL
    SELECT 'idx_subsidy_reserve_status' UNION ALL
    SELECT 'idx_subsidy_return'
  ) e
  LEFT JOIN (
    SELECT DISTINCT index_name FROM information_schema.statistics
    WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
  ) a ON a.index_name = e.name
  WHERE a.index_name IS NULL
);

-- 全部预期外键及其引用关系（6 条）
SET @s11_ss_fk_total := (
  SELECT COUNT(*) FROM information_schema.key_column_usage
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
    AND referenced_table_name IS NOT NULL
);

SET @s11_ss_fk_match := (
  SELECT COUNT(*) FROM information_schema.key_column_usage
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
    AND CONCAT(constraint_name, ':', column_name, ':', referenced_table_name, ':', referenced_column_name) IN (
      'fk_subsidy_order:order_id:orders:id',
      'fk_subsidy_order_item:order_item_id:order_item:id',
      'fk_subsidy_merchant:merchant_id:merchant:id',
      'fk_subsidy_settlement:settlement_record_id:settlement_record:id',
      'fk_subsidy_release_settlement:release_settlement_id:settlement_record:id',
      'fk_subsidy_return:return_request_id:return_request:id'
    )
);

-- 引用规则不得为 CASCADE / SET NULL
SET @s11_ss_fk_rule_bad := (
  SELECT COUNT(*) FROM information_schema.referential_constraints
  WHERE constraint_schema=DATABASE() AND table_name='points_subsidy_record'
    AND (delete_rule NOT IN ('RESTRICT', 'NO ACTION')
      OR update_rule NOT IN ('RESTRICT', 'NO ACTION'))
);

SET @s11_ss_ok := IF(
    @s11_ss_cols = @s11_ss_cols_expected
    AND @s11_ss_autoinc = 1
    AND @s11_ss_pk = 'id:1'
    AND @s11_ss_idx_count = 7
    AND @s11_ss_idx_bad = 0
    AND @s11_ss_idx_extra IS NULL
    AND @s11_ss_fk_total = 6
    AND @s11_ss_fk_match = 6
    AND @s11_ss_fk_rule_bad = 0,
    1, 0);

SELECT @s11_ss_cols AS actual_columns,
       @s11_ss_cols_expected AS expected_columns,
       @s11_ss_autoinc AS actual_autoinc,
       @s11_ss_pk AS actual_pk,
       @s11_ss_idx_count AS actual_index_count,
       @s11_ss_idx_bad AS actual_bad_index_count,
       @s11_ss_idx_all AS actual_all_indexes,
       @s11_ss_idx_expected AS expected_all_indexes,
       @s11_ss_idx_extra AS actual_extra_indexes,
       @s11_ss_idx_missing AS actual_missing_indexes,
       @s11_ss_fk_total AS actual_fk_total,
       @s11_ss_fk_match AS actual_fk_match,
       @s11_ss_fk_rule_bad AS actual_fk_rule_bad;

SET @s11_sql := IF(@s11_ss_ok = 1,
  'SELECT ''S11 points_subsidy_record structure check passed'' AS result',
  'SELECT ''S11 中止：points_subsidy_record 结构不完整或与设计不一致（见上方 actual_/expected_ 签名），请人工核验'' AS abort_reason');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_sql := IF(@s11_ss_ok = 1,
  'SELECT 1 AS proceed',
  'SELECT * FROM information_schema.`__s11_abort_subsidy_structure__`');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- -------------------------------------------------------------
-- 3. 幂等新增列（存在且类型正确则跳过，类型不符则中止）
-- -------------------------------------------------------------
-- 3.1 points_record
SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='points_record' AND column_name='business_no');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='varchar(64)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='points_record' AND column_name='business_no');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `points_record` ADD COLUMN `business_no` varchar(64) DEFAULT NULL COMMENT ''业务唯一号，历史记录为空''',
  IF(@s11_ok=1,'SELECT ''points_record.business_no 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='points_record' AND column_name='order_id');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='bigint')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='points_record' AND column_name='order_id');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `points_record` ADD COLUMN `order_id` bigint DEFAULT NULL COMMENT ''关联主订单ID''',
  IF(@s11_ok=1,'SELECT ''points_record.order_id 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='points_record' AND column_name='order_item_id');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='bigint')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='points_record' AND column_name='order_item_id');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `points_record` ADD COLUMN `order_item_id` bigint DEFAULT NULL COMMENT ''关联商品明细ID''',
  IF(@s11_ok=1,'SELECT ''points_record.order_item_id 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='points_record' AND column_name='balance_before');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='int')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='points_record' AND column_name='balance_before');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `points_record` ADD COLUMN `balance_before` int DEFAULT NULL COMMENT ''变动前积分余额''',
  IF(@s11_ok=1,'SELECT ''points_record.balance_before 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='points_record' AND column_name='balance_after');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='int')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='points_record' AND column_name='balance_after');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `points_record` ADD COLUMN `balance_after` int DEFAULT NULL COMMENT ''变动后积分余额''',
  IF(@s11_ok=1,'SELECT ''points_record.balance_after 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='points_record' AND column_name='grant_source');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='varchar(20)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='points_record' AND column_name='grant_source');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `points_record` ADD COLUMN `grant_source` varchar(20) DEFAULT NULL COMMENT ''来源：AUTO/SYSTEM/LEGACY''',
  IF(@s11_ok=1,'SELECT ''points_record.grant_source 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- 3.2 orders
SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='orders' AND column_name='points_used');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='int')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='orders' AND column_name='points_used');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `orders` ADD COLUMN `points_used` int NOT NULL DEFAULT ''0'' COMMENT ''本单使用积分数量''',
  IF(@s11_ok=1,'SELECT ''orders.points_used 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='orders' AND column_name='points_discount_amount');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='decimal(10,2)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='orders' AND column_name='points_discount_amount');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `orders` ADD COLUMN `points_discount_amount` decimal(10,2) NOT NULL DEFAULT ''0.00'' COMMENT ''积分抵扣金额''',
  IF(@s11_ok=1,'SELECT ''orders.points_discount_amount 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='orders' AND column_name='cash_pay_amount');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='decimal(10,2)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='orders' AND column_name='cash_pay_amount');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `orders` ADD COLUMN `cash_pay_amount` decimal(10,2) DEFAULT NULL COMMENT ''实际现金支付金额''',
  IF(@s11_ok=1,'SELECT ''orders.cash_pay_amount 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- 3.3 merchant_order
SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='merchant_order' AND column_name='points_discount_amount');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='decimal(10,2)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='merchant_order' AND column_name='points_discount_amount');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `merchant_order` ADD COLUMN `points_discount_amount` decimal(10,2) NOT NULL DEFAULT ''0.00'' COMMENT ''子订单积分抵扣合计''',
  IF(@s11_ok=1,'SELECT ''merchant_order.points_discount_amount 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='merchant_order' AND column_name='cash_pay_amount');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='decimal(10,2)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='merchant_order' AND column_name='cash_pay_amount');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `merchant_order` ADD COLUMN `cash_pay_amount` decimal(10,2) DEFAULT NULL COMMENT ''子订单实付现金合计''',
  IF(@s11_ok=1,'SELECT ''merchant_order.cash_pay_amount 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='merchant_order' AND column_name='points_eligible_at');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='datetime')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='merchant_order' AND column_name='points_eligible_at');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `merchant_order` ADD COLUMN `points_eligible_at` datetime DEFAULT NULL COMMENT ''积分可发放时间''',
  IF(@s11_ok=1,'SELECT ''merchant_order.points_eligible_at 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- 3.4 order_item
SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='order_item' AND column_name='points_discount_amount');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='decimal(10,2)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='order_item' AND column_name='points_discount_amount');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `order_item` ADD COLUMN `points_discount_amount` decimal(10,2) NOT NULL DEFAULT ''0.00'' COMMENT ''明细积分抵扣金额''',
  IF(@s11_ok=1,'SELECT ''order_item.points_discount_amount 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='order_item' AND column_name='cash_pay_amount');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='decimal(10,2)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='order_item' AND column_name='cash_pay_amount');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `order_item` ADD COLUMN `cash_pay_amount` decimal(10,2) DEFAULT NULL COMMENT ''明细实付现金''',
  IF(@s11_ok=1,'SELECT ''order_item.cash_pay_amount 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='order_item' AND column_name='points_used');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='int')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='order_item' AND column_name='points_used');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `order_item` ADD COLUMN `points_used` int NOT NULL DEFAULT ''0'' COMMENT ''明细分摊使用积分''',
  IF(@s11_ok=1,'SELECT ''order_item.points_used 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='order_item' AND column_name='points_grant_status');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='varchar(20)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='order_item' AND column_name='points_grant_status');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `order_item` ADD COLUMN `points_grant_status` varchar(20) NOT NULL DEFAULT ''NONE'' COMMENT ''NONE/PENDING/GRANTED/SKIPPED/CLAWED_BACK/LEGACY_EXCLUDED''',
  IF(@s11_ok=1,'SELECT ''order_item.points_grant_status 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='order_item' AND column_name='points_granted');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='int')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='order_item' AND column_name='points_granted');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `order_item` ADD COLUMN `points_granted` int NOT NULL DEFAULT ''0'' COMMENT ''已发放积分''',
  IF(@s11_ok=1,'SELECT ''order_item.points_granted 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='order_item' AND column_name='points_clawed_back');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='int')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='order_item' AND column_name='points_clawed_back');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `order_item` ADD COLUMN `points_clawed_back` int NOT NULL DEFAULT ''0'' COMMENT ''已扣回积分''',
  IF(@s11_ok=1,'SELECT ''order_item.points_clawed_back 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='order_item' AND column_name='points_granted_at');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='datetime')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='order_item' AND column_name='points_granted_at');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `order_item` ADD COLUMN `points_granted_at` datetime DEFAULT NULL COMMENT ''发放时间''',
  IF(@s11_ok=1,'SELECT ''order_item.points_granted_at 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='order_item' AND column_name='points_clawed_back_at');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='datetime')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='order_item' AND column_name='points_clawed_back_at');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `order_item` ADD COLUMN `points_clawed_back_at` datetime DEFAULT NULL COMMENT ''扣回时间''',
  IF(@s11_ok=1,'SELECT ''order_item.points_clawed_back_at 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- 3.5 settlement_record
SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='settlement_record' AND column_name='points_discount_amount');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='decimal(10,2)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='settlement_record' AND column_name='points_discount_amount');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `settlement_record` ADD COLUMN `points_discount_amount` decimal(10,2) NOT NULL DEFAULT ''0.00'' COMMENT ''结算时明细抵扣快照''',
  IF(@s11_ok=1,'SELECT ''settlement_record.points_discount_amount 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='settlement_record' AND column_name='cash_pay_amount');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='decimal(10,2)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='settlement_record' AND column_name='cash_pay_amount');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `settlement_record` ADD COLUMN `cash_pay_amount` decimal(10,2) DEFAULT NULL COMMENT ''结算时明细实付现金快照''',
  IF(@s11_ok=1,'SELECT ''settlement_record.cash_pay_amount 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- 3.6 platform_account
SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='platform_account' AND column_name='held_amount');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='decimal(12,2)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='platform_account' AND column_name='held_amount');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `platform_account` ADD COLUMN `held_amount` decimal(12,2) NOT NULL DEFAULT ''0.00'' COMMENT ''已收款未结算给商家的买家现金（托管负债）''',
  IF(@s11_ok=1,'SELECT ''platform_account.held_amount 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='platform_account' AND column_name='reserved_amount');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='decimal(12,2)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='platform_account' AND column_name='reserved_amount');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `platform_account` ADD COLUMN `reserved_amount` decimal(12,2) NOT NULL DEFAULT ''0.00'' COMMENT ''已预留未释放的积分补贴准备金''',
  IF(@s11_ok=1,'SELECT ''platform_account.reserved_amount 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='platform_account' AND column_name='opening_balance');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='decimal(12,2)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='platform_account' AND column_name='opening_balance');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `platform_account` ADD COLUMN `opening_balance` decimal(12,2) NOT NULL DEFAULT ''0.00'' COMMENT ''迁移时点平台现金余额基线''',
  IF(@s11_ok=1,'SELECT ''platform_account.opening_balance 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='platform_account' AND column_name='opening_held_amount');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='decimal(12,2)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='platform_account' AND column_name='opening_held_amount');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `platform_account` ADD COLUMN `opening_held_amount` decimal(12,2) NOT NULL DEFAULT ''0.00'' COMMENT ''迁移时点托管现金基线''',
  IF(@s11_ok=1,'SELECT ''platform_account.opening_held_amount 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='platform_account' AND column_name='opening_reserved_amount');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='decimal(12,2)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='platform_account' AND column_name='opening_reserved_amount');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `platform_account` ADD COLUMN `opening_reserved_amount` decimal(12,2) NOT NULL DEFAULT ''0.00'' COMMENT ''迁移时点准备金基线''',
  IF(@s11_ok=1,'SELECT ''platform_account.opening_reserved_amount 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='platform_account' AND column_name='opening_at');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='datetime')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='platform_account' AND column_name='opening_at');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `platform_account` ADD COLUMN `opening_at` datetime DEFAULT NULL COMMENT ''迁移时间点，仅作记录；资金对账以 opening_flow_id 为准''',
  IF(@s11_ok=1,'SELECT ''platform_account.opening_at 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='platform_account' AND column_name='opening_flow_id');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='bigint')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='platform_account' AND column_name='opening_flow_id');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `platform_account` ADD COLUMN `opening_flow_id` bigint NOT NULL DEFAULT ''0'' COMMENT ''迁移时点平台流水ID水位线，对账只统计ID大于该值的流水''',
  IF(@s11_ok=1,'SELECT ''platform_account.opening_flow_id 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- 3.7 platform_flow
SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='platform_flow' AND column_name='held_amount_after');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='decimal(12,2)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='platform_flow' AND column_name='held_amount_after');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `platform_flow` ADD COLUMN `held_amount_after` decimal(12,2) DEFAULT NULL COMMENT ''本笔流水后的托管现金''',
  IF(@s11_ok=1,'SELECT ''platform_flow.held_amount_after 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_exists := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema=DATABASE() AND table_name='platform_flow' AND column_name='reserved_amount_after');
SET @s11_ok := (SELECT IF(COUNT(*)=1 AND SUM(column_type='decimal(12,2)')=1,1,0)
  FROM information_schema.columns WHERE table_schema=DATABASE()
  AND table_name='platform_flow' AND column_name='reserved_amount_after');
SET @s11_ddl := IF(@s11_exists=0,
  'ALTER TABLE `platform_flow` ADD COLUMN `reserved_amount_after` decimal(12,2) DEFAULT NULL COMMENT ''本笔流水后的准备金''',
  IF(@s11_ok=1,'SELECT ''platform_flow.reserved_amount_after 已存在，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_column_type__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- -------------------------------------------------------------
-- 3.8 新增列结构完整性校验（31 列，含类型/NULL/默认值/EXTRA）
--
-- 第 3.1–3.7 节的逐列检查只用于快速判断“列是否存在且类型正确”；
-- 本节为权威校验：逐列核对 column_type、is_nullable、column_default、extra。
-- 任一同名列定义不符（包括列缺失）都会中止，不会静默跳过。
-- 只读 information_schema，不修改任何数据。
-- -------------------------------------------------------------
SET @s11_added_cols_bad := (
  SELECT COUNT(*)
  FROM (
    SELECT 'points_record' AS tbl, 'business_no' AS col, 'varchar(64)' AS typ, 'YES' AS nullable, '~' AS dflt, '~' AS extra
    UNION ALL SELECT 'points_record','order_id','bigint','YES','~','~'
    UNION ALL SELECT 'points_record','order_item_id','bigint','YES','~','~'
    UNION ALL SELECT 'points_record','balance_before','int','YES','~','~'
    UNION ALL SELECT 'points_record','balance_after','int','YES','~','~'
    UNION ALL SELECT 'points_record','grant_source','varchar(20)','YES','~','~'
    UNION ALL SELECT 'orders','points_used','int','NO','0','~'
    UNION ALL SELECT 'orders','points_discount_amount','decimal(10,2)','NO','0.00','~'
    UNION ALL SELECT 'orders','cash_pay_amount','decimal(10,2)','YES','~','~'
    UNION ALL SELECT 'merchant_order','points_discount_amount','decimal(10,2)','NO','0.00','~'
    UNION ALL SELECT 'merchant_order','cash_pay_amount','decimal(10,2)','YES','~','~'
    UNION ALL SELECT 'merchant_order','points_eligible_at','datetime','YES','~','~'
    UNION ALL SELECT 'order_item','points_discount_amount','decimal(10,2)','NO','0.00','~'
    UNION ALL SELECT 'order_item','cash_pay_amount','decimal(10,2)','YES','~','~'
    UNION ALL SELECT 'order_item','points_used','int','NO','0','~'
    UNION ALL SELECT 'order_item','points_grant_status','varchar(20)','NO','NONE','~'
    UNION ALL SELECT 'order_item','points_granted','int','NO','0','~'
    UNION ALL SELECT 'order_item','points_clawed_back','int','NO','0','~'
    UNION ALL SELECT 'order_item','points_granted_at','datetime','YES','~','~'
    UNION ALL SELECT 'order_item','points_clawed_back_at','datetime','YES','~','~'
    UNION ALL SELECT 'settlement_record','points_discount_amount','decimal(10,2)','NO','0.00','~'
    UNION ALL SELECT 'settlement_record','cash_pay_amount','decimal(10,2)','YES','~','~'
    UNION ALL SELECT 'platform_account','held_amount','decimal(12,2)','NO','0.00','~'
    UNION ALL SELECT 'platform_account','reserved_amount','decimal(12,2)','NO','0.00','~'
    UNION ALL SELECT 'platform_account','opening_balance','decimal(12,2)','NO','0.00','~'
    UNION ALL SELECT 'platform_account','opening_held_amount','decimal(12,2)','NO','0.00','~'
    UNION ALL SELECT 'platform_account','opening_reserved_amount','decimal(12,2)','NO','0.00','~'
    UNION ALL SELECT 'platform_account','opening_at','datetime','YES','~','~'
    UNION ALL SELECT 'platform_account','opening_flow_id','bigint','NO','0','~'
    UNION ALL SELECT 'platform_flow','held_amount_after','decimal(12,2)','YES','~','~'
    UNION ALL SELECT 'platform_flow','reserved_amount_after','decimal(12,2)','YES','~','~'
  ) e
  LEFT JOIN information_schema.columns a
    ON a.table_schema = DATABASE()
   AND a.table_name = e.tbl
   AND a.column_name = e.col
  WHERE a.column_name IS NULL
     OR a.column_type <> e.typ
     OR a.is_nullable <> e.nullable
     OR IFNULL(a.column_default, '~') <> e.dflt
     OR IFNULL(NULLIF(a.extra, ''), '~') <> e.extra
);

SELECT e.tbl AS table_name,
       e.col AS column_name,
       e.typ AS expected_type,
       a.column_type AS actual_type,
       e.nullable AS expected_nullable,
       a.is_nullable AS actual_nullable,
       e.dflt AS expected_default,
       IFNULL(a.column_default, '~') AS actual_default,
       e.extra AS expected_extra,
       IFNULL(NULLIF(a.extra, ''), '~') AS actual_extra
FROM (
    SELECT 'points_record' AS tbl, 'business_no' AS col, 'varchar(64)' AS typ, 'YES' AS nullable, '~' AS dflt, '~' AS extra
    UNION ALL SELECT 'points_record','order_id','bigint','YES','~','~'
    UNION ALL SELECT 'points_record','order_item_id','bigint','YES','~','~'
    UNION ALL SELECT 'points_record','balance_before','int','YES','~','~'
    UNION ALL SELECT 'points_record','balance_after','int','YES','~','~'
    UNION ALL SELECT 'points_record','grant_source','varchar(20)','YES','~','~'
    UNION ALL SELECT 'orders','points_used','int','NO','0','~'
    UNION ALL SELECT 'orders','points_discount_amount','decimal(10,2)','NO','0.00','~'
    UNION ALL SELECT 'orders','cash_pay_amount','decimal(10,2)','YES','~','~'
    UNION ALL SELECT 'merchant_order','points_discount_amount','decimal(10,2)','NO','0.00','~'
    UNION ALL SELECT 'merchant_order','cash_pay_amount','decimal(10,2)','YES','~','~'
    UNION ALL SELECT 'merchant_order','points_eligible_at','datetime','YES','~','~'
    UNION ALL SELECT 'order_item','points_discount_amount','decimal(10,2)','NO','0.00','~'
    UNION ALL SELECT 'order_item','cash_pay_amount','decimal(10,2)','YES','~','~'
    UNION ALL SELECT 'order_item','points_used','int','NO','0','~'
    UNION ALL SELECT 'order_item','points_grant_status','varchar(20)','NO','NONE','~'
    UNION ALL SELECT 'order_item','points_granted','int','NO','0','~'
    UNION ALL SELECT 'order_item','points_clawed_back','int','NO','0','~'
    UNION ALL SELECT 'order_item','points_granted_at','datetime','YES','~','~'
    UNION ALL SELECT 'order_item','points_clawed_back_at','datetime','YES','~','~'
    UNION ALL SELECT 'settlement_record','points_discount_amount','decimal(10,2)','NO','0.00','~'
    UNION ALL SELECT 'settlement_record','cash_pay_amount','decimal(10,2)','YES','~','~'
    UNION ALL SELECT 'platform_account','held_amount','decimal(12,2)','NO','0.00','~'
    UNION ALL SELECT 'platform_account','reserved_amount','decimal(12,2)','NO','0.00','~'
    UNION ALL SELECT 'platform_account','opening_balance','decimal(12,2)','NO','0.00','~'
    UNION ALL SELECT 'platform_account','opening_held_amount','decimal(12,2)','NO','0.00','~'
    UNION ALL SELECT 'platform_account','opening_reserved_amount','decimal(12,2)','NO','0.00','~'
    UNION ALL SELECT 'platform_account','opening_at','datetime','YES','~','~'
    UNION ALL SELECT 'platform_account','opening_flow_id','bigint','NO','0','~'
    UNION ALL SELECT 'platform_flow','held_amount_after','decimal(12,2)','YES','~','~'
    UNION ALL SELECT 'platform_flow','reserved_amount_after','decimal(12,2)','YES','~','~'
) e
LEFT JOIN information_schema.columns a
  ON a.table_schema = DATABASE()
 AND a.table_name = e.tbl
 AND a.column_name = e.col
WHERE a.column_name IS NULL
   OR a.column_type <> e.typ
   OR a.is_nullable <> e.nullable
   OR IFNULL(a.column_default, '~') <> e.dflt
   OR IFNULL(NULLIF(a.extra, ''), '~') <> e.extra
ORDER BY e.tbl, e.col;

SET @s11_sql := IF(@s11_added_cols_bad = 0,
  'SELECT ''S11 added column structure check passed'' AS result',
  'SELECT ''S11 中止：新增列结构不完整或与设计不一致（见上方 expected/actual 差异），请人工核验'' AS abort_reason');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_sql := IF(@s11_added_cols_bad = 0,
  'SELECT 1 AS proceed',
  'SELECT * FROM information_schema.`__s11_abort_added_column_structure__`');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- -------------------------------------------------------------
-- 4. 唯一索引前置校验（重复数据存在时中止，不自动清理）
-- -------------------------------------------------------------
SET @s11_dup_business_no := (
    SELECT COUNT(*) FROM (
        SELECT `business_no`
        FROM `points_record`
        WHERE `business_no` IS NOT NULL
        GROUP BY `business_no`
        HAVING COUNT(*) > 1
    ) t
);

SET @s11_sql := IF(@s11_dup_business_no = 0,
  'SELECT ''S11 points_record.business_no duplicate check passed'' AS result',
  'SELECT ''S11 中止：points_record.business_no 存在重复非空值，禁止自动清理'' AS abort_reason');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_sql := IF(@s11_dup_business_no = 0,
  'SELECT 1 AS proceed',
  'SELECT * FROM information_schema.`__s11_abort_duplicate_business_no__`');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_dup_subsidy := (
    SELECT COUNT(*) FROM (
        SELECT `order_item_id`
        FROM `points_subsidy_record`
        GROUP BY `order_item_id`
        HAVING COUNT(*) > 1
    ) t
);

SET @s11_sql := IF(@s11_dup_subsidy = 0,
  'SELECT ''S11 points_subsidy_record.order_item_id duplicate check passed'' AS result',
  'SELECT ''S11 中止：points_subsidy_record.order_item_id 存在重复值'' AS abort_reason');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_sql := IF(@s11_dup_subsidy = 0,
  'SELECT 1 AS proceed',
  'SELECT * FROM information_schema.`__s11_abort_duplicate_subsidy_item__`');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- -------------------------------------------------------------
-- 5. 幂等新增索引（存在则校验完整结构；不存在则创建）
--
-- 结构签名格式：列名:序号:是否非唯一:前缀长度（sub_part 为空）
-- 逐列按 seq_in_index 拼接，可同时校验唯一性、字段数量、字段名称、
-- 字段顺序与前缀索引；签名不一致即中止，不允许"同名即跳过"。
-- -------------------------------------------------------------
-- 5.1 points_record 唯一业务号
SET @s11_idx_exists := (SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_record' AND index_name='uk_points_business_no');
SET @s11_idx_sig := (SELECT GROUP_CONCAT(
    CONCAT(column_name, ':', seq_in_index, ':', non_unique, ':', IFNULL(sub_part, ''))
    ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_record'
    AND index_name='uk_points_business_no' AND index_type='BTREE');
SET @s11_ddl := IF(@s11_idx_exists=0,
  'ALTER TABLE `points_record` ADD UNIQUE KEY `uk_points_business_no` (`business_no`)',
  IF(@s11_idx_sig='business_no:1:0:','SELECT ''uk_points_business_no 已存在且结构一致，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_index_structure__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- 5.2 points_record 普通索引
SET @s11_idx_exists := (SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_record' AND index_name='idx_points_user_created');
SET @s11_idx_sig := (SELECT GROUP_CONCAT(
    CONCAT(column_name, ':', seq_in_index, ':', non_unique, ':', IFNULL(sub_part, ''))
    ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_record'
    AND index_name='idx_points_user_created' AND index_type='BTREE');
SET @s11_ddl := IF(@s11_idx_exists=0,
  'ALTER TABLE `points_record` ADD KEY `idx_points_user_created` (`user_id`,`created_at`,`id`)',
  IF(@s11_idx_sig='user_id:1:1:,created_at:2:1:,id:3:1:','SELECT ''idx_points_user_created 已存在且结构一致，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_index_structure__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_idx_exists := (SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_record' AND index_name='idx_points_order');
SET @s11_idx_sig := (SELECT GROUP_CONCAT(
    CONCAT(column_name, ':', seq_in_index, ':', non_unique, ':', IFNULL(sub_part, ''))
    ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_record'
    AND index_name='idx_points_order' AND index_type='BTREE');
SET @s11_ddl := IF(@s11_idx_exists=0,
  'ALTER TABLE `points_record` ADD KEY `idx_points_order` (`order_id`)',
  IF(@s11_idx_sig='order_id:1:1:','SELECT ''idx_points_order 已存在且结构一致，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_index_structure__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_idx_exists := (SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_record' AND index_name='idx_points_order_item');
SET @s11_idx_sig := (SELECT GROUP_CONCAT(
    CONCAT(column_name, ':', seq_in_index, ':', non_unique, ':', IFNULL(sub_part, ''))
    ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_record'
    AND index_name='idx_points_order_item' AND index_type='BTREE');
SET @s11_ddl := IF(@s11_idx_exists=0,
  'ALTER TABLE `points_record` ADD KEY `idx_points_order_item` (`order_item_id`)',
  IF(@s11_idx_sig='order_item_id:1:1:','SELECT ''idx_points_order_item 已存在且结构一致，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_index_structure__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- 5.3 merchant_order 待发放扫描索引
SET @s11_idx_exists := (SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='merchant_order' AND index_name='idx_mo_points_scan');
SET @s11_idx_sig := (SELECT GROUP_CONCAT(
    CONCAT(column_name, ':', seq_in_index, ':', non_unique, ':', IFNULL(sub_part, ''))
    ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='merchant_order'
    AND index_name='idx_mo_points_scan' AND index_type='BTREE');
SET @s11_ddl := IF(@s11_idx_exists=0,
  'ALTER TABLE `merchant_order` ADD KEY `idx_mo_points_scan` (`status`,`points_eligible_at`,`id`)',
  IF(@s11_idx_sig='status:1:1:,points_eligible_at:2:1:,id:3:1:','SELECT ''idx_mo_points_scan 已存在且结构一致，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_index_structure__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- 5.4 order_item 发放状态索引
SET @s11_idx_exists := (SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='order_item' AND index_name='idx_oi_points_grant');
SET @s11_idx_sig := (SELECT GROUP_CONCAT(
    CONCAT(column_name, ':', seq_in_index, ':', non_unique, ':', IFNULL(sub_part, ''))
    ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='order_item'
    AND index_name='idx_oi_points_grant' AND index_type='BTREE');
SET @s11_ddl := IF(@s11_idx_exists=0,
  'ALTER TABLE `order_item` ADD KEY `idx_oi_points_grant` (`points_grant_status`,`id`)',
  IF(@s11_idx_sig='points_grant_status:1:1:,id:2:1:','SELECT ''idx_oi_points_grant 已存在且结构一致，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_index_structure__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- 5.5 points_subsidy_record 索引（新表已建；若表已存在但缺索引则补建）
SET @s11_idx_exists := (SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record' AND index_name='uk_subsidy_order_item');
SET @s11_idx_sig := (SELECT GROUP_CONCAT(
    CONCAT(column_name, ':', seq_in_index, ':', non_unique, ':', IFNULL(sub_part, ''))
    ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
    AND index_name='uk_subsidy_order_item' AND index_type='BTREE');
SET @s11_ddl := IF(@s11_idx_exists=0,
  'ALTER TABLE `points_subsidy_record` ADD UNIQUE KEY `uk_subsidy_order_item` (`order_item_id`)',
  IF(@s11_idx_sig='order_item_id:1:0:','SELECT ''uk_subsidy_order_item 已存在且结构一致，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_index_structure__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_idx_exists := (SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record' AND index_name='uk_subsidy_release_settlement');
SET @s11_idx_sig := (SELECT GROUP_CONCAT(
    CONCAT(column_name, ':', seq_in_index, ':', non_unique, ':', IFNULL(sub_part, ''))
    ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
    AND index_name='uk_subsidy_release_settlement' AND index_type='BTREE');
SET @s11_ddl := IF(@s11_idx_exists=0,
  'ALTER TABLE `points_subsidy_record` ADD UNIQUE KEY `uk_subsidy_release_settlement` (`release_settlement_id`)',
  IF(@s11_idx_sig='release_settlement_id:1:0:','SELECT ''uk_subsidy_release_settlement 已存在且结构一致，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_index_structure__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_idx_exists := (SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record' AND index_name='idx_subsidy_reserve_status');
SET @s11_idx_sig := (SELECT GROUP_CONCAT(
    CONCAT(column_name, ':', seq_in_index, ':', non_unique, ':', IFNULL(sub_part, ''))
    ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
    AND index_name='idx_subsidy_reserve_status' AND index_type='BTREE');
SET @s11_ddl := IF(@s11_idx_exists=0,
  'ALTER TABLE `points_subsidy_record` ADD KEY `idx_subsidy_reserve_status` (`reserve_status`,`reserved_at`)',
  IF(@s11_idx_sig='reserve_status:1:1:,reserved_at:2:1:','SELECT ''idx_subsidy_reserve_status 已存在且结构一致，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_index_structure__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_idx_exists := (SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record' AND index_name='idx_subsidy_order');
SET @s11_idx_sig := (SELECT GROUP_CONCAT(
    CONCAT(column_name, ':', seq_in_index, ':', non_unique, ':', IFNULL(sub_part, ''))
    ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
    AND index_name='idx_subsidy_order' AND index_type='BTREE');
SET @s11_ddl := IF(@s11_idx_exists=0,
  'ALTER TABLE `points_subsidy_record` ADD KEY `idx_subsidy_order` (`order_id`)',
  IF(@s11_idx_sig='order_id:1:1:','SELECT ''idx_subsidy_order 已存在且结构一致，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_index_structure__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_idx_exists := (SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record' AND index_name='idx_subsidy_merchant_status');
SET @s11_idx_sig := (SELECT GROUP_CONCAT(
    CONCAT(column_name, ':', seq_in_index, ':', non_unique, ':', IFNULL(sub_part, ''))
    ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
    AND index_name='idx_subsidy_merchant_status' AND index_type='BTREE');
SET @s11_ddl := IF(@s11_idx_exists=0,
  'ALTER TABLE `points_subsidy_record` ADD KEY `idx_subsidy_merchant_status` (`merchant_id`,`status`)',
  IF(@s11_idx_sig='merchant_id:1:1:,status:2:1:','SELECT ''idx_subsidy_merchant_status 已存在且结构一致，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_index_structure__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_idx_exists := (SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record' AND index_name='idx_subsidy_settlement');
SET @s11_idx_sig := (SELECT GROUP_CONCAT(
    CONCAT(column_name, ':', seq_in_index, ':', non_unique, ':', IFNULL(sub_part, ''))
    ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
    AND index_name='idx_subsidy_settlement' AND index_type='BTREE');
SET @s11_ddl := IF(@s11_idx_exists=0,
  'ALTER TABLE `points_subsidy_record` ADD KEY `idx_subsidy_settlement` (`settlement_record_id`)',
  IF(@s11_idx_sig='settlement_record_id:1:1:','SELECT ''idx_subsidy_settlement 已存在且结构一致，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_index_structure__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_idx_exists := (SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record' AND index_name='idx_subsidy_return');
SET @s11_idx_sig := (SELECT GROUP_CONCAT(
    CONCAT(column_name, ':', seq_in_index, ':', non_unique, ':', IFNULL(sub_part, ''))
    ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_subsidy_record'
    AND index_name='idx_subsidy_return' AND index_type='BTREE');
SET @s11_ddl := IF(@s11_idx_exists=0,
  'ALTER TABLE `points_subsidy_record` ADD KEY `idx_subsidy_return` (`return_request_id`)',
  IF(@s11_idx_sig='return_request_id:1:1:','SELECT ''idx_subsidy_return 已存在且结构一致，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_index_structure__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- 5.6 points_account 用户唯一索引
SET @s11_idx_exists := (SELECT COUNT(*) FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_account' AND index_name='uk_points_account_user');
SET @s11_idx_sig := (SELECT GROUP_CONCAT(
    CONCAT(column_name, ':', seq_in_index, ':', non_unique, ':', IFNULL(sub_part, ''))
    ORDER BY seq_in_index SEPARATOR ',')
  FROM information_schema.statistics
  WHERE table_schema=DATABASE() AND table_name='points_account'
    AND index_name='uk_points_account_user' AND index_type='BTREE');
SET @s11_ddl := IF(@s11_idx_exists=0,
  'ALTER TABLE `points_account` ADD UNIQUE KEY `uk_points_account_user` (`user_id`)',
  IF(@s11_idx_sig='user_id:1:0:','SELECT ''uk_points_account_user 已存在且结构一致，跳过'' AS result','SELECT * FROM information_schema.`__s11_abort_index_structure__`'));
PREPARE s11_stmt FROM @s11_ddl; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- -------------------------------------------------------------
-- 6. 历史数据回填（只写新列，不覆盖已有非空值）
-- -------------------------------------------------------------
-- 6.1 订单实付与抵扣默认值
-- 历史未支付订单（paid_at 为空，含取消/待支付）不得记为已支付现金；
-- 只有 paid_at 非空的历史订单才把订单总额写入现金快照。
UPDATE `orders`
SET `cash_pay_amount` = CASE
    WHEN `paid_at` IS NOT NULL THEN `total_amount`
    ELSE 0.00
END
WHERE `cash_pay_amount` IS NULL;

UPDATE `orders`
SET `points_used` = 0
WHERE `points_used` IS NULL;

UPDATE `orders`
SET `points_discount_amount` = 0.00
WHERE `points_discount_amount` IS NULL;

-- 6.2 子订单实付、抵扣与可发放时间
-- 仅 PAID / COMPLETED / REFUNDED 视为已支付；CANCELLED、PENDING 等回填 0。
UPDATE `merchant_order`
SET `cash_pay_amount` = CASE
    WHEN `status` IN ('PAID','COMPLETED','REFUNDED') THEN `total_amount`
    ELSE 0.00
END
WHERE `cash_pay_amount` IS NULL;

UPDATE `merchant_order`
SET `points_discount_amount` = 0.00
WHERE `points_discount_amount` IS NULL;

UPDATE `merchant_order`
SET `points_eligible_at` = DATE_ADD(`completed_at`, INTERVAL 24 HOUR)
WHERE `completed_at` IS NOT NULL
  AND `points_eligible_at` IS NULL;

-- 6.3 明细实付、抵扣默认值与历史已完成排除
-- 明细现金快照跟随所属子订单状态；未支付子订单的明细回填 0。
UPDATE `order_item` oi
JOIN `merchant_order` mo ON mo.id = oi.`merchant_order_id`
SET oi.`cash_pay_amount` = CASE
    WHEN mo.`status` IN ('PAID','COMPLETED','REFUNDED') THEN oi.`amount`
    ELSE 0.00
END
WHERE oi.`cash_pay_amount` IS NULL;

UPDATE `order_item`
SET `points_discount_amount` = 0.00
WHERE `points_discount_amount` IS NULL;

UPDATE `order_item`
SET `points_used` = 0
WHERE `points_used` IS NULL;

-- 历史已完成明细排除：只在首次迁移执行。
-- 重复执行时若不加此限制，会把"迁移后新完成、尚待业务发放积分"的明细
-- 误标记为 LEGACY_EXCLUDED，破坏批次2的发放状态。
UPDATE `order_item` oi
JOIN `merchant_order` mo ON mo.id = oi.`merchant_order_id`
SET oi.`points_grant_status` = 'LEGACY_EXCLUDED'
WHERE oi.`points_grant_status` = 'NONE'
  AND mo.`status` = 'COMPLETED'
  AND @s11_is_first_run = 1;

-- 6.4 结算快照（两个字段各自仅在自身为 NULL 时赋值）
UPDATE `settlement_record` sr
JOIN `order_item` oi ON oi.id = sr.`order_item_id`
SET sr.`cash_pay_amount` = oi.`cash_pay_amount`
WHERE sr.`cash_pay_amount` IS NULL;

UPDATE `settlement_record` sr
JOIN `order_item` oi ON oi.id = sr.`order_item_id`
SET sr.`points_discount_amount` = oi.`points_discount_amount`
WHERE sr.`points_discount_amount` IS NULL;

-- 6.5 平台托管现金与迁移基线（仅首次执行写入基线）
-- 基线的"未初始化 + 已有补贴记录"检查已前移至第 1.1 节（只读，先于 DDL/DML）。

-- 停写范围：从执行本节前到第 7 节校验通过，必须暂停 orders / merchant_order /
-- order_item / settlement_record / return_request / wallet / wallet_record /
-- platform_account / platform_flow / points_record 的全部写入；
-- 第 7 节校验通过且基线核验完成后，才允许恢复业务写入。
--
-- 托管现金只在首次迁移初始化：held_amount 的口径是"已收款、尚未结算给商家的
-- 买家现金"。现有 OrderService 支付时只增加 balance，SettlementService 结算时
-- 只减少 balance，ReturnService 退款时也只调整 balance，三者均未维护
-- held_amount。因此迁移时只能由 PAID 明细推导一次初值。
-- 重复执行不得再次重算：否则会覆盖迁移后由业务代码维护的合法托管金额变化。
-- 重复执行改为第 7 节只读校验，不一致即中止，由人工核验。
UPDATE `platform_account` pa
SET pa.`held_amount` = (
  SELECT COALESCE(SUM(oi.`cash_pay_amount`), 0)
  FROM `order_item` oi
  JOIN `merchant_order` mo ON mo.id = oi.`merchant_order_id`
  WHERE mo.`status` = 'PAID'
)
WHERE pa.`opening_at` IS NULL;

-- 历史准备金从 0 开始；仅首次迁移（尚未写入基线）执行。
-- 重复执行不触碰该字段，合法非零准备金由第 7 节与 RESERVED 台账对账校验。
UPDATE `platform_account`
SET `reserved_amount` = 0.00
WHERE `opening_at` IS NULL;

-- 写入迁移基线，只写一次；不得假定平台历史余额为零。
-- opening_balance 与 opening_flow_id 在同一条 UPDATE 内取值，保证快照一致；
-- 后续对账以 platform_flow.id > opening_flow_id 判定迁移后流水，
-- 不再依赖 datetime 秒级精度。
-- opening_at 同时作为"历史明细"的时间边界（第 6.3 节与第 7 节使用），
-- 因此必须保证执行期间的停写窗口。
UPDATE `platform_account`
SET `opening_balance` = `balance`,
    `opening_held_amount` = `held_amount`,
    `opening_reserved_amount` = 0.00,
    `opening_flow_id` = COALESCE((SELECT MAX(pf.`id`) FROM `platform_flow` pf), 0),
    `opening_at` = NOW()
WHERE `opening_at` IS NULL;

-- -------------------------------------------------------------
-- 7. 迁移后诊断与校验
-- -------------------------------------------------------------
SELECT 'orders cash_pay_amount null' AS check_item, COUNT(*) AS cnt
FROM `orders` WHERE `cash_pay_amount` IS NULL
UNION ALL
SELECT 'merchant_order cash_pay_amount null', COUNT(*)
FROM `merchant_order` WHERE `cash_pay_amount` IS NULL
UNION ALL
SELECT 'order_item cash_pay_amount null', COUNT(*)
FROM `order_item` WHERE `cash_pay_amount` IS NULL
UNION ALL
SELECT 'settlement_record cash_pay_amount null', COUNT(*)
FROM `settlement_record` WHERE `cash_pay_amount` IS NULL
UNION ALL
-- 抵扣金额显式判空：NULL 参与算术比较会得到 NULL，不能依赖 <> 捕获
SELECT 'orders points_discount_amount null', COUNT(*)
FROM `orders` WHERE `points_discount_amount` IS NULL
UNION ALL
SELECT 'merchant_order points_discount_amount null', COUNT(*)
FROM `merchant_order` WHERE `points_discount_amount` IS NULL
UNION ALL
SELECT 'order_item points_discount_amount null', COUNT(*)
FROM `order_item` WHERE `points_discount_amount` IS NULL
UNION ALL
SELECT 'settlement_record points_discount_amount null', COUNT(*)
FROM `settlement_record` WHERE `points_discount_amount` IS NULL
UNION ALL
-- 订单现金快照：已支付按“现金 + 抵扣 = 总额”校验；
-- 未支付（含取消/待支付）必须现金 0、抵扣 0。
SELECT 'orders cash snapshot mismatch', COUNT(*)
FROM `orders`
WHERE (`paid_at` IS NOT NULL
       AND `cash_pay_amount` + `points_discount_amount` <> `total_amount`)
   OR (`paid_at` IS NULL
       AND (`cash_pay_amount` <> 0.00 OR `points_discount_amount` <> 0.00))
UNION ALL
-- 子订单现金快照：已支付状态按下单总额校验；未支付状态必须两项均为 0。
SELECT 'merchant_order cash snapshot mismatch', COUNT(*)
FROM `merchant_order`
WHERE (`status` IN ('PAID','COMPLETED','REFUNDED')
       AND `cash_pay_amount` + `points_discount_amount` <> `total_amount`)
   OR (`status` NOT IN ('PAID','COMPLETED','REFUNDED')
       AND (`cash_pay_amount` <> 0.00 OR `points_discount_amount` <> 0.00))
UNION ALL
-- 明细现金快照：跟随所属子订单的已支付状态判断。
SELECT 'order_item cash snapshot mismatch', COUNT(*)
FROM `order_item` oi
JOIN `merchant_order` mo ON mo.id = oi.`merchant_order_id`
WHERE (mo.`status` IN ('PAID','COMPLETED','REFUNDED')
       AND oi.`cash_pay_amount` + oi.`points_discount_amount` <> oi.`amount`)
   OR (mo.`status` NOT IN ('PAID','COMPLETED','REFUNDED')
       AND (oi.`cash_pay_amount` <> 0.00 OR oi.`points_discount_amount` <> 0.00))
UNION ALL
-- 结算记录只对应已结算明细，继续按结算总额口径校验。
SELECT 'settlement split mismatch', COUNT(*)
FROM `settlement_record` WHERE `cash_pay_amount` + `points_discount_amount` <> `total_amount`
-- 仅校验迁移前的历史明细：首次迁移时第 6.3 节已把历史已完成明细置为
-- LEGACY_EXCLUDED；迁移后新产生的已完成明细由业务逻辑负责发放状态，
-- 重复执行时不得把它们判为异常。历史边界沿用 opening_at（依赖停写窗口）。
UNION ALL
SELECT 'completed legacy item still NONE', COUNT(*)
FROM `order_item` oi
JOIN `merchant_order` mo ON mo.id = oi.`merchant_order_id`
WHERE mo.`status` = 'COMPLETED'
  AND oi.`points_grant_status` = 'NONE'
  AND oi.`created_at` <= (SELECT MAX(pa.`opening_at`) FROM `platform_account` pa)
UNION ALL
-- 准备金不允许为负
SELECT 'platform reserved negative', COUNT(*)
FROM `platform_account` WHERE `reserved_amount` < 0
UNION ALL
-- 准备金对账（首次与重复执行均适用）：
--   账户 reserved_amount 必须等于台账中仍处于 RESERVED 的 reserve_amount 合计。
--   合法非零准备金在此通过；只有账户与台账不一致才中止。
--   零抵扣明细不产生补贴记录，因此台账合计只统计 RESERVED 行。
SELECT 'platform reserved vs ledger mismatch', COUNT(*)
FROM `platform_account` pa
WHERE pa.`reserved_amount` <> COALESCE((
        SELECT SUM(psr.`reserve_amount`)
        FROM `points_subsidy_record` psr
        WHERE psr.`reserve_status` = 'RESERVED'
      ), 0)
UNION ALL
-- 零抵扣明细不应产生补贴记录：存在即说明台账口径被破坏
SELECT 'subsidy record non-positive reserve', COUNT(*)
FROM `points_subsidy_record` WHERE `reserve_amount` <= 0
UNION ALL
-- 首次迁移：第 1.1 节已阻止历史非零准备金进入，第 6.5 节只在首次执行置 0，
-- 因此首次执行完成时准备金必须为 0；重复执行时本项恒为 0，不参与阻止。
SELECT 'first init reserved not zero', IF(@s11_is_first_run = 1,
       (SELECT COUNT(*) FROM `platform_account` WHERE `reserved_amount` <> 0), 0)
UNION ALL
SELECT 'platform opening_at null', COUNT(*)
FROM `platform_account` WHERE `opening_at` IS NULL;

SELECT pa.`id`,
       pa.`balance`,
       pa.`held_amount`,
       COALESCE((
         SELECT SUM(oi.`cash_pay_amount`)
         FROM `order_item` oi
         JOIN `merchant_order` mo ON mo.id = oi.`merchant_order_id`
         WHERE mo.`status` = 'PAID'
       ), 0) AS expected_held,
       pa.`reserved_amount`,
       pa.`opening_balance`,
       pa.`opening_held_amount`,
       pa.`opening_reserved_amount`,
       pa.`opening_at`,
       pa.`balance` - pa.`held_amount` - pa.`reserved_amount` AS free_amount
FROM `platform_account` pa;

-- 准备金对账明细（只读诊断，不修改任何金额）：
--   输出首次/重复执行标志、账户准备金、RESERVED 台账合计与差额，
--   便于在差异导致中止时直接定位，而不是靠人工猜测。
SELECT pa.`id`,
       @s11_is_first_run AS is_first_run,
       pa.`reserved_amount` AS account_reserved,
       COALESCE((
         SELECT SUM(psr.`reserve_amount`)
         FROM `points_subsidy_record` psr
         WHERE psr.`reserve_status` = 'RESERVED'
       ), 0) AS ledger_reserved,
       pa.`reserved_amount` - COALESCE((
         SELECT SUM(psr.`reserve_amount`)
         FROM `points_subsidy_record` psr
         WHERE psr.`reserve_status` = 'RESERVED'
       ), 0) AS reserved_diff
FROM `platform_account` pa;

-- 期末现金对账：balance = opening_balance + 迁移后流水净额
-- 迁移后流水以 platform_flow.id > opening_flow_id 判定，避免同秒流水的
-- created_at 边界歧义。
-- 前提：所有 platform_account.balance 变化都必须有对应的 platform_flow 记录。
-- 当前主链路（OrderService 支付、SettlementService 结算、ReturnService 退款）
-- 均同时写 flow；PlatformReserveService 预留/释放会修改 balance 但尚未接入
-- 主链路，接入前必须补齐平台流水或调整本等式，否则重复执行会在本节中止。
SELECT pa.`id`,
       pa.`opening_balance`,
       pa.`opening_flow_id`,
       COALESCE(SUM(CASE WHEN pf.`id` > pa.`opening_flow_id` THEN pf.`amount` ELSE 0 END), 0)
         AS post_migration_cash_net,
       pa.`opening_balance`
         + COALESCE(SUM(CASE WHEN pf.`id` > pa.`opening_flow_id` THEN pf.`amount` ELSE 0 END), 0)
         AS expected_balance,
       pa.`balance` AS actual_balance
FROM `platform_account` pa
LEFT JOIN `platform_flow` pf ON pf.`platform_account_id` = pa.`id`
GROUP BY pa.`id`;

-- 迁移后流水时间异常诊断（应接近 0；仅提示，不参与中止判定）
SELECT 'post-migration flow created before opening_at' AS check_item, COUNT(*) AS cnt
FROM `platform_flow` pf
JOIN `platform_account` pa ON pa.`id` = pf.`platform_account_id`
WHERE pf.`id` > pa.`opening_flow_id`
  AND pa.`opening_at` IS NOT NULL
  AND pf.`created_at` < pa.`opening_at`;

-- 汇总校验：任一异常计数 > 0 则中止
SET @s11_validation_errors := (
    (SELECT COUNT(*) FROM `orders` WHERE `cash_pay_amount` IS NULL)
  + (SELECT COUNT(*) FROM `merchant_order` WHERE `cash_pay_amount` IS NULL)
  + (SELECT COUNT(*) FROM `order_item` WHERE `cash_pay_amount` IS NULL)
  + (SELECT COUNT(*) FROM `settlement_record` WHERE `cash_pay_amount` IS NULL)
  + (SELECT COUNT(*) FROM `orders` WHERE `points_discount_amount` IS NULL)
  + (SELECT COUNT(*) FROM `merchant_order` WHERE `points_discount_amount` IS NULL)
  + (SELECT COUNT(*) FROM `order_item` WHERE `points_discount_amount` IS NULL)
  + (SELECT COUNT(*) FROM `settlement_record` WHERE `points_discount_amount` IS NULL)
  + (SELECT COUNT(*) FROM `orders`
      WHERE (`paid_at` IS NOT NULL
             AND `cash_pay_amount` + `points_discount_amount` <> `total_amount`)
         OR (`paid_at` IS NULL
             AND (`cash_pay_amount` <> 0.00 OR `points_discount_amount` <> 0.00)))
  + (SELECT COUNT(*) FROM `merchant_order`
      WHERE (`status` IN ('PAID','COMPLETED','REFUNDED')
             AND `cash_pay_amount` + `points_discount_amount` <> `total_amount`)
         OR (`status` NOT IN ('PAID','COMPLETED','REFUNDED')
             AND (`cash_pay_amount` <> 0.00 OR `points_discount_amount` <> 0.00)))
  + (SELECT COUNT(*) FROM `order_item` oi
      JOIN `merchant_order` mo ON mo.id = oi.`merchant_order_id`
      WHERE (mo.`status` IN ('PAID','COMPLETED','REFUNDED')
             AND oi.`cash_pay_amount` + oi.`points_discount_amount` <> oi.`amount`)
         OR (mo.`status` NOT IN ('PAID','COMPLETED','REFUNDED')
             AND (oi.`cash_pay_amount` <> 0.00 OR oi.`points_discount_amount` <> 0.00)))
  + (SELECT COUNT(*) FROM `settlement_record` WHERE `cash_pay_amount` + `points_discount_amount` <> `total_amount`)
  + (SELECT COUNT(*) FROM `order_item` oi JOIN `merchant_order` mo ON mo.id = oi.`merchant_order_id`
      WHERE mo.`status` = 'COMPLETED' AND oi.`points_grant_status` = 'NONE'
        AND oi.`created_at` <= (SELECT MAX(pa.`opening_at`) FROM `platform_account` pa))
  + (SELECT COUNT(*) FROM `platform_account` WHERE `reserved_amount` < 0)
  + (SELECT COUNT(*) FROM `platform_account` pa
      WHERE pa.`reserved_amount` <> COALESCE((
        SELECT SUM(psr.`reserve_amount`) FROM `points_subsidy_record` psr
        WHERE psr.`reserve_status` = 'RESERVED'
      ), 0))
  + (SELECT COUNT(*) FROM `points_subsidy_record` WHERE `reserve_amount` <= 0)
  + IF(@s11_is_first_run = 1,
      (SELECT COUNT(*) FROM `platform_account` WHERE `reserved_amount` <> 0), 0)
  + (SELECT COUNT(*) FROM `platform_account` WHERE `opening_at` IS NULL)
  + (SELECT COUNT(*) FROM `platform_account` pa
      WHERE pa.`held_amount` <> COALESCE((
        SELECT SUM(oi.`cash_pay_amount`) FROM `order_item` oi
        JOIN `merchant_order` mo ON mo.id = oi.`merchant_order_id`
        WHERE mo.`status` = 'PAID'
      ), 0))
  + (SELECT COUNT(*) FROM `platform_account` pa
      WHERE pa.`balance` <> pa.`opening_balance` + COALESCE((
        SELECT SUM(pf.`amount`) FROM `platform_flow` pf
        WHERE pf.`platform_account_id` = pa.`id`
          AND pf.`id` > pa.`opening_flow_id`
      ), 0))
  + (SELECT COUNT(*) FROM `platform_account` pa
      WHERE pa.`opening_flow_id` > COALESCE((
        SELECT MAX(pf.`id`) FROM `platform_flow` pf
      ), 0))
);

SET @s11_sql := IF(@s11_validation_errors = 0,
  'SELECT ''S11 validation passed'' AS result',
  'SELECT ''S11 中止：迁移后校验未通过，请根据上方诊断结果人工处理'' AS abort_reason');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

SET @s11_sql := IF(@s11_validation_errors = 0,
  'SELECT 1 AS proceed',
  'SELECT * FROM information_schema.`__s11_abort_validation__`');
PREPARE s11_stmt FROM @s11_sql; EXECUTE s11_stmt; DEALLOCATE PREPARE s11_stmt;

-- -------------------------------------------------------------
-- 8. 执行中断后的恢复流程（人工执行）
--
-- 8.1 MySQL DDL 与事务边界
--   1) MySQL 8.0 的 CREATE TABLE / ALTER TABLE 会隐式提交当前事务，
--      无法被外层事务包裹；本脚本因此不具备"整份脚本原子生效"的能力。
--   2) 本脚本不提供、也无法提供整份迁移的整体事务回滚保证。
--   3) 会话变量与 PREPARE 属会话级对象，不构成事务，也不随语句回滚。
--
-- 8.2 中断时可能已经生效的内容
--   1) DDL：新增表、新增列、新增索引（按已完成的阶段）。
--   2) DML：新列回填、held_amount 重算、platform_account 基线五字段写入；
--      首次执行还可能出现 order_item.points_grant_status 的 LEGACY_EXCLUDED
--      标记与 reserved_amount 置 0。
--   3) 上述变更不会因后续语句失败而自动撤销。
--
-- 8.3 恢复步骤（按顺序执行，以下核查均为只读）
--   1) 立即停止后续执行，不再推进脚本。
--   2) 记录失败语句、错误码与错误信息、所在节号、执行账号、会话与时间。
--   3) 检查已创建对象：对照 8.5 清单，核对 information_schema 中的
--      表、列、索引是否存在且结构与预期一致。
--   4) 检查已完成的数据回填：逐表统计第 6 节各字段的非空数量与默认值数量，
--      确认是否符合预期；重点核对是否已出现 LEGACY_EXCLUDED 标记
--      （该标记只应在首次执行时产生）。
--   5) 核验 platform_account：
--      - held_amount 是否等于 PAID 明细 cash_pay_amount 合计；
--      - reserved_amount 是否等于 points_subsidy_record 中 RESERVED 行
--        reserve_amount 合计（首次执行完成时应为 0）；
--      - opening_balance / opening_held_amount / opening_reserved_amount /
--        opening_at / opening_flow_id 是否为空或部分写入；
--      - opening_flow_id 是否小于等于 platform_flow 当前 MAX(id)。
--   6) 根据 3)-5) 结果二选一：
--      a) 结构完成且回填值与预期一致 → 先修复失败根因，再决定是否从失败阶段
--         继续执行；
--      b) 存在结构异常或回填值异常 → 按执行前备份恢复，不要继续推进。
--   7) 继续执行前必须确认已回填数据正确；结构检查的幂等跳过不会校验、
--      也不会撤销此前写入的回填值。
--   8) 若 opening_at 已写入，则重跑会被判定为"重复执行"，不会再补做
--      LEGACY_EXCLUDED 标记；此时必须人工确认历史已完成明细的标记结果。
--
-- 8.4 明确限制
--   1) 不得把"重跑脚本"等同于"恢复"：重跑只会跳过已存在的结构，
--      不会回滚已写入的数据，也不会修复错误回填。
--   2) 本脚本不声称具备整份迁移的事务回滚能力。
--   3) 禁止使用反向 UPDATE 修改历史金额、状态、钱包流水、平台流水。
--   4) 准备金/托管现金对账不一致时，只能人工核验并修复根因，
--      不得通过修改 reserved_amount / held_amount / 台账金额使校验通过。
--
-- 8.5 对象清单（仅供核查，不自动删除）
--   新增表：points_account、points_subsidy_record
--   新增索引：uk_points_business_no、idx_points_user_created、idx_points_order、
--             idx_points_order_item、idx_mo_points_scan、idx_oi_points_grant、
--             uk_subsidy_order_item、uk_subsidy_release_settlement、
--             idx_subsidy_reserve_status、idx_subsidy_order、
--             idx_subsidy_merchant_status、idx_subsidy_settlement、
--             idx_subsidy_return、uk_points_account_user
--   新增列：见第 3 节各 ALTER 语句
--   本脚本不创建例程对象；会话级 PREPARE 随连接断开自动释放。
-- -------------------------------------------------------------

-- -------------------------------------------------------------
-- 9. 回滚与备份边界（人工执行，禁止在业务运行期直接执行）
--
-- 9.1 基本原则
--   1) 代码回滚后，新增表/新增列可以保留；旧代码不读取新列。
--      但保留新结构不等于数据回滚：已回填的新列值不会被自动撤销。
--   2) 彻底回滚只能依赖迁移前备份，且是有损回退：备份之后产生的
--      订单、结算、退款、钱包、平台流水等业务数据会丢失。
--      不得把本流程描述为无损回滚。
--   3) 不允许通过反向 UPDATE 修改历史金额、已有状态、钱包余额、
--      钱包流水、平台流水，也不允许用反向 UPDATE 伪造"已回滚"状态。
--   4) 是否回滚由第 8 节核验结果决定，不得默认执行。
--
-- 9.2 代码回滚（保留新结构）
--   1) 停止后端，回退到迁移前代码版本。
--   2) 保留 points_account、points_subsidy_record 及全部新增列。
--   3) 旧代码不引用新增列；新增列均有默认值或允许 NULL。
--   4) 旧代码不会维护 held_amount / reserved_amount 等新字段；
--      若之后再次迁移，必须重新核验这些字段，不能假定仍为 0。
--
-- 9.3 完整回滚（推荐：恢复到新的临时数据库，核验后切换）
--   1) 停止后端及所有业务写入，禁止新订单、支付、结算、退款、提现。
--   2) 如已产生真实积分数据，先单独备份 points_account、
--      points_record、points_subsidy_record，避免后续删除新表时丢失积分。
--   3) 新建临时数据库（例如 campus_second_hand_restore_YYYYMMDD_HHMMSS）。
--   4) 将迁移前的完整备份恢复到临时库；不要在业务库中先恢复父业务表。
--   5) 临时库核验：
--      - 21 张表、表结构、外键、索引完整；
--      - 订单/子订单/明细/结算/钱包/平台流水行数与金额基线一致；
--      - platform_account.balance 与备份时点一致；
--      - 不包含 points_account、points_subsidy_record 及新增列。
--   6) 核验通过后停止旧库写入，切换应用到临时库；旧库保留只读，
--      确认无回滚需求后再由 DBA 按备份保留策略处理。
--
-- 9.4 原地恢复（仅在不具备新库切换条件且经批准时执行）
--   1) 停止后端及所有业务写入。
--   2) 备份 points_account、points_record、points_subsidy_record
--      （如有真实积分数据）；备份失败则不得继续。
--   3) 处理新表及其外键依赖：
--      - points_subsidy_record 对 orders、order_item、settlement_record、
--        merchant、return_request 有外键；
--      - points_account 对 sys_user 有外键；
--      - 必须先删除 points_subsidy_record、points_account，或在恢复期间
--        显式关闭外键检查；
--      - 不能先恢复父业务表，再直接删除仍有外键依赖的新表。
--   4) 推荐顺序：
--        SET FOREIGN_KEY_CHECKS = 0;
--        DROP TABLE IF EXISTS points_subsidy_record;
--        DROP TABLE IF EXISTS points_account;
--        恢复迁移前的完整数据库快照（全部 21 张表的结构与数据）；
--        禁止只恢复被 ALTER 的 7 张表（points_record、orders、
--        merchant_order、order_item、settlement_record、
--        platform_account、platform_flow）：部分恢复会使表间外键、
--        索引与跨行数据一致性无法保证，且其余 14 张表仍停留在迁移后状态，
--        等于没有真正回滚。原地恢复必须以迁移前的完整数据库快照为准。
--        SET FOREIGN_KEY_CHECKS = 1;
--      注意：恢复脚本可能包含 DROP TABLE / CREATE TABLE，必须在停写窗口
--      内执行；不得在业务运行期直接执行。
--   5) 恢复后必须核验：
--      - 外键约束全部重新启用且有效；
--      - 21 张表、索引、外键数量与迁移前一致；
--      - 订单/子订单/明细/结算/钱包/平台流水行数与金额基线一致；
--      - platform_account 仅保留迁移前字段，余额与备份一致；
--      - 不存在 points_account、points_subsidy_record；
--      - 不存在 31 个新增列（原地恢复使用迁移前完整快照，不应残留任何新增列）；
--   6) 核验通过后重启迁移前代码，先只读验证，再恢复业务写入。
--
-- 9.5 禁止事项
--   1) 不得把"重跑迁移脚本"当作回滚；重跑只跳过已存在结构，
--      不会撤销已回填数据。
--   2) 不得用反向 UPDATE 修改历史金额、状态、钱包、平台流水。
--   3) 不得在未备份积分表的情况下删除 points_account、
--      points_subsidy_record。
--   4) 不得在未停写、未核验外键的情况下原地恢复。
-- -------------------------------------------------------------
