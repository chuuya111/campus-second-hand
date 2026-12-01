# S3 必选功能补齐任务清单（tasks）

> 依据：`spec.md` 核查结论
> 原则：先补 P0 验收硬缺口，再补 P1 交易/资金，最后 P2 展示；每项完成必须附可复现验证证据，禁止用 Mock 冒充真实联调，禁止在开发库直接改数据。

## 阶段 0：变更前护栏（已完成）
- [x] T0-1 新增 `sql/s3-feature-migration.sql`（只新增列/索引）；已应用到开发库与测试库。
- [x] T0-2 记录开发库基线：用户=5、商家=2、订单=3、钱包合计 898.10（批次 1 验证时）。
- [x] T0-3 “已出售/尺寸/使用说明”口径未定，本轮不开发。

## 阶段 1：P0（验收阻断）

### T1 注册图片验证码（A1）— 已完成
- `CaptchaService`、`CaptchaController`、`RegisterRequest` 验证码字段、`UserService.register` 后端校验、`RegisterView.vue` 验证码控件。
- 验证：`CaptchaServiceTest`、`RegisterCaptchaGuardTest` 通过。

### T2 用户资料字段（A2）— 已完成
- `sys_user` 增 `city/gender/bank_account`；DTO/表单/个人中心；16 位数字校验。
- 验证：`ProfileValidationTest` 通过。

### T3 商家资料与真实上传（A4）— 已完成
- `merchant` 增 `real_name/gender/phone/bank_account`；`POST /files/upload`（2MB、类型白名单、随机文件名）；商家申请页上传组件。
- 验证：`FileUploadServiceTest` 通过；前端构建通过。

### T4 管理员用户管理（A8）— 已完成
- `PUT/DELETE /admin/users/{id}`；`AdminUsersView.vue` 全量列表+编辑/删除；引用数据拒绝删除。
- 验证：`AdminUserManagementTest` 通过。

### T5 退货 24h + 商家审核（C4/C5/C6）— 已完成（批次 2）
- [x] 已定稿方案见 `spec.md` 第十节 10.3；处理单位为 order_item，24h 起点为 `merchant_order.completed_at`。
- [x] 新增：`ReturnRequest` Entity/Mapper、`ReturnService`、`ReturnController`；`POST /returns`、`PUT /returns/{id}/audit`、`GET /returns/my`、`GET /returns/merchant`。
- [x] 退款冲正：商家钱包扣 `seller_amount` → 平台 +该金额 → 平台扣 `order_item.amount` → 买家钱包 +该金额；不修改历史结算记录。
- [x] 防护：主订单/子订单行锁、退货行锁、条件状态更新、`wallet_record.business_no` 唯一索引。
- [x] 前端：`OrderDetailView` 申请入口、`ReturnsView` 买家列表、`MerchantOrdersView` 退货审核页签。
- [x] 验证：`ReturnServiceTest` 12 个用例通过（24h、越权、重复、重复退款、余额不足回滚）。

### T6 管理员指定用户充值（C8）— 已完成（批次 2）
- [x] 已定稿方案见 `spec.md` 第十节 10.2。
- [x] 删除 `POST /wallet/recharge` 与 `WalletService.recharge`；新增 `POST /admin/wallet/recharge`（`WalletService.adminRecharge`）。
- [x] 幂等：`wallet_record.business_no = "ADMIN-RECHARGE-" + requestNo`，唯一索引兜底；钱包行锁 + 单事务。
- [x] 前端：`AdminUsersView` 充值按钮与弹窗，仅管理员使用；普通用户无入口且后端 403。
- [x] 验证：`AdminWalletRechargeTest` 9 个用例通过（普通用户拒绝、管理员成功、重复请求、非法金额/目标、旧接口不可用）。

### T7 7 天自动确认（C12）
- 新增：`@EnableScheduling` + `AutoConfirmScheduler`（按 `paid_at < now-7d` 的 PAID 子订单分批处理，逐单复用 `MerchantOrderService.confirmReceipt` 核心逻辑；幂等、日志、异常不中断批次）。
- 验证：构造超期数据→自动 COMPLETED 并结算；未超期不动；重复执行不重复结算；失败单可追踪。

### T8 五级费率与管理员设级（D2/D3）
- 新增：`MerchantLevelPolicy`（1:0.0010、2:0.0020、3:0.0050、4:0.0075、5:0.0100）；`PUT /admin/merchants/{id}/level`。
- 修改：`SettlementService` 以等级策略校验/推导 `fee_rate`；管理员商家页增加设级；输出 `fee_rate=0.0500` 历史数据核对报告（待批后迁移）。
- 验证：100 元订单五级手续费分别为 0.10/0.20/0.50/0.75/1.00；等级与费率不一致时按策略拒绝；`SettlementServiceTest` 回归。

### T9 评价体系（B6/B7/D5/D6）
- 新增：`Review` Entity/Mapper/Service/Controller；`POST /reviews`（买家→商家，订单项+已完成+一次性+五星+文字+服务态度）、`POST /reviews/merchant-to-buyer`（商家→买家）。
- 规则：`review_type` 区分方向；评价后重算 `merchant.satisfaction_rate` 与商品好评率；禁止自评/跨单评价。
- 前端：订单详情评价入口、商品详情评价列表、商家订单评价买家入口。
- 验证：重复/未完成/越权拒绝；好评率计算与展示一致。

## 阶段 2：P1（核心交易/资金）

### T10 积分累计与抵扣（C9/C10）
- 修改：`OrderService.payOrder` 支付成功后按实付金额 `floor` 累计积分并写 `points_record`；新增抵扣参数（100 积分=1 元），在扣款前校验可用积分并同事务扣减；禁止负数与重复累计。
- 前端：支付弹窗显示可用积分与抵扣额。
- 验证：12.30 元→12 积分；200 积分抵 2 元；积分不足/并发抵扣/支付失败回滚。

### T11 商品字段与取价（B4）
- 迁移：`product` 增 `original_price`、`discount_price`、`size`；保留 `price` 作为成交价或明确迁移策略。
- 修改：DTO/表单/详情/下单计价（统一取 `discount_price`，为空回退 `price`）。
- 验证：字段回显；下单金额与详情一致；非法价格拒绝。

### T12 店铺维度展示（B2）
- 新增：`GET /shops/{merchantId}` + 商品列表返回 `shopName/merchantId`；前端商品卡片显示店铺、店铺页。
- 验证：跨商家列表可识别店铺；店铺页仅该商家商品。

### T13 钱包前端（C7）
- 新增：`api/wallet.js`、钱包页（余额、流水、分页）；不新增资金逻辑。
- 验证：与 `wallet/wallet_record` 数据一致；分页与权限正确。

### T14 动态调级（D4）
- 新增：定时任务按“满意度 + 近 N 天交易额”计算等级；阈值先写入 `spec.md` 并经确认。
- 验证：构造数据→等级变化；调级后新结算使用新费率；历史结算记录不受影响。

## 阶段 3：P2（展示/配套）

### T15 排序能力（E3-E6）
- 后端增 `sales_desc`、`rating_desc`（聚合 review 或冗余好评率）；前端 HomeView 增排序下拉并保留筛选/分页。
- 验证：三种排序顺序正确、分页稳定。

### T16 已出售/已下架浏览（B8）
- 按确认口径新增状态或列表接口，买家可切换；不得复用软删除表示“已售出”。
- 验证：状态切换、权限、分页正确。

### T17 审核流水（A7）
- `AdminService.auditUser` 写 `user_audit`（审核人、时间、备注）；管理端可查看。
- 验证：审核一次生成一条；重复审核不生成。

## 阶段 4：回归与验收
- [ ] T18 执行 `spec.md` 第八节 A-E 全部用例，逐条记录请求/响应/数据库前后快照。
- [ ] T19 资金回归：`OrderPaymentSafetyTest`、`SettlementServiceTest`、`SoftDeletedProductHistoryTest`（串行，仅测试库）。
- [ ] T20 输出最终验收报告：已通过/未通过/证据路径；未通过项不得标记完成。

## 阶段 5：S3 迁移脚本准备（待 PM 批准执行）

### T21 迁移脚本幂等性与结构校验修订 — 已完成（未执行）
- A5 `s3-batch2-a5-return-order-item-unique.sql`：唯一索引存在性按“单列 + 唯一 + `order_item_id`”校验；同名结构不符时 `SIGNAL` 中止；重复数据门禁。
- A9 `s3-batch4-a9-review-unique.sql`：两个索引分别校验、分别创建；重复评价门禁；结构不符时中止；支持部分成功后重跑。
- A8-1 `s3-batch4-a8-merchant-level-history.sql`：保持基础结构，明确必须继续执行 A8-2。
- A8-2 `s3-batch5-a8-merchant-level-evaluation.sql`：`change_type` / `evaluation_period` 按存在性补列；`operator_id` 仅在 `is_nullable='NO'` 时改为可空；评估表 `(merchant_id, period)` 唯一约束。
- `schema.sql`：补充 A9 两个索引、A8-1 最终历史表、A8-2 评估表；A5 唯一索引原本已存在。
- 只读核查（2026-11-25）：开发库 `campus_second_hand`（MySQL 8.0.45）中 `return_request`、`review` 存在但目标索引缺失；`merchant_level_history`、`merchant_level_evaluation` 不存在；两表数据均为 0 行；无残留 `__a*` 临时过程。

### T22 开发库执行迁移 — 已完成（2026-11-25）
- [x] 按 A5 → A9 → A8-1 → A8-2 顺序执行成功；备份与日志：`d:\kaifa\backups\a5-a9-migration-20261125\`。
- [x] A5 唯一索引、A9 两个索引、A8 两表结构均已验证；无临时过程残留；业务数据行数与钱包余额迁移前后一致。

### T23 执行后验证 — 已完成
- [x] 结构验证通过：`uk_return_order_item`、`uk_review_order_item_type`、`idx_review_type_reviewee_created`、`uk_eval_merchant_period` 均存在且结构正确；`operator_id` 可空，`change_type` / `evaluation_period` 已补齐。
- [x] 定向回归 73/73 通过：MerchantLevelEvaluationTest 22、MerchantLevelTest 12、ReturnServiceTest 16、ReviewTest 10、AutoConfirmTest 9、AutoConfirmSchedulerTest 4。

## 阶段 6：老师必选功能差距盘点（只读检查完成，未开发）

### 盘点结论（2026-11-25，未修改代码/数据）
- 已实现 27 项、部分实现 6 项、未实现 10 项、待验证 1 项（共 44 项）。
- 未实现：商品原价/折扣价、商品尺寸、店铺商品列表、积分累计/抵扣/一致性/防重、销量排序、好评率排序、排序选择入口。
- 部分实现：登录验证码、店铺信息展示、已售/下架浏览入口、钱包余额与流水前端展示、价格排序前端入口、积分持久化（仅 `points_record` 表）。
- 待验证：管理员审核商家（代码完整，缺少针对性自动化用例）。

### 建议后续开发批次（待 PM 批准，尚未开始）
- [ ] 批次 1：商品原价/折扣价/尺寸字段与展示、校验、迁移脚本。
- [ ] 批次 2：搜索排序（销量、好评率、价格 UI）。
- [ ] 批次 3：店铺主页与店铺商品列表。
- [ ] 批次 4：钱包余额/流水页面。
- [ ] 批次 5：积分体系（累计、抵扣、持久化、防重、前端）。
- [ ] 批次 6：登录验证码、已售/下架浏览入口、商家审核测试补齐。

## 阶段 7：商品原价、折扣价与尺寸字段扩展（2026-11-25）

### T24 数据库迁移脚本（已提交，开发库未执行）
- [x] 新增 `backend/campus-backend/sql/s7-product-original-price-size.sql`：`product.original_price decimal(10,2) NULL`、`product.size varchar(100) NULL`。
- [x] 脚本幂等：按 `information_schema.columns` 判断列是否存在，已存在且类型正确则跳过；同名类型不符时 `SIGNAL` 中止。
- [x] 脚本包含数据库名称校验（仅 `campus_second_hand` / `campus_second_hand_test`）、执行前字段快照、执行后列结构与旧数据 NULL 统计。
- [x] 不包含任何业务数据 UPDATE / DELETE，不回填原价或尺寸。
- [x] 同步 `schema.sql`：`product` 表新增上述两列。
- [x] 开发库 `campus_second_hand` 迁移：PM 静态复核批准后，于 2026-11-25 16:30:42 执行完成，43 条语句全部成功，耗时 149 ms；备份与日志：`d:\kaifa\backups\s7-product-fields-20261125\`。
- [ ] 开发库执行后验收：等待 PM 验收；验收前不标记本阶段整体完成。
- [x] 测试库 `campus_second_hand_test`：已执行同一脚本以支撑自动化测试（仅新增两列，无业务数据变更）。

### T25 后端实现 — 已完成
- [x] `Product` 实体新增 `originalPrice`、`size`；`ProductCreateRequest` 新增对应字段与 getter/setter。
- [x] `ProductService` 校验：`price` 必须大于 0；`originalPrice` 为空时兼容旧数据，非空时不得小于 `price`；两者最多两位小数且不超过 `99999999.99`。
- [x] `size` 去首尾空白，空白按 null 保存，超过 100 字符拒绝。
- [x] 商品新增、编辑写入原价与尺寸；编辑时显式写入，支持清空原价/尺寸。
- [x] 下单、购物车、订单金额快照、结算与退款逻辑未改动，仍只使用 `price`。

### T26 前端实现 — 已完成
- [x] 发布/编辑表单新增“商品原价”“商品尺寸”，含前后端一致校验与编辑回显。
- [x] 首页商品卡片：`originalPrice > price` 时展示原价删除线与销售价，否则只展示销售价。
- [x] 商品详情页展示原价与尺寸，尺寸为空显示“未填写”。
- [x] 旧商品原价/尺寸为 null 时页面正常显示。

### T27 测试与构建 — 已完成
- [x] 新增 `ProductPriceSizeTest` 10 项用例，全部通过（原价大于/等于/小于售价、价格非法、金额精度、尺寸为空/超长、编辑保存、旧数据展示、下单金额取 `price`）。
- [x] 商品模块定向回归 115/115 通过：AdminPendingProductImageTest 7、CartMissingProductTest 1、CartOrderSoftDeleteTest 12、ProductAuditConcurrencyTest 9、ProductAuditRollbackTest 1、ProductExceptionHandlingTest 18、ProductImageBatchQueryTest 8、ProductPaginationTest 17、ProductPriceSizeTest 10、ProductSoftDeleteTest 10、ProductValidationTest 15、SoftDeletedProductHistoryTest 7。
- [x] 前端 `npm run build` 成功（vite 7.3.8，1747 modules，仅既有 chunk 体积告警）。
- [x] 测试库环境说明：`ProductPaginationTest` 依赖至少两个分类，测试库原有 1 个；临时插入 `S7_REGRESSION_CATEGORY` 完成回归后已删除，恢复原状。

### T28 迁移 SQL 静态复核材料 — 等待 PM 静态复核
- [x] 已提交 `s7-product-original-price-size.sql` 完整 SQL，以及执行方式、会话依赖、白名单/表/字段/类型校验、重复执行保护、业务数据修改说明、执行后验证 SQL、异常中断重跑安全性说明。
- [x] 开发库 `campus_second_hand` 已在 PM 批准后执行迁移，执行前完成结构与数据备份，执行后验证通过。
- [ ] 等待 PM 执行后验收；验收前不标记迁移验收完成。
- [x] 静态复核补充任务本身未修改 Java、前端、配置文件与 Git；迁移执行未产生业务 DML。

## 阶段 8：商品搜索与排序（2026-11-25）

> 状态口径：代码完成 ≠ 测试通过 ≠ HTTP 验证 ≠ 浏览器验证 ≠ PM 验收。以下逐项标注。

### T29 商品名称跨商家搜索完善 — 代码完成 / 自动化测试通过 / HTTP 验证通过 / 浏览器端到端验证通过 / PM 验收通过（未）
- [x] 复核 `GET /products`：`keyword` 条件仅作用于 `product.name`，未附加 `merchant_id` 限制，本身即跨商家；复用 `buildOnSaleWrapper`（`status='ON_SALE' AND deleted=0`），既有实现无缺口，未重复开发。
- [x] 关键词 `trim()` 后为空则忽略名称条件，保持原列表行为；有关键词时 `LIKE %kw%`。
- [x] 测试覆盖：跨商家命中、首尾空格关键词、空关键词、纯空格关键词、PENDING/OFF_SALE/deleted 商品不进入搜索结果、搜索结果分页。
- [x] HTTP 验证：`keyword` 空值与带空格关键词均返回 200，结果与不加关键词一致。

### T30 价格排序 — 代码完成 / 自动化测试通过 / HTTP 验证通过 / 浏览器端到端验证通过 / PM 验收通过（未）
- [x] `price_asc` → `product.price ASC, product.id DESC`；`price_desc` → `product.price DESC, product.id DESC`。
- [x] 排序仅使用 `price`，未使用 `original_price`；下单/支付金额逻辑未改动。
- [x] HTTP 验证：`price_asc` 首条 9.90（id 5242），`price_desc` 首条 899.00（id 1）。
- [x] 浏览器验证：选“价格从高到低”899 在前，选“价格从低到高”9.90 在前。

### T31 销量排序 — 代码完成 / 自动化测试通过 / HTTP 验证通过 / 浏览器端到端验证通过 / PM 验收通过（未）
- [x] `sales_desc` → `product.sales DESC, product.id DESC`，使用真实 `sales` 字段，无模拟数据。
- [x] 测试覆盖：销量降序、同销量按 `id DESC`。
- [x] HTTP 验证：`sales_desc` 返回 200 且按销量降序。
- [x] 浏览器验证：选“销量从高到低”后销量 1 的商品排在销量 0 之前。

### T32 好评率排序 — 代码完成 / 自动化测试通过 / HTTP 验证通过 / 浏览器端到端验证通过 / PM 验收通过（未）
- [x] `rating_desc`：`BUYER_TO_SELLER` 商品评价中 `rating >= 4` 占比，有效评价口径直接复用 `ReviewMapper.VALID_CONDITION`（排除对应订单明细存在 `APPROVED` 退货的评价），未复制第二套口径。
- [x] 使用相关标量子查询作为 `ORDER BY` 表达式（不 JOIN 评价表）：同一商品不会因多条评价重复出现，也不产生逐商品查询（无 N+1）。
- [x] 无有效评价商品好评率按 0，排在有效评价且好评率 > 0 的商品之后。
- [x] 次级排序：好评率相同 → `sales DESC` → `id DESC`。
- [x] 测试覆盖：好评率降序、无评价商品靠后、同率按销量再按 id、APPROVED 退货评价被排除（并与 `/reviews/product/{id}` 的 `summary.validReviewCount/positiveCount` 交叉核对）、`PENDING` 退货仍计入有效评价。
- [x] 未修改、未删除任何历史评价数据。

### T33 排序白名单与分页稳定性 — 代码完成 / 自动化测试通过 / HTTP 验证通过 / PM 验收通过（未）
- [x] 白名单：`price_asc`、`price_desc`、`sales_desc`、`rating_desc`；`trim + toLowerCase` 后比对，其余值（含 `name_desc`、`default`、注入串）统一回退默认排序，从不拼接用户原始字符串。
- [x] 默认排序：`created_at DESC, id DESC`（新增 `id` 作为唯一次级排序）。
- [x] 排序在数据库层完成，`ORDER BY` 在 `LIMIT offset,size` 之前；`rating_desc` 的 `LIMIT` 与排序同一条 `wrapper.last(...)` 内拼接，偏移量与页大小均为服务端计算的整数。
- [x] 测试覆盖：四种排序 + 默认排序下多页正确、无重复无遗漏；非法参数回退默认且不报错。
- [x] HTTP 验证：`sort=illegal_sort`、注入串均返回 200 且结果等于默认排序。

### T34 前端排序交互 — 代码完成 / 浏览器端到端验证通过 / PM 验收通过（未）
- [x] 复用现有 `HomeView.vue` 买家商品列表，未新建页面；保留原搜索框与搜索行为。
- [x] 新增排序下拉（默认排序/价格从低到高/价格从高到低/销量从高到低/好评率从高到低），默认态显示“默认排序”。
- [x] 切换排序：`page = 1` 后重新请求后端；`keyword` 与 `sort` 作为独立参数同时下发，互不覆盖。
- [x] 搜索关键词变化同样重置到第 1 页。
- [x] 商品卡片、详情跳转、购物车入口、销量/评价展示与分页组件保持原样。

### T35 自动化测试、构建与验证 — 自动化测试通过 / HTTP 验证通过 / 浏览器端到端验证通过 / PM 验收通过（未）
- [x] 新增 `ProductSearchSortTest` 11 项用例，全部通过（跨商家搜索、trim/空/纯空格、价格升/降序、销量降序、好评率降序、无评价最后、退货排除、同率稳定排序、多排序分页、非法参数、可见性）。
- [x] 商品 + 评价回归 136/136 通过：AdminPendingProductImageTest 7、CartMissingProductTest 1、CartOrderSoftDeleteTest 12、ProductAuditConcurrencyTest 9、ProductAuditRollbackTest 1、ProductExceptionHandlingTest 18、ProductImageBatchQueryTest 8、ProductPaginationTest 17、ProductPriceSizeTest 10、ProductSearchSortTest 11、ProductSoftDeleteTest 10、ProductValidationTest 15、ReviewTest 10、SoftDeletedProductHistoryTest 7。
- [x] 测试使用 `campus_second_hand_test`（`@ActiveProfiles("test")` + `TestDatabaseGuardConfig`）；`ProductPaginationTest` 依赖 ≥2 个分类，临时插入 `S8_REGRESSION_CATEGORY`（id=10）完成回归后已删除，测试库恢复原状。
- [x] 前端 `npm run build` 成功（vite 7.3.8，21.37s，仅既有 chunk 体积告警）。
- [x] HTTP 验证（真实后端 8080 + 开发库只读查询）：default / price_asc / price_desc / sales_desc / rating_desc / 非法排序 / 空关键词全部 200，价格升降序首条符合预期，非法排序结果与默认一致。
- [x] 浏览器验证（真实前后端，浏览器自动化）：排序控件存在；价格高→低 899 在前、低→高 9.90 在前；默认态显示“默认排序”；选“销量从高到低”后列表重排且分页显示“共 2 条”。
- [x] 本阶段未新增迁移脚本、未新增索引、未修改表结构；开发库与测试库业务数据无变更（测试库仅临时分类已删除）。
- [x] 未执行任何 Git 写操作。

## 阶段 9：店铺主页、店铺评价与店铺商品列表（2026-11-25）

> 状态口径：代码完成 ≠ 自动化测试通过 ≠ HTTP 验证通过 ≠ 浏览器端到端验证通过 ≠ PM 验收通过。以下逐项标注，PM 验收通过一律由 PM 填写。
> 复用约束：A8 等级只读展示；A9 评价统计与 `VALID_CONDITION` 原样复用；费率不对买家公开；不新增 DDL、不改表结构。

### T36 店铺主页信息接口与页面 — 代码完成 / 自动化测试通过 / HTTP 验证通过 / 浏览器端到端验证通过 / PM 验收通过（未）
- [x] `GET /shops/{merchantId}`：公开资料（店铺名、简介、等级）+ A9 统计（好评率/满意度/平均星级/评价数）+ 在售商品数。
- [x] 仅 `audit_status='APPROVED'` 可展示，其余与不存在统一 404「店铺不存在或暂未开放」。
- [x] 响应 DTO 不含 `fee_rate`、真实姓名、手机号、银行账号、证件图片、userId。

### T37 店铺公开评价列表 — 代码完成 / 自动化测试通过 / HTTP 验证通过 / 浏览器端到端验证通过 / PM 验收通过（未）
- [x] `GET /shops/{merchantId}/reviews` 只读取 `BUYER_TO_SELLER` 且 `merchant_order.merchant_id` 归属的记录。
- [x] 不混入商品维度之外的记录，`MERCHANT_TO_BUYER`（商家评价买家）绝不公开。
- [x] 评价人脱敏展示；关联商品名来自 SQL 快照，不产生 N+1。

### T38 店铺评价分页 — 代码完成 / 自动化测试通过 / HTTP 验证通过 / 浏览器端到端验证通过 / PM 验收通过（未）
- [x] 默认 10、最大 50；`page<1` 归一为 1；排序 `created_at DESC, id DESC`；空列表返回 total=0。
- [x] 不一次加载全部评价，分页在数据库层完成。

### T39 店铺在售商品列表 — 代码完成 / 自动化测试通过 / HTTP 验证通过 / 浏览器端到端验证通过 / PM 验收通过（未）
- [x] `GET /shops/{merchantId}/products` 仅返回本商家 `status='ON_SALE' AND deleted=0` 商品。
- [x] 待审核、审核未通过（非在售）、已下架、已删除商品不返回。
- [x] 商品卡片字段复用现有列表结构，不展示费率。

### T40 店铺商品分页 — 代码完成 / 自动化测试通过 / HTTP 验证通过 / 浏览器端到端验证通过 / PM 验收通过（未）
- [x] 默认 10、最大 50（超过按 50 处理）；`created_at DESC, id DESC`；merchantId 过滤在 SQL 层完成。

### T41 前端店铺主页与入口 — 代码完成 / HTTP 验证通过 / 浏览器端到端验证通过 / PM 验收通过（未）
- [x] 新增 `api/shop.js`、`views/ShopView.vue`，路由 `/shops/:id`；旧 `/merchants/:id` 重定向。
- [x] 三个区域独立 loading/错误态/空态；评价与商品分页互不影响。
- [x] 商品卡片与商品详情新增“进店”入口；不破坏详情、搜索、排序、购物车。

### T42 后端自动化测试 — 自动化测试通过 / PM 验收通过（未）
- [x] `ShopPublicApiTest` 覆盖 17 项（信息/404/审核状态/评价类型隔离/退款标记与统计排除/空值/分页/排序稳定/商品可见性/商品分页/隐私字段/异常参数）。
- [x] 测试使用 `campus_second_hand_test` 且启用 `TestDatabaseGuardConfig`。

### T43 前端构建 — 代码完成 / PM 验收通过（未）
- [x] `npm run build` 成功（vite 7.3.8，1748 modules，42.06s，仅既有 chunk 体积告警）。

### T44 HTTP 验证 — HTTP 验证通过 / PM 验收通过（未）
- [x] 真实前后端（后端 8080 + 开发库只读）：`/shops/1309`、`/shops/1`、评价分页、商品分页均 200；无效 ID 404；非数字 ID 400；`page=0` 400。
- [x] 开发库两名商家各 1 件在售商品、0 条评价，实际返回 `onSaleProductCount=1`、评价空列表、统计为 null。

### T45 浏览器端到端验证与交付报告 — 浏览器端到端验证通过 / PM 验收通过（未）
- [x] 桌面端：首页商品卡片“进店”→ `/shops/1309` → 商品详情 → “进入店铺”回店铺 → “返回上一页”正常；页面无费率文字。
- [x] 移动端（376px 视口）：头部纵向堆叠、指标 2 列、无横向滚动、商品卡片不溢出。
- [x] 开发库无真实评价数据，评价分页的浏览器翻页未执行（由 `ShopPublicApiTest` 分页用例覆盖）；交付报告已如实标注。

## 阶段 10：钱包余额与钱包流水页面（2026-11-25）

> 状态口径：未开始 / 开发中 / 代码完成 / 自动化测试通过 / HTTP 验证通过 / 浏览器端到端验证通过 / PM 验收通过（一律由 PM 填写，开发方不得自标）。
> 复用约束：复用现有 `GET /wallet`、`GET /wallet/records`；不改 A5 退货退款、A6 管理员充值；不新增 DDL、不改表结构；不写开发库资金数据。

### T46 钱包余额接口检查 — 代码完成 / PM 验收通过（未）
- [x] 核查 `WalletController` / `WalletService.getWallet` / `Wallet` 实体与 `WalletMapper`：余额来自 `wallet.balance`；首次访问按既有规则自动初始化 0 元钱包；`updatedAt` 为钱包行更新时间。
- [x] 确认 userId 仅来自 `jwtUtil.getUserId(token)` 并回查 `sys_user`（ACTIVE），两个接口均无 userId 入参。
- [x] 缺口已修：未登录/凭证无效/用户不存在/状态异常由 400 改为 `UnauthorizedException`（401）；查询与资金写入逻辑未改。
- 证据：`curl` 无 Token `GET /wallet` → 401；`WalletQueryTest` 用例 1、3、4。

### T47 钱包流水接口检查与只读补充 — 代码完成 / 自动化测试通过 / PM 验收通过（未）
- [x] 核查 `getRecords`：默认 10、上限 50（越界 400）、`created_at DESC, id DESC`、`LIMIT offset,size` 在 SQL 层分页。
- [x] 核实实际 recordType 与金额符号：`ADMIN_RECHARGE`(+)、`PAY`(−)、`MERCHANT_INCOME`(+)、`RETURN_REFUND`(+)、`RETURN_CLAWBACK`(−)；`wallet_record` 无 before/after 余额字段。
- [x] `WalletRecordResponse` 只读补充 `businessNo`（无 DDL、无新接口）；`WalletQueryTest` 用例 7 断言业务单号。
- 证据：`WalletQueryTest` 用例 2、7–10、14。

### T48 钱包权限与数据隔离 — 代码完成 / 自动化测试通过 / HTTP 验证通过 / PM 验收通过（未）
- [x] 未登录 / 无效凭证返回 401（真实 HTTP 验证通过）；账号状态异常同样由后端拒绝。
- [x] 仅返回本人钱包与流水；URL 携带 `?userId=<他人>` 仍返回本人数据（用例 4、5）。
- [x] 响应仅含 walletId/balance/updatedAt 与本人流水字段，不含他人资料、银行账号、平台账户；普通用户 `POST /admin/wallet/recharge` → 403 且余额/流水不变（用例 6）。

### T49 后端自动化测试 WalletQueryTest — 自动化测试通过 / PM 验收通过（未）
- [x] 新增 `WalletQueryTest` 14 项，全部通过（本人余额/本人流水/未登录 401×2/伪造 userId 余额/伪造 userId 流水/普通用户调管理员充值 403/ADMIN_RECHARGE/PAY/RETURN_REFUND/MERCHANT_INCOME/分页与上限/同时间 id 稳定/空列表/未知类型）。
- [x] 使用 `campus_second_hand_test` + `TestDatabaseGuardConfig`，前缀 `S10_WALLET_`，前后清理；资金回归 AdminWalletRechargeTest 9、ReturnServiceTest 16、OrderPaymentSafetyTest 4、SettlementServiceTest 10、AutoConfirmTest 9 共 48 项通过。

### T50 钱包余额页面 — 代码完成 / 浏览器端到端验证通过 / PM 验收通过（未）
- [x] 新增 `views/WalletView.vue` 余额区：真实余额两位小数、最近刷新时间、手动刷新、加载/失败重试。
- [x] 不缓存冒充实时余额，不按按钮改本地余额，不提供充值/提现/转账/改余额入口（浏览器检查无相关文字与按钮）。
- 证据：浏览器 `/wallet` 显示「当前余额（元） ¥ 0.00」「最近刷新：2026/11/25 20:07:44」。

### T51 钱包流水列表与类型映射 — 代码完成 / 自动化测试通过 / PM 验收通过（未）
- [x] 类型映射：管理员充值 / 商品消费 / 商家结算收入 / 退货退款 / 退货冲正扣回；未知→“其他资金变动”并展示原始类型（接口原样返回未知类型，用例 14）。
- [x] 展示金额、方向（“收入/支出”文字 + 绿/红颜色双重标识）、时间、业务说明、关联订单号、业务单号。
- [x] 不展示变动前后余额（`wallet_record` 无该字段），不自行推算；页面无伪造历史余额。
- 说明：当前登录账号无流水，浏览器仅验证空态「暂无钱包流水」；有记录时的行渲染由接口字段与用例 2、7–10 覆盖。

### T52 流水分页 — 代码完成 / 自动化测试通过 / PM 验收通过（未）
- [x] 后端分页，默认 10、可选 20/50、最大 50；显示总数与当前页；空态“暂无钱包流水”；失败重试。
- [x] 稳定排序 `created_at DESC, id DESC`；用例 11（12 条两页、size=51→400）、12（同时间 id 倒序）通过。
- 说明：当前账号无流水，浏览器分页控件未渲染（`v-if` 有记录才显示），分页行为由自动化用例覆盖。

### T53 前端入口与移动端适配 — 代码完成 / 浏览器端到端验证通过 / PM 验收通过（未）
- [x] 新增 `api/wallet.js`、路由 `/wallet`（requiresAuth + LOGIN_ROLES）；`HomeView.vue` 导航与 `ProfileView.vue` 增加“我的钱包”。
- [x] 桌面/移动端布局正常：376px 视口 `scrollWidth == clientWidth`（无横向滚动）；个人中心既有功能未改，仅新增一个按钮。
- 证据：浏览器 376px 实测无横向滚动；个人中心入口由页面结构确认。

### T54 前端构建 — 代码完成 / PM 验收通过（未）
- [x] `frontend` 下 `npm run build` 成功：vite 7.3.8，26.76s，仅既有 chunk 体积告警。

### T55 HTTP 只读验证 — HTTP 验证通过 / PM 验收通过（未）
- [x] 无 Token `GET /wallet` → 401；无 Token `GET /wallet/records?page=1&size=10` → 401；伪造 Bearer → 401；无 Token `POST /admin/wallet/recharge` → 401；`GET /wallet?userId=2` 无 Token → 401。
- [x] 未执行任何充值/支付/退款写操作；未读取或输出任何凭证。
- 说明：已登录的余额/流水/分页行为由 `WalletQueryTest`（MockMvc + 测试库）覆盖，未在开发库登录做写操作。

### T56 浏览器端到端验证 — 浏览器端到端验证通过（空钱包场景）/ PM 验收通过（未）
- [x] 用户手动登录后 `/wallet`：余额 ¥0.00 两位小数、最近刷新时间正确；`?userId=1` 余额不变；空态“暂无钱包流水”；无充值/提现/转账/修改余额按钮；控制台无 error。
- [x] 376px 视口无横向滚动。
- [ ] 管理员用户管理页原有充值入口未重新验证（无管理员登录凭据）；本次未修改 `AdminUsersView.vue` 与 `/admin/wallet/recharge`，A6 回归测试 9 项通过。
- 说明：当前账号无流水，流水行渲染与分页交互未在浏览器实测，由接口测试覆盖。

### T57 交付报告 — 代码完成 / PM 验收通过（未）
- [x] 已输出 15 项报告（接口现状、类型映射表、权限设计、测试与构建、HTTP/浏览器结果、DDL 与 A5/A6 影响、Git 与 tasks 状态、剩余风险），等待 PM 验收。

## 阶段 11：积分体系（2026-11-25）

> 状态口径：11-1 已依据 v1.2 交付报告接受；11-2 按批次推进，PM 验收一律由 PM 填写，开发方不得自标。
> 说明：阶段 2 的 T10 为早期积分计划，已被本阶段 11-1/11-2 方案取代；当前未按 T10 开发。

### 11-1 积分体系技术设计 — 已验收（依据 v1.2 交付报告）

- [x] 交付 `documents/第十一阶段11-1-积分体系技术设计.md` v1.0：业务规则映射、数据库草案、支付/发放/退款/结算接入、并发幂等、前端、测试、实施顺序。
- [x] v1.1 修订：新增平台补贴准备金原子预留/释放机制（`platform_account.held_amount/reserved_amount`、`points_subsidy_record` 预留字段、`platform_flow` 快照字段）。
- [x] v1.1 修订：准备金不足只拒绝积分抵扣，不拒绝 `usePoints=0` 现金支付；普通现金订单不受准备金影响。
- [x] v1.1 修订：明确历史订单不追溯发放积分，历史已完成明细 `LEGACY_EXCLUDED`；历史订单/钱包流水/平台流水不追溯修改。
- [x] v1.1 修订：重新核对支付、结算、退款、发放锁顺序，补充两笔积分订单并发、支付与结算并发、重复释放准备金分析。
- [x] v1.1 修订：替换原 T30，新增准备金测试 T30-T42；补充 150 元多商家准备金/结算/退款/并发资金示例。
- [x] v1.2 修订：补充退款审核积分状态机与执行规范（`PENDING→SKIPPED`、`GRANTED→CLAWED_BACK`、终态幂等、同一事务、唯一业务号）。
- [x] v1.2 修订：修正平台资金对账口径，新增迁移期初基线 `opening_balance/opening_held_amount/opening_reserved_amount/opening_at`，明确“期末现金 = 期初现金 + 迁移后现金流水净额”。
- [x] v1.2 修订：统一 R-03 补贴台账决策，删除“待财务确认”表述。
- [x] v1.2 修订：补充零抵扣明细规则（不创建补贴记录、结算只减 `held_amount`、不因无补贴记录失败、释放记录唯一关联）。
- [x] v1.2 修订：全文一致性复核 `reserved_amount/held_amount/free_amount/R-03/points_subsidy_record/PENDING/GRANTED/SKIPPED/CLAWED_BACK/LEGACY_EXCLUDED/T30/T42`。
- [x] SQL 仅为草案，未执行；未修改 Java、Vue、JavaScript、配置文件；未修改开发库/测试库或业务数据；未执行 Git 写操作。
- [x] 11-1 验收：依据 v1.2 交付报告接受；未逐页核验全文，后续如发现设计文档与本任务书冲突，立即停止冲突部分并汇报，不自行改业务规则。
- [ ] 11-2 批次1：开发中（数据库与积分账户基础能力）。

### 11-2 批次1：数据库与积分账户基础能力（开发中）

- [x] 新增迁移草案 `backend/campus-backend/sql/s11-points-system-migration.sql`：建 `points_account`、`points_subsidy_record`，扩展 `points_record/orders/merchant_order/order_item/settlement_record/platform_account/platform_flow`，初始化历史托管现金与迁移期初基线，历史已完成明细标记 `LEGACY_EXCLUDED`。
- [x] 迁移草案包含：数据库名/基础表/平台账户唯一性校验、列与索引幂等创建、重复业务号与重复明细中止、期初基线只写一次、迁移后现金/托管/准备金校验 SQL。
- [ ] 迁移草案尚未执行；开发库、测试库结构未改变，未执行任何 DDL/DML。
- [x] 实体：新增 `PointsAccount`、`PointsRecord`、`PointsSubsidyRecord`；扩展 `PlatformAccount`（`held/reserved/opening_*`）、`PlatformFlow`（`held_amount_after/reserved_amount_after`）。新增列在 BaseMapper 查询中标记 `select=false`，避免迁移批准前影响现有平台账户查询；准备金服务使用显式 SQL 读取。
- [x] Mapper：新增 `PointsAccountMapper`、`PointsRecordMapper`、`PointsSubsidyRecordMapper`；扩展 `PlatformAccountMapper` 的原子预留/释放与全字段读取。
- [x] 服务：新增 `PointsAccountService`（账户创建、加锁、加减积分、流水、业务号幂等、允许负余额）与 `PlatformReserveService`（可用金额、原子预留/释放并同步新增/更新 `points_subsidy_record` 台账、台账对账、重复与并发幂等）；未接入支付、结算、退款、确认收货。
- [x] 接口：新增 `PointsController`，`GET /api/points`、`GET /api/points/records?page=&size=`；身份仅取 JWT，传他人 `userId` 返回 403，未登录 401，分页默认 10 最大 50。
- [x] 前端：新增 `PointsView.vue`、`api/points.js`，路由 `/points` 与个人中心“我的积分”入口；只读余额与流水分页，无抵扣/兑换/转赠/调账入口。
- [x] 后端单元测试（2026-11-26 17:13 重新执行，Surefire 可核验）：`PointsAccountServiceTest` 14 项、`PlatformReserveServiceTest` 21 项、`PointsControllerTest` 4 项，合计 39 项全部通过（Failures 0 / Errors 0 / Skipped 0）。`SettlementServiceTest` 10 项仅为历史记录，当前未核实（`target/surefire-reports` 无对应报告）。
- [x] 前端 `npm run build` 成功（1754 modules，仅有既有 chunk 体积告警）。
- [x] 未修改 `OrderService/MerchantOrderService/SettlementService/ReturnService` 业务逻辑；未修改钱包、平台现金流水业务含义。
- [ ] 真实数据库迁移、真实 HTTP 联调、浏览器端到端验证待迁移批准后执行。
- [x] SQL 重复执行校验修复（2026-11-26，仅改 `s11-points-system-migration.sql`）：第 7 节准备金校验由“`reserved_amount` 必须为 0”改为“账户 `reserved_amount` = `points_subsidy_record` 中 `RESERVED` 行的 `reserve_amount` 合计”，合法非零准备金不再阻止重复执行；账户与台账不一致时先输出诊断（`is_first_run/account_reserved/ledger_reserved/reserved_diff`）再中止，不自动改金额。新增首次执行标志 `@s11_is_first_run`（第 1.1 节只读取值），`LEGACY_EXCLUDED` 标记只在首次执行产生，第 7 节“已完成明细仍为 NONE”校验限定为迁移前历史明细（`created_at <= opening_at`），避免正常业务后的重复执行误判。第 8 节恢复流程与首复执行语义同步更新。
- [x] 第 7 节其余校验复核结论：`held_amount = Σ PAID 明细实付` 由第 6.5 节按同口径先行重算，重复执行为幂等补齐，不阻止执行；`balance = opening_balance + opening_flow_id 之后流水净额` 与 `opening_flow_id <= platform_flow.MAX(id)` 由现有支付/结算/退款流水保持，无需修改；未放宽任何对账标准。
- [x] 新建表结构完整性校验补强（2026-11-26，仅改 `s11-points-system-migration.sql` 第 2.1 节）：`points_account` 增加“5 字段全量签名（字段名/类型/NULL/默认值，按列序）+ id 自增 + updated_at ON UPDATE + PRIMARY(id) + `uk_points_account_user` + `fk_points_account_user→sys_user(id)` 引用关系与引用规则”校验；`points_subsidy_record` 增加“18 字段全量签名 + id 自增 + PRIMARY(id) + 6 个索引逐个名称绑定签名（2 唯一 + 4 普通；本轮已扩展为 7 个，见下一条）+ 6 个外键名称/本表列/引用表/引用列 + 引用规则”校验。任一不符先输出 actual/expected 签名再中止；不删除、不重建、不覆盖已有表，不修改业务数据，不降级为警告。
- [x] 索引闭集校验与额外索引中止（2026-11-26，仅改 `s11-points-system-migration.sql` 第 2.1 节 + `points_subsidy_record` 建表）：`points_account` 只允许 `PRIMARY` 与 `uk_points_account_user`；`points_subsidy_record` 只允许 `PRIMARY` + 6 个既定索引 + 新增的 `idx_subsidy_return`。用 `information_schema.statistics` 的 `DISTINCT index_name` 分别计算“实际全部索引/缺失索引/非预期额外索引”，额外索引非空即输出 `actual_all_indexes / expected_all_indexes / actual_extra_indexes / actual_missing_indexes` 后中止。为让“禁止额外索引”可稳定判定，建表时显式新增 `KEY idx_subsidy_return (return_request_id)`，避免 InnoDB 为外键 `fk_subsidy_return` 自动生成命名不稳定的索引。字段、主键、唯一索引、外键、准备金对账、`opening_flow_id`、首次/重复执行逻辑均未改变。
- [x] 准备金与补贴台账原子一致性修复（2026-11-26，仅改 `PlatformReserveService.java`、`PointsSubsidyRecordMapper.java`、`PlatformReserveServiceTest.java` 与 `tasks.md`）：预留时在同一事务内先锁 `platform_account` 行，再按 `order_item_id` 查询台账；不存在则执行账户原子预留并新增 `points_subsidy_record(status=ACCRUED, reserve_status=RESERVED, subsidy_amount=reserve_amount=抵扣金额)`，存在且为 RESERVED 且金额/关联一致则幂等返回，金额或关联不一致、已 RELEASED 再预留均抛错。释放时按 `order_item_id` 定位台账：RESERVED 时先做账户原子释放，再用 `reserve_status='RESERVED'` 条件更新为 `RELEASED` 并回填 `release_settlement_id/settlement_record_id`；已 RELEASED 且结算记录相同则幂等返回，跨结算记录重复释放、有抵扣但台账缺失、准备金金额不一致、条件更新影响 0 行均抛错回滚；零抵扣明细不要求台账存在，只更新 `balance/held_amount`。资金口径与 11-1 v1.2 一致，未接入支付、结算、退款、确认收货主链路。
- [x] 重复预留台账金额一致性补强（2026-11-26，仅改 `PlatformReserveService.java`、`PlatformReserveServiceTest.java` 与 `tasks.md`）：`handleExistingReservation` 在原有订单关联信息、`pointsUsed`、`reserveAmount` 检查基础上，新增 `subsidyAmount` 非空且等于本次 `discount` 的检查；`reserveAmount` 或 `subsidyAmount` 任一为空/不一致均抛出业务异常，不返回幂等成功，不修改任何台账金额；两个金额均一致时才幂等返回。资金口径、事务边界、锁顺序与状态转换未变。
- [ ] 索引闭集修复与本次准备金台账修复均未执行任何 SQL/DDL/DML，未连接或修改数据库；准备金台账修复仅修改 Java/Mapper/测试，未修改 Vue/配置，未执行 Git 写操作；迁移脚本仍为未执行草案，等待 PM 审查。
- [x] 批次1最终验收材料复核（2026-11-26，只读）：已复核 `PointsAccountService`/`PointsAccountMapper`/`PointsRecordMapper`/`PointsAccount`/`PointsRecord`、`PlatformAccountMapper`/`PlatformAccount`/`PlatformReserveService`/`PointsSubsidyRecordMapper`；已静态审查 `s11-points-system-migration.sql` 全 1452 行；自动化测试 39 项通过（Surefire 可核验）。未执行数据库迁移、真实 MySQL、真实 HTTP、浏览器 E2E；批次1仍待 PM 正式验收。
- [x] SQL 静态审查定点修正（2026-11-26，仅改 `s11-points-system-migration.sql` 与 `tasks.md`）：① 第 5.5 节补齐 `idx_subsidy_return` 的存在性检查、列名/顺序/唯一性/前缀/索引类型签名校验与缺失补建；② 第 6.5 节 `held_amount` 改为仅首次迁移（`opening_at IS NULL`）初始化，重复执行不再重算，改由第 7 节只读校验，避免覆盖迁移后合法托管金额；③ 第 7 节新增 `orders`/`merchant_order`/`order_item`/`settlement_record` 的 `points_discount_amount` NULL 显式计数，并同步纳入汇总中止条件；④ 明确停写范围与恢复条件。已核对实际代码：`PlatformFlow.amount` 正数入账、负数出账，第 7 节现金等式口径正确；支付/结算/退款当前均未维护 `held_amount`。未执行 SQL/DDL/DML，未连接数据库。
- [ ] 仍未完成验收项：真实库迁移执行、真实 HTTP 联调、浏览器端到端验证、11-2 批次2（未开始）。
- [x] 11-2 批次2 积分资金业务接入设计（2026-11-26，仅新增设计文档与更新 `tasks.md`，未实施代码）：新增 `backend/campus-backend/docs/s11-points-batch2-integration-design.md`，覆盖支付抵扣分摊、`held_amount`/`reserved_amount` 维护、结算释放、退款返还与扣回、24 小时发放、现金流与对账、锁顺序与幂等、修改文件清单与回归计划。设计发现：现有支付/结算/退款均未维护 `held_amount`；退款按 `order_item.amount` 而非实付现金退款；支付与退款审核锁顺序存在潜在死锁；实体缺积分字段；无 24 小时发放任务；`PlatformReserveService` 改现金但不写流水，接入前需拆分职责。
- [x] 批次2设计定点修订（2026-11-26）：明确正常支付必须校验积分余额充足、负余额仅用于退款扣回；明确 0.01 元为整单规则、单明细允许 0 元现金；退款状态改为申请 `NONE → PENDING`、通过 `PENDING → SKIPPED`、拒绝 `PENDING → NONE`，并补充拒绝与发放并发互斥；补充支付/结算/退款申请/退款审核/积分发放的流程级锁顺序与五组并发死锁分析。仅改设计文档与 `tasks.md`。
- [x] 批次2设计最后定点修订（2026-11-26）：修正退款拒绝与积分发放的条件更新表述（拒绝 `WHERE status='PENDING'` → `NONE`；发放 `WHERE status='NONE'` → `GRANTED`；两者条件不同）；退款审核改为不提前锁 `return_request`，按全局顺序锁定订单/子订单/明细/钱包/积分/平台/台账后，最后锁申请并重查状态；同步更新 10.5/10.7/10.8，并标注当前 `ReturnService.auditReturn` 与目标顺序的代码约束。仅改设计文档与 `tasks.md`。
- [x] 批次2设计退款申请状态机补充（2026-11-26）：统一 6.1/7.4/10.4 及相关并发分析。退款申请仅在 `NONE` 时条件更新 `NONE → PENDING`；已发放 `GRANTED` 时允许创建申请但保持 `GRANTED`、不立即扣回；`SKIPPED`/`CLAWED_BACK`/`LEGACY_EXCLUDED` 等终态不得覆盖。审核通过 `PENDING → SKIPPED`，已发放特殊路径 `GRANTED → CLAWED_BACK`；审核拒绝 `PENDING → NONE`，已发放保持 `GRANTED` 且不扣回。补充申请/发放/审核并发互斥、禁止重复扣回、同一事务约束，并同步 10.5/10.7/11.4/14。仅改设计文档与 `tasks.md`。
- [x] 批次2设计退款期限口径澄清（2026-11-26）：明确普通退款 24 小时窗口严格从 `merchant_order.completed_at` 起算，窗口关闭后普通入口不再受理；删除“24 小时后申请退款”的矛盾表述，`GRANTED → CLAWED_BACK` 重新定义为 24 小时边界竞态（申请已通过期限校验、发放任务先完成发放）或在 PM 批准超期特殊退款后进入；新增“超期特殊退款”待 PM 决策事项（申请/审核主体、期限上限、凭证、原因必填、接口与记录方式、状态），明确前不得实现；同步 6.1/6.2/6.3/7.1/7.4/10.4/10.5/10.7/11.4/14。仅改设计文档与 `tasks.md`。
- [x] 11-2 批次2 第一批：数据模型补齐与平台准备金职责拆分（2026-11-26，代码完成，待 PM 验收）
  - 实体映射：`Order`、`MerchantOrder`、`OrderItem`、`SettlementRecord` 按 `s11-points-system-migration.sql` 补齐 `cash_pay_amount`、`points_used`、`points_discount_amount`、`points_grant_status`、`points_granted`、`points_clawed_back`、`points_granted_at`、`points_clawed_back_at`、`points_eligible_at`；迁移未执行前全部 `select = false`，不改变现有 BaseMapper 查询与既有测试行为。
  - 职责拆分：`PlatformAccountMapper.reservePointsSubsidy(id, discount)` 只改 `reserved_amount`；`releasePointsSubsidy(id, discount)` 只改 `reserved_amount`；均不再修改 `balance`、`held_amount`。`PlatformReserveService` 同步移除 `cashPay`/`sellerAmount` 参数与相关现金校验；零抵扣不建台账、不释放准备金、不触碰账户字段。
  - 保留能力：金额与关联一致性校验、`uk_subsidy_order_item` 重复预留拒绝、`RESERVED → RELEASED` 条件更新、跨结算重复释放拒绝、账户更新失败与台账更新失败均抛异常回滚、`reserved_amount = Σ RESERVED 台账` 对账。
  - 测试证据：`mvnw clean test -Dtest=PlatformReserveServiceTest,PointsAccountServiceTest,PointsControllerTest` → 41 项通过（PlatformReserveServiceTest 23、PointsAccountServiceTest 14、PointsControllerTest 4；Failures 0 / Errors 0 / Skipped 0），构建成功。
  - 本批未接入 `OrderService` 支付、`SettlementService` 结算、`ReturnService` 退款、24 小时积分发放；未执行 SQL/DDL/DML、未连接或修改数据库、未执行真实 HTTP 与浏览器测试。
- [x] 11-2 批次2 第二批：积分抵扣与支付流程接入（2026-11-26，代码完成，待 PM 验收）
  - 新增 `PointsDiscountAllocator`：100 积分抵扣 1 元、仅 100 整数倍、抵扣不超过订单金额、整单现金不低于 0.01 元、按明细金额比例分摊（HALF_UP，尾差给最后一个明细）、单明细允许 0 现金、后端计算金额。
  - `OrderService.payOrder(token, orderId, pointsUsed)`：锁顺序统一为主订单 → 子订单（ID 升序）→ 明细（ID 升序）→ 买家钱包 → 买家积分账户 → 平台账户 → 补贴台账；钱包只扣实际现金；积分账户锁定后校验余额再扣减；`platform_flow` 只记实际现金流入；逐明细调用 `PlatformReserveService` 预留准备金且不重复改现金。
  - 迁移三态探测（2026-11-26 修正）：`PlatformAccountMapper.probePointsMigration()` 一次性只读统计 `information_schema` 中新增列（platform_account 7、orders 3、merchant_order 3、order_item 8、settlement_record 2）、**三张积分表必要字段逐表核验**（points_account 5、points_record 新增 6、points_subsidy_record 18）、新增表 3 张、**三个唯一索引逐项精确核验**（`uk_points_account_user`→points_account.user_id、`uk_points_business_no`→points_record.business_no、`uk_subsidy_order_item`→points_subsidy_record.order_item_id，均要求 `NON_UNIQUE=0` 且列/列序一致）及旧业务 7 表 12 列（含 points_record 旧字段）。`OrderService` 判定：READY = 新增结构完整 **且旧结构完整**；LEGACY = 新增结构为 0 且旧结构完整；其余（含新结构完整但旧结构缺失、积分表缺字段、索引表/列/唯一性不符、探测异常）一律 PARTIAL_OR_INVALID，所有支付在资金写入前拒绝。结果缓存，迁移后需重启刷新。
  - 新增 Mapper：`OrderMapper.payPendingOrderWithPoints`、`MerchantOrderMapper.selectByOrderIdForUpdate/updatePointsAmounts`、`OrderItemMapper.selectByMerchantOrderIdsForUpdate/updatePointsAmounts`、`PlatformAccountMapper.receivePayment/probePointsMigration`；新增 DTO `OrderPayRequest`、`PointsMigrationProbe`，`OrderPayResponse` 增加积分字段，`PUT /orders/{id}/pay` 接受可选 `pointsUsed`。
  - 快照统一（2026-11-26 修正）：迁移后所有成功支付（含零积分）统一执行 `payPendingOrderWithPoints` 与 `updatePointsAmounts`，订单/子订单/明细均写入完整快照（零积分：`points_used=0`、`points_discount_amount=0.00`、`cash_pay_amount` 为原始金额）；迁移前零积分仍走 `payPendingOrder`，不引用新列；零积分不创建补贴台账、不增加 `reserved_amount`。
  - 分摊算法（2026-11-26 修正）：改为“分单位最大余数法”——按比例向下取整到分，剩余分值按余数从大到小分配，余数相同优先靠后明细，保证非负、不超明细金额、三项合计精确，200 条明细等合法订单不再被拒绝。
  - 测试证据：`mvnw clean test -Dtest=PointsMigrationStateTest,PointsDiscountAllocatorTest,OrderPayPointsTest,PlatformReserveServiceTest,PointsAccountServiceTest,PointsControllerTest` → 93 项通过（14/20/18/23/14/4，Failures 0 / Errors 0 / Skipped 0），构建成功；全部测试源（44 个）编译通过，原有 `OrderPaymentSafetyTest` 未删除、未降低断言，但因需真实测试库未执行。
- [x] 11-2 批次2 第三批：积分体系结算接入（代码完成，待 PM 验收，2026-11-26）
  - `SettlementService` 复用 `OrderService.getMigrationState()` 同一套三态：PARTIAL 拒绝且零写入；LEGACY 仅 `deductBalance(ΣS)` 保持旧行为；READY 执行 `settleRelease(balance-ΣS, held-ΣC)`（**不再修改 reserved**），逐明细 `releasePointsSubsidy` 唯一负责 `reserved-=D` 并做台账 `ACCRUED/RESERVED→SETTLED/RELEASED`（写 `released_at/settled_at/release_settlement_id`），同时把 `cash_pay_amount`、`points_discount_amount` 写入 `settlement_record`；现金流水仍只记 `-S_i`，不混入 held/reserved。每笔 D 仅扣减一次。
  - 锁顺序：order（调用方）→ merchant_order（调用方）→ order_item ID 升序 → 商家钱包 → platform_account → points_subsidy_record；重复结算按结算记录存在性幂等返回，不重复发放/扣款/释放。
  - 测试证据：`mvnw clean test -Dtest=SettlementPointsTest,PlatformReserveServiceTest,PointsMigrationStateTest,PointsDiscountAllocatorTest,OrderPayPointsTest,PointsAccountServiceTest,PointsControllerTest` → 105 项通过（12/23/14/20/18/14/4，Failures 0 / Errors 0 / Skipped 0），含“D=2 只扣一次”“多明细 D 合计”“第二笔台账释放失败整体回滚”用例。
  - 未执行：真实数据库迁移与结构验证、真实 MySQL 并发/行锁/事务回滚、真实 HTTP、浏览器、前端构建。
- [x] 11-2 批次2 第四批：确认收货后积分延迟发放（代码完成、单元测试通过；真实库/HTTP/浏览器未验证，待 PM 验收，2026-11-26）
  - 规则：以明细所属 `merchant_order.completed_at` 为起点满 24 小时；存在 `PENDING/APPROVED` 退款申请暂缓，`REJECTED` 不阻塞；按明细已持久化 `cash_pay_amount` 向下取整发放，抵扣不产生积分；0 分不写流水但置 `GRANTED` 防重复扫描。
  - 实现：新增 `PointsGrantService`（`order_item` 行锁 → 退款申请阻塞查询 `FOR UPDATE` → `points_account`；`markGranted` 条件更新 `NONE→GRANTED`，同事务调用 `PointsAccountService.addPoints`，业务号 `POINTS-GRANT-{itemId}`）与 `PointsGrantScheduler`（每日 03:30，ID 游标分页，批量上限 5000，单条异常隔离并统计扫描/发放/跳过/失败）；`OrderItemMapper` 新增扫描/加锁/CAS SQL，`ReturnRequestMapper` 新增阻塞申请加锁查询。
  - 状态流：`NONE → GRANTED`（含 0 分）；退款 `PENDING` 不改状态仅跳过；`APPROVED` 由扫描 SQL 排除；`REJECTED` 自动恢复可发放。第五批再实现 `SKIPPED/CLAWED_BACK`。
  - 并发互斥修正（2026-11-26 定点，边界已恢复）：`ReturnService.apply` 在锁定 `merchant_order` 后新增 `order_item` 行锁（`OrderItemMapper.selectByIdWithPointsForUpdate`），并在锁内重判时间窗口；正式边界为：`now <= completed_at+24h` 允许申请（**含恰好 24 小时**），`now > completed_at+24h` 拒绝申请并允许满足条件的发放（`PointsGrantService` 使用 `Clock`，判断 `now.isAfter(eligibleAt)` 才发放）。两条链路共用同一明细行锁，锁序 order → merchant_order → order_item（→ return_request / points_account），无反转。
  - 测试证据：`mvnw clean test -Dtest=ReturnTimeBoundaryTest,PointsGrantServiceTest,PointsGrantSchedulerTest,SettlementPointsTest,PlatformReserveServiceTest,PointsMigrationStateTest,PointsDiscountAllocatorTest,OrderPayPointsTest,PointsAccountServiceTest,PointsControllerTest` → 129 项通过（3/18/3/12/23/14/20/18/14/4，Failures 0 / Errors 0 / Skipped 0）；边界用例：23:59:59 可申请、恰好 24h 可申请且不发放、24h+1s 拒绝申请且可发放。
  - 未执行：真实 MySQL 发放/申请并发（本轮禁止连接数据库）、确认收货与退款模块的真实库回归、真实 HTTP、浏览器、前端构建；真实并发与事务回滚验证仍需在测试库执行后方可视为完成。
- [x] 11-2 批次2 第五批：退款接入积分体系——代码实施（2026-11-26，**代码完成、单元测试通过、真实库并发/回滚待验证，等待 PM 验收**）
  - 修改文件：`ReturnService.java`（1056 行）、`OrderItemMapper.java`（106 行）、`PointsSubsidyRecordMapper.java`（65 行）、新增 `ReturnPointsRefundTest.java`（481 行）。
  - 实现：退款审核锁序改为 order → merchant_order → order_item → return_request → 钱包(升序) → points_account → platform_account → points_subsidy_record；READY 退款现金用 `cash_pay_amount=C_i`；返还 `points_used=P_i`，已发放按 `points_granted=G_i` 扣回（允许负余额）；`NONE→SKIPPED`、`GRANTED→CLAWED_BACK` 条件更新；台账 `SETTLED/RELEASED→REVERSED` 仅条件更新一次，不扣 `reserved_amount`、不写现金流水；LEGACY 保持 `A_i` 旧逻辑；PARTIAL 在任何锁与写入前拒绝。
  - 金额校验：`settlement.total=A_i`、`seller+fee=A_i`、`cash+discount=A_i`、`discount×100=points_used`、退款现金 `=C_i`。
  - 零现金明细（2026-11-26 验收补充）：允许 `cash_pay_amount=0` 的明细正常退款；仅冲回商家 `S_i` 与返还积分/反转台账，不写平台退款流水、不写买家钱包与钱包流水，避免虚假现金入账；`platform_flow` 金额仍只反映真实现金变化。
  - `points_record.record_type` 结构：schema.sql L271-275 为 `varchar(30)`，最长枚举 `RETURN_POINTS_CLAWBACK`（22 字符）可完整存储；真实库结构查询本轮未执行（未连接数据库）。
  - 测试证据：`mvnw clean test -Dtest=ReturnPointsRefundTest,ReturnTimeBoundaryTest,...`（11 个类）→ **143 项通过**（14/3/18/3/12/23/14/20/18/14/4，Failures 0 / Errors 0 / Skipped 0），新增零现金退款、快照不一致拒绝、台账反转 0 行失败 3 个用例。
  - 未执行：真实 MySQL 事务回滚与并发、真实 HTTP、浏览器、前端构建；Mockito 不代表真实并发。历史 `ReturnServiceTest` 等需真实测试库的用例未运行。
- [ ] 11-2 批次2 后续（退款真实库回归与前端适配等）：未开始（等待 PM 验收本批）


### 11-1 交付物清单

- 设计文档：`documents/第十一阶段11-1-积分体系技术设计.md`（v1.2 评审稿）。
- 任务账本：本文件“阶段 11”章节。
- 数据库草案：设计文档附录 A 与 `backend/campus-backend/sql/s11-points-system-migration.sql`（均未执行）。
- 未修改 `schema.sql`；迁移脚本仅作为草案新增，未执行。

## 完成定义（DoD）
1. 每个必选功能有页面入口、API、Controller、Service、表字段、权限与边界校验。
2. 每条验收用例有可复现步骤与通过标准，并有实际执行证据。
3. 无资金重复扣款/重复入账/重复流水；无跨用户越权。
4. 未实现项在 README/报告中如实标注，不以类名或表名代替验证。
