# A9 评价系统 — 任务清单（tasks）

前置：spec.md 已获项目经理批准；未批准前不写业务代码、不执行 DDL、不跑测试。

## T1 数据库迁移脚本（只提交，不执行）

- [x] 新建 `backend/campus-backend/sql/s3-batch4-a9-review-unique.sql`
- [x] 内容：重复数据检查 → `uk_review_order_item_type` → `idx_review_type_reviewee_created` → `SHOW INDEX` 验证 → 注释回滚
- [x] 汇报中说明：开发库、测试库均未执行；执行前必须重复检查返回 0 行

验证：仅人工阅读脚本，不连接数据库执行。

## T2 后端实体与 DTO

- [x] `entity/Review.java`（MyBatis-Plus，映射 review 全字段）
- [x] `dto/ReviewCreateRequest.java`（orderItemId、rating 1–5、content ≤1000）
- [x] `dto/ReviewView.java`（id、orderItemId、productId/productName、merchantOrderId、merchantId/shopName、reviewer/reviewee 名称、reviewType、rating、content、createdAt、valid）
- [x] `dto/ReviewSummary.java`（reviewCount、validReviewCount、averageRating、positiveCount、positiveRate）
- [x] `dto/ReviewPageResponse.java`（list、total、page、size、totalPages、summary）
- [x] `dto/MerchantReviewTask.java`（orderItemId、orderId/orderNo、merchantOrderId/subOrderNo、productId/productName、buyerId/buyerName、completedAt、reviewed、reviewId、rating、content、reviewable、blockedReason）
- [x] `dto/ReviewStatRow.java`（totalCount、validCount、positiveCount、ratingSum/avg）

## T3 ReviewMapper

- [x] 分页列表：商品评价、商家评价、收到的评价、订单评价、管理员评价（统一 `LIMIT #{offset}, #{size}`，`ORDER BY created_at DESC, id DESC`）
- [x] 计数：与列表同条件
- [x] 统计：商家、商品、用户收到（按 `review_type`）
- [x] 有效口径：`NOT EXISTS (SELECT 1 FROM return_request rr WHERE rr.order_item_id = r.order_item_id AND rr.status='APPROVED')`
- [x] 商家待评价任务：`order_item → merchant_order → orders → sys_user`，LEFT JOIN review，按商家、COMPLETED、无 PENDING/APPROVED 退货分页
- [x] 管理员筛选：`reviewType / merchantId / userId / valid` 动态条件

## T4 ReviewService

- [x] `createBuyerReview(authorization, request)`
- [x] `createMerchantReview(authorization, request)`
- [x] 校验顺序：登录 → 参数 → 明细/子订单/主订单/商家存在 → 归属 → COMPLETED + completed_at → 退货 PENDING/APPROVED → 重复 → 插入（捕获 DuplicateKeyException）
- [x] `getProductReviews` / `getMerchantReviews` / `getMerchantSummary`
- [x] `getReceivedReviews` / `getOrderReviews` / `getMerchantReviewableTasks`
- [x] `getAdminReviews`
- [x] 分页校验：page ≥ 1，1 ≤ size ≤ 50，默认 1/10
- [x] 统计公式按 spec 第 4 节；不写 merchant 表

## T5 Controller

- [x] `controller/ReviewController.java`：9 个接口（含 `/admin/reviews` 不放在此类）
- [x] `controller/AdminReviewController.java`：`GET /admin/reviews`，`AdminService.requireAdmin`
- [x] 统一响应 `{success,message,data}`；业务异常交给现有 `GlobalExceptionHandler`
- [x] 所有写接口只从 `Authorization` 取当前用户

## T6 后端编译

- [x] `cd d:\kaifa\backend\campus-backend`
- [x] `.\mvnw.cmd -q -DskipTests compile`
- [x] 记录编译结果

## T7 前端 API 与页面

- [x] `src/api/review.js`：9 个封装
- [x] `ProductDetailView.vue`：商家信息 + 满意度 + 商品评价分页 + 商家评价页链接
- [x] `OrderDetailView.vue`：商品行评价入口、已评价标签、评价弹窗；按子订单 COMPLETED / 退货状态控制
- [x] `MerchantReviewsView.vue`（商家端，路径 `/merchant/reviews`）：待评价买家分页 + 收到评价分页 + 满意度摘要
- [x] `MerchantReviewsView.vue`（公开端，路径 `/merchants/:id`）：店铺摘要 + 评价分页
- [x] `ProfileView.vue`：我收到的评价分页 + 好评率/星级摘要
- [x] `AdminReviewsView.vue`：筛选 + 分页表格
- [x] `router/index.js`：新增 3 条路由与角色守卫
- [x] `MerchantOrdersView.vue`：顶部“买家评价”链接
- [x] 全部列表使用 `el-pagination`，不一次性渲染全量

## T8 前端构建

- [x] `cd d:\kaifa\frontend`
- [x] `npm run build`
- [x] 记录构建结果

## T9 定向测试

- [x] `src/test/java/com/campus/backend/ReviewTest.java`
- [x] `@SpringBootTest @ActiveProfiles("test") @Import(TestDatabaseGuardConfig.class)`
- [x] `@BeforeEach`：`TestDatabaseGuard.verify` + `SELECT DATABASE()='campus_second_hand_test'`
- [x] 前缀 `A9_`，`@AfterEach` 按 FK 顺序清理
- [x] 覆盖 spec 第 7 节 10 个用例
- [x] 执行：`.\mvnw.cmd -Dtest=ReviewTest test`
- [x] 只运行该类，不执行全量测试

## T10 汇报并停止

- [x] 业务功能清单
- [x] 修改/新增文件清单
- [x] 数据库变更与迁移脚本位置、执行状态（未执行）
- [x] 前后端构建结果
- [x] 定向测试命令与结果、实际数据库名
- [x] 统计公式
- [x] 与 A5 退货、A7 自动确认兼容说明
- [x] 未完成/待确认事项
- [x] 停止，等待项目经理验收
