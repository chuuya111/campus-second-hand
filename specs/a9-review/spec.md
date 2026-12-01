# A9 买卖双方评价系统 — 实施规格（Spec）

状态：待项目经理批准后进入编码  
范围：仅评价相关功能；不改 A5 退款资金、A6 充值、A7 自动确认/结算核心、商家等级与费率  
测试库：`campus_second_hand_test`（唯一允许执行测试的数据库）

---

## 1. 目标与边界

### 1.1 老师明确要求

1. 商品评价、商家评价。
2. 买家评价商家，商家评价买家。
3. 商家评价结果转化为买家好评率。
4. 评价必须与真实交易关联，不能任意评价。

### 1.2 本轮交付

- 复用现有 `review` 表，不新增业务字段。
- 新增 1 个唯一索引 + 1 个查询索引的迁移脚本（只提交，不执行）。
- 后端评价创建、分页展示、统计、管理员查询、后端鉴权与归属校验。
- 前端 6 个入口/展示，Element Plus 风格，全部列表分页。
- 定向测试类 `ReviewTest`，覆盖 10 类场景。

### 1.3 明确不做

- 不更新 `merchant.satisfaction_rate`（避免与 A8 未批准规则冲突；统计实时计算）。
- 不修改任何订单、钱包、结算、资金流水、退货记录。
- 不执行 DDL、不执行 Git 写操作、不跑全量 Maven 测试。
- 不开发 A8 动态调级代码。

---

## 2. 数据模型与迁移

### 2.1 复用 `review` 表

现有字段全部复用：

| 字段 | 用途 |
|---|---|
| `order_item_id` | 关联真实交易明细，评价唯一锚点 |
| `reviewer_id` | 评价人（JWT 当前用户，禁止前端传入） |
| `reviewee_id` | 被评价人：买家评商家时为 `merchant.user_id`；商家评买家时为 `orders.user_id` |
| `review_type` | `BUYER_TO_SELLER` / `MERCHANT_TO_BUYER` |
| `rating` | 1–5 星 |
| `content` | 可空，≤1000 字 |
| `created_at` | 服务端写入 |

**不新增 `merchant_id` 的理由**：商家可由 `order_item → merchant_order → merchant` 唯一推导；新增冗余列会带来一致性维护成本。商家被删除受 `AdminService.countReviews` 保护，历史链路稳定。

### 2.2 迁移脚本（只提交，不执行）

文件：`backend/campus-backend/sql/s3-batch4-a9-review-unique.sql`

```sql
-- 执行前重复数据检查（必须返回 0 行）
SELECT order_item_id, review_type, COUNT(*) AS duplicate_count
FROM review
GROUP BY order_item_id, review_type
HAVING COUNT(*) > 1;

-- 唯一约束：同一订单明细同一评价方向只能有一条
ALTER TABLE review
  ADD UNIQUE KEY uk_review_order_item_type (order_item_id, review_type);

-- 查询索引：支撑商家/用户评价分页与满意度统计
ALTER TABLE review
  ADD KEY idx_review_type_reviewee_created (review_type, reviewee_id, created_at);

-- 验证
SHOW INDEX FROM review WHERE Key_name IN
  ('uk_review_order_item_type', 'idx_review_type_reviewee_created');
```

**唯一索引必要性**：业务要求“同一订单商品不能重复评价”，应用层预检查在并发下可能穿透；唯一索引是最终防线，代码同时捕获 `DuplicateKeyException` 转为业务提示。  
**查询索引必要性**：商家满意度、个人收到的评价均按 `review_type + reviewee_id` 过滤并按时间分页，避免数据量增长后全表扫描。

**执行约束**：开发库与测试库均不执行；若重复检查返回非空，必须先人工确认重复数据归属，禁止脚本自动删除。

---

## 3. 业务规则

### 3.1 买家评价商家 `BUYER_TO_SELLER`

允许条件（全部满足）：

1. 当前登录用户 = `orders.user_id`（真实买家）。
2. `order_item.id` 存在，且其 `merchant_order` 存在、`merchant_order.status = 'COMPLETED'`。
3. `merchant_order.completed_at` 非空（手动确认与 A7 自动确认都会写入）。
4. 该明细不存在 `return_request.status IN ('PENDING','APPROVED')`。
5. 该明细 + `BUYER_TO_SELLER` 尚无评价。
6. `rating` 为 1–5 整数；`content` 去空格后 ≤1000 字，可空。

写入：`reviewer_id = 当前用户`，`reviewee_id = merchant.user_id`，`review_type = 'BUYER_TO_SELLER'`。

拒绝语义：
- 非本人订单：`403 无权评价其他买家的订单`
- 未完成：`400 订单尚未完成收货，暂不能评价`
- 退货待审核：`400 该订单商品退货审核中，暂不能评价`
- 已退款：`400 该订单商品已退款，不能评价`
- 重复：`400 该订单商品已评价，请勿重复评价`

### 3.2 商家评价买家 `MERCHANT_TO_BUYER`

允许条件（全部满足）：

1. 当前登录用户对应 `merchant.audit_status = 'APPROVED'` 的商家。
2. `merchant_order.merchant_id = 当前商家.id`（只能评价自己实际交易过的订单）。
3. `merchant_order.status = 'COMPLETED'` 且 `completed_at` 非空。
4. 该明细不存在 `PENDING/APPROVED` 退货。
5. 该明细 + `MERCHANT_TO_BUYER` 尚无评价。
6. 评分/内容校验同 3.1。

写入：`reviewer_id = 当前商家用户`，`reviewee_id = orders.user_id`，`review_type = 'MERCHANT_TO_BUYER'`。

拒绝语义：
- 非本店订单：`403 无权评价其他商家的订单`
- 其余同 3.1。

### 3.3 与 A5 退货、A7 自动确认的关系（明确口径）

| 交易状态 | 能否评价 | 说明 |
|---|---|---|
| 已申请退货、待审核（PENDING） | 否 | 交易存在争议，审核结束前不评价 |
| 退货已通过/已退款（APPROVED / 子订单 REFUNDED） | 否 | 交易已撤销 |
| 已完成、未退款 | 是 | 手动确认收货的正常路径 |
| A7 自动确认收货（COMPLETED + completed_at） | 是 | 与手动确认状态完全一致 |
| 退货被拒绝（REJECTED） | 是 | 交易恢复为有效已完成 |
| 已评价后发生退款 | 允许已存在记录，但统计中判为**无效评价** | 保留历史，不删除、不改写 |

前端展示与后端校验均以子订单状态和退货记录为准，不绕过订单状态。

---

## 4. 统计口径（实现口径，阈值待项目经理确认）

**星级、好评率、满意度是三个不同指标，页面分开展示。**

设评价集合为 `R`，其对应订单明细不存在 `APPROVED` 退货时记为“有效”。

| 指标 | 公式 | 说明 |
|---|---|---|
| 评价数量 `reviewCount` | `COUNT(*)` | 该范围全部评价记录数 |
| 有效评价数量 `validReviewCount` | `COUNT(有效评价)` | 排除对应明细已退款通过的评价 |
| 星级均值 `averageRating` | `AVG(rating)`（有效评价），保留 2 位 | 展示为 x.xx / 5 |
| 好评数 `positiveCount` | `COUNT(rating >= 4)`（有效评价） | 阈值 4 为**建议值，待项目经理确认** |
| 商品/商家好评率 `positiveRate` | `positiveCount / validReviewCount × 100%`，保留 2 位 | 无有效评价时为 0.00 |
| 商家满意度 `satisfactionRate` | 与商家收到的 `BUYER_TO_SELLER` 好评率同口径 | 商家页展示；不等于星级均值 |
| 买家好评率 `buyerPositiveRate` | 商家对买家的 `MERCHANT_TO_BUYER` 有效评价中 `rating >= 4` 的比例 | 个人页展示 |

所有统计实时 SQL 计算，不写 `merchant` 表；避免 A8 未定规则被提前固化。

---

## 5. 后端实现

### 5.1 新增文件

| 文件 | 职责 |
|---|---|
| `entity/Review.java` | 映射 `review` 表 |
| `mapper/ReviewMapper.java` | 分页联表查询、统计、待评价任务查询 |
| `dto/ReviewCreateRequest.java` | `orderItemId @NotNull`、`rating @NotNull @Min(1) @Max(5)`、`content @Size(max=1000)` |
| `dto/ReviewView.java` | 展示字段 + `valid` 标记 |
| `dto/ReviewSummary.java` | `reviewCount / validReviewCount / averageRating / positiveCount / positiveRate` |
| `dto/ReviewPageResponse.java` | `list / total / page / size / totalPages / summary` |
| `dto/MerchantReviewTask.java` | 商家待评价买家任务 |
| `dto/ReviewStatRow.java` | Mapper 统计中间行 |
| `service/ReviewService.java` | 规则校验、创建、分页、统计 |
| `controller/ReviewController.java` | `/reviews/**` |
| `controller/AdminReviewController.java` | `/admin/reviews` |

### 5.2 接口契约

| 方法 | 路径 | 鉴权 | 说明 |
|---|---|---|---|
| POST | `/reviews/buyer` | 登录用户 | 买家评价商家，body `{orderItemId, rating, content}` |
| POST | `/reviews/merchant` | 登录商家 | 商家评价买家 |
| GET | `/reviews/product/{productId}?page&size` | 公开 | 商品评价分页 + 商品/商家摘要 |
| GET | `/reviews/merchant/{merchantId}?page&size` | 公开 | 商家评价分页 + 满意度摘要 |
| GET | `/reviews/merchant/{merchantId}/summary` | 公开 | 商家满意度摘要 |
| GET | `/reviews/me/received?page&size` | 登录用户 | 我收到的评价 + 好评率摘要 |
| GET | `/reviews/order/{orderId}?page&size` | 订单参与方 | 某订单下评价，用于“是否已评价”状态 |
| GET | `/reviews/merchant/reviewable?page&size` | 登录商家 | 待我评价的买家任务分页 |
| GET | `/admin/reviews?page&size&reviewType&merchantId&userId&valid` | 管理员 | 评价记录查询 |

分页参数统一：`page >= 1`，`1 <= size <= 50`，默认 1/10。

### 5.3 关键 SQL 口径

“有效评价”统一使用：

```sql
NOT EXISTS (
  SELECT 1 FROM return_request rr
  WHERE rr.order_item_id = r.order_item_id AND rr.status = 'APPROVED'
)
```

列表联表：`review r → order_item oi → merchant_order mo → merchant m → sys_user ru/eu`，返回商品名、店铺名、评价人/被评价人用户名、`valid`。  
排序：`r.created_at DESC, r.id DESC`。

### 5.4 安全

- 所有写接口从 `Authorization` 解析当前用户，忽略请求中的任何 `reviewerId/revieweeId/merchantId`。
- 买家归属校验 `orders.user_id`；商家归属校验 `merchant_order.merchant_id`。
- 管理员接口使用 `AdminService.requireAdmin`。
- 所有分页接口在 SQL 层 `LIMIT`，禁止一次性返回全量。

### 5.5 明确不修改的类

`ReturnService`、`MerchantOrderService`、`SettlementService`、`WalletService`、`AdminService` 的既有方法、`MerchantService` 的等级/费率逻辑，均不改动。

---

## 6. 前端实现

| 文件 | 变更 |
|---|---|
| `src/api/review.js` | 新增 9 个接口封装 |
| `src/views/ProductDetailView.vue` | 增加“商家信息 + 满意度”“商品评价”分页列表，链接到商家评价页 |
| `src/views/OrderDetailView.vue` | 每个商品行增加“评价”按钮/已评价标签；评价弹窗（1–5 星 + 内容）；按子订单完成状态与退货状态控制入口 |
| `src/views/merchant/MerchantReviewsView.vue` | 新增商家评价工作台：待评价买家分页任务 + 收到的评价分页 + 满意度摘要 |
| `src/views/MerchantReviewsView.vue`（公开） | 新增商家公开评价页 `/merchants/:id`：店铺摘要 + 评价分页 |
| `src/views/ProfileView.vue` | 增加“我收到的评价”分页列表 + 好评率/星级摘要 |
| `src/views/admin/AdminReviewsView.vue` | 新增管理员评价查询页（类型/商家/用户/有效性筛选 + 分页） |
| `src/router/index.js` | 新增 `/merchants/:id`（公开）、`/merchant/reviews`（USER）、`/admin/reviews`（ADMIN） |
| `src/views/merchant/MerchantOrdersView.vue` | 顶部增加“买家评价”入口链接（不改原有订单/退货逻辑） |

前端全部使用 `el-pagination` / `el-rate` / `el-dialog`，沿用现有页面的 topbar、`el-card`、错误与空态模式。

---

## 7. 测试规格

文件：`src/test/java/com/campus/backend/ReviewTest.java`  
注解：`@SpringBootTest @ActiveProfiles("test") @Import(TestDatabaseGuardConfig.class)`  
前置：`TestDatabaseGuard.verify(dataSource)` + 断言 `SELECT DATABASE() = 'campus_second_hand_test'`  
数据前缀：`A9_`，`@AfterEach` 按 FK 顺序清理：`review → return_request → order_item → merchant_order → orders → product → merchant → sys_user`。

| # | 用例 | 断言 |
|---|---|---|
| 1 | 买家正常评价 | 记录 reviewer/reviewee/type/rating/content 正确 |
| 2 | 商家正常评价买家 | `MERCHANT_TO_BUYER`，reviewee = 买家 |
| 3 | 非订单买家评价 | 抛异常，无记录 |
| 4 | 非订单商家评价 | 抛异常，无记录 |
| 5 | 未完成订单评价 | PAID 子订单被拒绝 |
| 6 | 重复评价 | 第二次被拒绝，仅 1 条 |
| 7 | 退货规则 | PENDING/APPROVED 拒绝；REJECTED 允许；已完成未退款允许 |
| 8 | 自动确认订单 | `COMPLETED + completed_at` 可评价 |
| 9 | 分页 | 3 条数据 size=2，第一页 2 条、第二页 1 条，total=3 |
| 10 | 统计 | 5/4/3/2 星 → 满意度 50.00%、均值 3.50；含已退款评价时 validReviewCount 排除 |

执行命令（仅指定测试类，不跑全量）：

```powershell
cd d:\kaifa\backend\campus-backend
.\mvnw.cmd -Dtest=ReviewTest test
```

---

## 8. 验收与回滚

### 8.1 构建

```powershell
cd d:\kaifa\backend\campus-backend
.\mvnw.cmd -q -DskipTests compile

cd d:\kaifa\frontend
npm run build
```

### 8.2 回滚

- 代码回滚：移除新增评价类与路由/页面即可，不影响既有交易表。
- 数据库回滚（仅在批准执行迁移后需要）：

```sql
ALTER TABLE review DROP INDEX uk_review_order_item_type;
ALTER TABLE review DROP INDEX idx_review_type_reviewee_created;
```

- 评价数据如需清理，按 `review_type` + `order_item_id` 范围人工确认后删除，不做自动清理脚本。

### 8.3 明确待项目经理确认

1. 好评阈值 `rating >= 4` 是否最终采用。
2. 商家满意度是否就等于“好评率”，还是需要加权（如 5 星权重）。
3. 退款后已有评价是否要在前端标注“退款交易”还是直接隐藏。
4. 商家评价买家的入口是否允许在确认收货后立即评价（本 Spec 允许）。

在确认前，本 Spec 的建议值仅用于实现和展示，不写入任何业务规则配置或商家等级数据。
