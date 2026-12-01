# S3 必选功能核查报告（老师验收基线）

> 核查对象：`d:\kaifa\backend\campus-backend`、`d:\kaifa\frontend`、`sql/schema.sql`
> 核查依据：《SpringBoot实验报告参考模版2026V2.doc》2.2.1 必选功能
> 核查方式：只读源码审计 + 数据库结构核对 + 已有测试类盘点
> 本轮未执行：全量 Maven 测试、任何资金写操作、任何数据库写操作、Git 写操作
> 结论口径：**已实现**＝真实代码路径闭环；**部分实现**＝主链路存在但必选要素缺失；**未实现**＝无对应代码；**无法确认**＝代码存在但缺少运行证据或语义无法核实。

---

## 一、必选功能总表

说明：表中“测试证据”仅表示仓库内**存在**对应测试类/用例，本轮未重新执行；Mock 测试不等同真实 HTTP 联调。

### A. 用户注册、登录和角色

| 编号 | 必选功能 | 前端页面/组件 | 前端 API | 后端接口与 Controller | Service 业务逻辑 | 表与关键字段 | 权限校验 | 边界/规则校验 | 测试证据 | 结论 |
|---|---|---|---|---|---|---|---|---|---|---|
| A1 | 注册随机图片验证码 | [RegisterView.vue](file:///d:/kaifa/frontend/src/views/RegisterView.vue) 无验证码控件 | [auth.js](file:///d:/kaifa/frontend/src/api/auth.js) 仅 `POST /users/register` | [UserController.java](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/controller/UserController.java#L79-L95) | [UserService.register](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/UserService.java#L39-L72) 无验证码校验 | 无 captcha 表/字段；无 captcha 依赖 | 不适用 | 无随机生成、无一次性、无过期、无错误输入校验 | 无 | **未实现** |
| A2 | 资料：姓名/手机/邮箱/城市/性别/16位银行账号 | [RegisterView.vue](file:///d:/kaifa/frontend/src/views/RegisterView.vue) 仅用户名/密码/姓名/手机/邮箱 | auth.js | UserController | [RegisterRequest.java](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/dto/RegisterRequest.java) 仅 5 字段 | `sys_user` 仅 real_name/phone/email/avatar；无 city/gender/bank_account | 不适用 | 无城市、性别、银行账号字段；无 16 位数字校验 | 无 | **部分实现** |
| A3 | 注册后管理员审核通过才能登录 | LoginView/RegisterView 提示待审核 | auth.js | `/users/login` | [UserService.register L66-L68](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/UserService.java#L66-L68) 置 `USER/PENDING`；[login L93-L96](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/UserService.java#L93-L96) 非 ACTIVE 拒绝；`getCurrentUser` 再次校验 ACTIVE | `sys_user.status` | 登录与每次鉴权均校验 status | 未审核、REJECTED 均无法登录 | 无专门自动化用例 | **已实现**（缺测试证据） |
| A4 | 商家资料：执照图/银行账号/姓名/性别/手机/身份证图 | [MerchantApplyView.vue](file:///d:/kaifa/frontend/src/views/MerchantApplyView.vue) 仅店铺名/介绍/两个图片 URL 文本框 | [merchant.js](file:///d:/kaifa/frontend/src/api/merchant.js) | `/merchant/apply` [MerchantController](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/controller/MerchantController.java#L34-L55) | [MerchantService.apply](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/MerchantService.java#L60-L132) | `merchant.id_card_image/business_license_image`；无姓名/性别/手机/银行账号列 | checkUser 仅 USER+ACTIVE | 仅长度校验；无文件上传、无图片类型/大小校验、无银行账号校验 | 无 | **部分实现** |
| A5 | 商家审核通过后才能正式使用 | AdminMerchantsView 审核；商家商品/订单页 | merchant.js / product.js / order.js | `/admin/merchants/{id}/status` | [MerchantService.auditMerchant L155-L177](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/MerchantService.java#L155-L177)；发布商品要求 `APPROVED`；商家订单要求 `APPROVED` | `merchant.audit_status` | 仅 ADMIN 可审核 | PENDING 才可审核；APPROVED/REJECTED 枚举校验 | 无 | **已实现**（缺测试证据） |
| A6 | 普通用户/商家/管理员三角色权限区分 | 路由 meta.roles；商家页仅 USER | 各 API | 各 Controller | 后端以 `sys_user.role`（USER/ADMIN）+ `merchant` 记录判定商家身份；登录响应 role 仍为 USER | `sys_user.role`、`merchant.user_id` | 页面路由守卫 + 后端 ADMIN/USER + merchant 归属校验 | 商家身份不是独立 role | 无 | **部分实现**（模型可区分，但不是三种 role 值） |
| A7 | 管理员审核用户注册 | [AdminUsersView.vue](file:///d:/kaifa/frontend/src/views/admin/AdminUsersView.vue) 待审核列表 | [adminUser.js](file:///d:/kaifa/frontend/src/api/adminUser.js) | `/admin/users/pending`、`PUT /admin/users/{id}/status` | [AdminService.auditUser L60-L80](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/AdminService.java#L60-L80) | `sys_user.status`；`user_audit` 表存在但**未写入** | checkAdmin 校验 ADMIN+ACTIVE | 仅 PENDING→ACTIVE/REJECTED；已审核拒绝重复 | 无 | **已实现**（审核流水缺失） |
| A8 | 管理员用户列表查看/修改/删除 | AdminUsersView 仅待审核列表 | adminUser.js | `GET /users`（全量）、`GET /users/{id}`；无修改/删除接口 | [UserService.getAllUsers L227-L240](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/UserService.java#L227-L240) | `sys_user` | getAllUsers 校验 ADMIN | 无修改他人资料/删除用户实现 | 无 | **部分实现**（修改/删除未实现） |

### B. 商家和商品

| 编号 | 必选功能 | 前端 | 前端 API | 后端接口/Controller | Service/规则 | 表/字段 | 权限 | 边界规则 | 测试证据 | 结论 |
|---|---|---|---|---|---|---|---|---|---|---|
| B1 | 商家发布、浏览、下架商品 | MyProductsView / MerchantProductFormView | product.js | `POST /products`、`GET /products/my`、`PUT /{id}/off-sale`、`on-sale` | [ProductService](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/ProductService.java) 创建置 PENDING，仅 APPROVED 商家；上下架条件更新 | product.status | USER+ACTIVE+APPROVED 商家，且校验 merchant_id 归属 | 下架仅 ON_SALE；上架需 APPROVED/OFF_SALE 且库存>0 | ProductSoftDeleteTest、ProductValidationTest、ProductAuditConcurrencyTest | **已实现** |
| B2 | 按店铺维度展示商品 | 商品列表/详情不展示店铺；仅订单展示 shopName | product.js | `/products` 无 merchant 维度 | 公开列表仅返回 product+imageUrls，无店铺名 | product.merchant_id、merchant.shop_name | 公开 | 无店铺筛选、无店铺聚合页 | 无 | **未实现** |
| B3 | 展示库存、历史销量、购买者评价 | ProductCard/详情显示库存、销量；无评价 | product.js | `/products/{id}` | 评价无任何实现 | product.stock/sales；review 表存在但无代码 | 公开 | 评价缺失 | 无 | **部分实现** |
| B4 | 商品字段：名称/类别/原价/折扣价/尺寸/照片/说明/议价/数量/新旧 | MerchantProductFormView | product.js | `POST /products` | ProductCreateRequest 有 categoryId/name/description/price/stock/conditionLevel/negotiable/imageUrls | product 无 original_price/discount_price/size；仅单一 price | 商家归属 | 价格>0、2位小数、库存≥0、成色必填、图片≤10 | ProductValidationTest | **部分实现**（缺原价、折扣价、尺寸） |
| B5 | 多张商品图片 | 表单多图 URL | product.js | 同上 | 循环写 product_image，最多 10 张 | product_image.image_url/sort_order | 商家归属 | URL 非空且≤500；无文件上传 | ProductImageBatchQueryTest | **已实现**（仅 URL） |
| B6 | 购买后文字评价+五星评分 | 无评价页面/组件 | 无 | 无 | 无 | review.rating/content 存在 | 无 | 无 | 无 | **未实现** |
| B7 | 买家评价商家服务态度 | 无 | 无 | 无 | 无 | review.review_type 存在 | 无 | 无 | 无 | **未实现** |
| B8 | 浏览已发布/已出售/已下架商品 | 买家仅见在售；商家 MyProducts 见自己全部状态 | product.js | `GET /products`、`GET /products/my` | 公开查询固定 `ON_SALE`；无 SOLD 状态 | product.status | 公开/商家归属 | 已出售无状态表达（仅 sales 计数） | ProductSoftDeleteTest（部分） | **部分实现** |
| B9 | 管理员审核商家发布的商品 | AdminProductsView | product.js | `/admin/products/pending`、`PUT /admin/products/{id}/audit` | [ProductService.auditProduct L378-L448](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/ProductService.java#L378-L448) 条件更新+审核记录 | product.status、product_audit | ADMIN+ACTIVE | 仅 PENDING 可审核；APPROVED/REJECTED；备注≤500 | ProductAuditConcurrencyTest、AdminPendingProductImageTest | **已实现** |

### C. 订单、钱包和交易

| 编号 | 必选功能 | 前端 | API | Controller | Service/规则 | 表/字段 | 权限 | 边界 | 测试证据 | 结论 |
|---|---|---|---|---|---|---|---|---|---|---|
| C1 | 购物车可放多个商家商品 | CartView | cart.js | CartController | [CartService](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/CartService.java) 不限制商家 | cart | 本人 | 库存/上架/数量≤999 | CartOrderSoftDeleteTest、CartMissingProductTest | **已实现** |
| C2 | 一键下单 | CartView 结算 | order.js | `POST /orders` | [OrderService.createOrder L133-L406](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/OrderService.java#L133-L406) 锁购物车、按 merchantId 拆子订单、扣库存 | orders/merchant_order/order_item | 本人购物车 | 空选择、归属、库存、上架、软删 | CartOrderSoftDeleteTest | **已实现** |
| C3 | 扣除用户货款 | OrderDetailView 余额支付 | order.js | `PUT /orders/{id}/pay` | [payOrder L709-L864](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/OrderService.java#L709-L864) 锁订单→锁钱包→条件扣款 | wallet、wallet_record(PAY)、platform_account/flow | 本人订单 | 金额取订单表；余额不足整体回滚；悲观锁+条件 CAS | OrderPaymentSafetyTest（4 用例，历史通过） | **已实现** |
| C4 | 收货 24 小时内可申请退货 | 无 | 无 | 无 | 无 | return_request 表存在 | 无 | 无后端时间校验 | 无 | **未实现** |
| C5 | 超过 24 小时不能退货 | 无 | 无 | 无 | 无 | 同上 | 无 | 无 | 无 | **未实现** |
| C6 | 退货须商家审核 | 无 | 无 | 无 | 无 | return_request.status/merchant_remark | 无 | 无 | 无 | **未实现** |
| C7 | 用户钱包 | **无钱包前端页面** | **无 wallet.js** | `GET /wallet`、`GET /wallet/records` | [WalletService](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/WalletService.java) 查询/流水/自充值 | wallet、wallet_record | 本人+ACTIVE | 分页 1-50；金额校验 | 无 | **部分实现**（后端有，前端未接） |
| C8 | 管理员给指定用户充值 | 无 | 无 | `/wallet/recharge` 仅本人自充值 | [WalletService.recharge L68-L108](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/WalletService.java#L68-L108) | wallet、wallet_record(RECHARGE) | **未校验 ADMIN、无目标用户参数** | 金额>0、≤2 位、≤10000；有流水 | 无 | **未实现**（当前任意用户可给自己充值） |
| C9 | 消费 1 元得 1 积分 | 无 | 无 | 无 | 无（支付链路未写积分） | points_record 表存在，无代码 | 无 | 无 | 无 | **未实现** |
| C10 | 100 积分抵 1 元 | 无 | 无 | 无 | 无 | 同上 | 无 | 无 | 无 | **未实现** |
| C11 | 确认收货后货款结算给商家 | OrderDetailView 确认收货 | order.js | `PUT /merchant-orders/{id}/confirm-receipt` | [MerchantOrderService.confirmReceipt L179-L273](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/MerchantOrderService.java#L179-L273) 同事务调 [SettlementService](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/SettlementService.java#L89-L270) | settlement_record、platform_flow、wallet、wallet_record(MERCHANT_INCOME) | 买家本人+子订单归属 | 仅 PAID→COMPLETED；金额一致性；平台余额充足；锁序钱包→平台 | SettlementServiceTest（10 用例，历史通过） | **已实现** |
| C12 | 超过 7 天自动确认并结算 | 无 | 无 | 无 | 全仓库无 `@Scheduled`/`@EnableScheduling`/定时任务 | orders.completed_at | 无 | 无 | 无 | **未实现** |
| C13 | 按商家等级收手续费 | 无等级展示 | 无 | 无 | SettlementService 直接读 `merchant.fee_rate`，不按 level 映射 | merchant.fee_rate；settlement_record.fee_rate | 无等级管理权限 | 费率 0≤r<1；与 level 无绑定 | SettlementServiceTest | **部分实现**（有费率，非等级驱动） |

### D. 商家等级与动态调整

| 编号 | 必选功能 | 前端 | API/Controller | Service | 表/字段 | 权限 | 规则 | 测试证据 | 结论 |
|---|---|---|---|---|---|---|---|---|---|
| D1 | 商家分 5 级 | 无等级展示 | 无 | 无 | merchant.level（CHECK 1-5，默认 1） | 无 | 无升级/降级逻辑 | 无 | **部分实现**（仅字段） |
| D2 | 五级费率 0.1/0.2/0.5/0.75/1% | 无 | 无 | 无 level→rate 映射 | merchant.fee_rate（DB 默认 0.0010，现有数据存在 0.0500） | 无 | 未按等级强制费率 | 无 | **未实现** |
| D3 | 管理员设置商家等级 | 无 | 无 | 无 | merchant.level | 无 | 无 | 无 | **未实现** |
| D4 | 按满意度+交易额动态调级 | 无 | 无 | 无 | merchant.satisfaction_rate 从不更新 | 无 | 无 | 无 | **未实现** |
| D5 | 商家评价买家 | 无 | 无 | 无 | review 表存在 | 无 | 无 | 无 | **未实现** |
| D6 | 商家评价转买家商家好评率 | 无 | 无 | 无 | merchant.satisfaction_rate | 无 | 无 | 无 | **未实现** |

### E. 商品搜索与排序

| 编号 | 必选功能 | 前端 | API | 后端 | 规则 | 测试证据 | 结论 |
|---|---|---|---|---|---|---|---|
| E1 | 按商品名称搜索 | HomeView 搜索框 | product.js `keyword` | [buildOnSaleWrapper L809-L813](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/ProductService.java#L809-L813) `like name` | 去空格；仅 ON_SALE | ProductPaginationTest | **已实现** |
| E2 | 查询多个商家的商品列表 | HomeView 公开列表（跨商家） | `/products` | 返回所有商家商品，无店铺信息/筛选 | 无 merchant 参数 | 无 | **部分实现** |
| E3 | 按价格排序 | **HomeView 无排序控件** | 后端支持 `sort=price_asc/price_desc` | [applySort L829-L843](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/ProductService.java#L829-L843) | 价格+id 稳定排序 | ProductPaginationTest | **部分实现**（前端未接） |
| E4 | 按销售量排序 | 无 | 无 | 无 | 无 | 无 | **未实现** |
| E5 | 按好评率排序 | 无 | 无 | 无 | 无评价数据 | 无 | **未实现** |
| E6 | 用户可选择排序规则 | 无 | 无 | 无 | 无 UI | 无 | **未实现** |

---

## 二、已实现功能（含代码路径与证据）

1. **注册待审核 + 未审核禁止登录**
   - [UserService.register L39-L72](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/UserService.java#L39-L72)：强制 `role=USER`、`status=PENDING`。
   - [UserService.login L74-L112](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/UserService.java#L74-L112)：密码 BCrypt 校验；非 `ACTIVE` 抛“账号尚未审核通过”。
   - [getCurrentUser L120-L156](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/UserService.java#L120-L156)：每次请求校验 ACTIVE。
   - 证据：源码闭环；仓库暂无该链路的自动化测试。

2. **管理员审核用户 / 商家 / 商品**
   - 用户：[AdminService.auditUser](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/AdminService.java#L60-L80)，仅 PENDING→ACTIVE/REJECTED。
   - 商家：[MerchantService.auditMerchant](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/MerchantService.java#L155-L177)。
   - 商品：[ProductService.auditProduct](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/ProductService.java#L378-L448)，条件更新 `auditPendingProduct` + 写 `product_audit`。
   - 测试：`ProductAuditConcurrencyTest`、`ProductAuditRollbackTest`、`AdminPendingProductImageTest`（历史通过，本轮未执行）。

3. **商品发布/修改/上下架/软删除**
   - [ProductService.createProduct L86-L178](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/ProductService.java#L86-L178)、`putOnSale`、`takeOffSale`、`deleteProduct`。
   - 校验：商家 APPROVED、归属、分类启用、价格/库存/成色/图片数量。
   - 测试：`ProductSoftDeleteTest`、`ProductValidationTest`、`SoftDeletedProductHistoryTest`。

4. **购物车与跨商家拆单**
   - [CartService](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/CartService.java)；[OrderService.createOrder](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/OrderService.java#L237-L365) 按 `product.merchant_id` 分组生成 `merchant_order` 与 `order_item`，子单号 `orderNo-序号`。
   - 测试：`CartOrderSoftDeleteTest`、`CartMissingProductTest`。

5. **余额支付**
   - [OrderService.payOrder](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/OrderService.java#L709-L864)：`orders` 行锁 → `wallet` 行锁 → 条件扣款 → PAY 流水 → `platform_account` 行锁入账 → 平台流水 → 订单 CAS PENDING→PAID → 子单 PAID → 商品销量累加，全在同一事务。
   - 金额只取 `orders.total_amount`，不接受前端金额。
   - 测试：`OrderPaymentSafetyTest`（并发 10 线程、余额不足回滚、重复支付等 4 用例，历史通过）。

6. **确认收货 + 结算 + 五级费率字段**
   - [MerchantOrderService.confirmReceipt](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/MerchantOrderService.java#L179-L273)：锁主订单→锁子订单→CAS PAID→COMPLETED→同事务结算；全部子单完成才完成主订单。
   - [SettlementService.settleMerchantOrder](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/service/SettlementService.java#L89-L270)：按 `fee_rate` 计算手续费/商家金额，平台出账流水逐笔连续，商家钱包入账 + MERCHANT_INCOME 流水。
   - 测试：`SettlementServiceTest`（10 用例，历史通过）。

7. **商品名称搜索与分页**
   - `GET /products?keyword=&page=&size=`，SQL COUNT+LIMIT，`like name`。
   - 测试：`ProductPaginationTest`。

8. **管理员分类管理**
   - [AdminCategoryController](file:///d:/kaifa/backend/campus-backend/src/main/java/com/campus/backend/controller/AdminCategoryController.java)、AdminCategoriesView；测试 `AdminCategoryListApiTest`、`AdminCategoryControllerTest`。

---

## 三、部分实现功能（缺口与需改文件）

1. **A2 用户资料字段不完整**
   - 缺：`city`、`gender`、`bank_account(16位)`。
   - 需改：`sys_user` 表、`RegisterRequest`、`UserProfileResponse`、`UpdateProfileRequest`、`RegisterView.vue`、`ProfileView.vue`；新增 16 位纯数字校验与唯一性策略。

2. **A4 商家资料不完整且无真实图片上传**
   - 缺：姓名、性别、手机号、银行账号；营业执照/身份证仅为 URL 文本，无上传接口/存储。
   - 需改：`merchant` 表新增字段、`MerchantApplyRequest`、`MerchantService`、`MerchantApplyView.vue`；新增上传 Controller（MultipartFile + 受限目录/类型/大小），并校验与当前登录用户关联。

3. **A6 三角色模型**
   - 现状：`sys_user.role` 只有 USER/ADMIN；商家以 `merchant` 记录识别。
   - 需决策：保留“USER+merchant”判定（改动小）或审核通过时同步 `role=MERCHANT`（需全链路兼容，影响路由与鉴权）。建议保留现状并在报告/文档说明，但需补角色矩阵测试。

4. **A8 管理员用户管理缺修改/删除**
   - 需新增：`PUT /admin/users/{id}`（白名单字段+校验）、`DELETE /admin/users/{id}`（存在业务关联时禁止或软删）、前端 AdminUsersView 全量列表与操作按钮；注意 `orders/wallet/merchant` 外键约束。

5. **B2 无店铺维度展示**
   - 需新增：公开商品列表返回 `shopName`/`merchantId`（或新接口 `/shops/{merchantId}/products`），前端商品卡片/详情展示店铺并可跳转店铺页。

6. **B3/B4/B8 商品要素**
   - B4 缺 `original_price`、`discount_price`、`size`（或规格）；需改 product 表、DTO、表单、详情展示、下单价格取折扣价。
   - B8 缺“已出售”可浏览语义；需定义商品状态机（如 `SOLD`）或在买家侧增加“已售出”列表接口；不得与软删除混淆。

7. **C7 钱包前端缺失**
   - 后端 `GET /wallet`、`GET /wallet/records` 已存在；需新增 `api/wallet.js`、钱包页/个人中心钱包卡片、流水列表；不新增资金逻辑。

8. **C13 费率与等级未绑定**
   - 现状 `SettlementService` 直接使用 `merchant.fee_rate`，`merchant.level` 无参与。
   - 需新增 `MerchantLevelPolicy`（level→rate 映射：1→0.0010、2→0.0020、3→0.0050、4→0.0075、5→0.0100），结算时以等级推导费率或校验 `fee_rate` 与等级一致；需清理现有 `0.0500` 异常数据（不得擅自改开发库，需在修复阶段评估）。

---

## 四、未实现功能（需新增前后端与数据库）

1. **A1 图片验证码**：无任何 captcha 代码/依赖/表。需新增 `CaptchaController`（生成随机 4-6 位 + 干扰线图片，服务端一次性存储，2 分钟过期，校验后立即失效）、注册页验证码控件、注册接口校验；禁止前端本地校验冒充。
2. **C4/C5/C6 退货全链路**：`return_request` 表存在但无 Entity/Mapper/Service/Controller/前端；需实现 24h 后端校验（基于子订单 `completed_at`）、商家审核（APPROVED/REJECTED）、退款与库存/资金回滚策略（需明确平台/商家/买家资金流向）。
3. **C8 管理员给指定用户充值**：现 `/wallet/recharge` 允许任意登录用户给自己充值，既是功能缺口也是越权风险。需新增 `POST /admin/wallets/{userId}/recharge`（ADMIN 校验、目标用户存在性、幂等/流水、前后余额），并决定是否关闭自助充值。
4. **C9/C10 积分**：`points_record` 表存在但无代码。需在支付成功累计 `floor(实付金额)` 积分；抵扣需余额校验、100 积分=1 元、与支付同事务、并发安全、不可超额抵扣。
5. **C12 7 天自动确认**：无调度。需 `@EnableScheduling` + `@Scheduled` 扫描 PAID 且支付超过 7 天的子订单，复用 `confirmReceipt` 的结算逻辑；需幂等、分批、失败重试与日志；不得仅靠前端按钮。
6. **D1-D6 等级与双向评价**：
   - 五级费率映射、管理员设置等级接口/页面、按满意度+交易额动态调级（建议定时任务，周期与阈值需明确）。
   - `review` 表存在但无代码：需实现买家→商家（文字+五星、服务态度）、商家→买家，分别以 `review_type` 区分；写入后重算商家好评率/满意度，并作为排序字段。
7. **E4/E5/E6 销量/好评率排序与排序 UI**：后端新增 `sales_desc`、`rating_desc`（需聚合 review 或冗余好评率字段），前端增加排序下拉；`E3` 价格排序需前端接现有参数。

---

## 五、无法确认功能（缺证据及验证方式）

1. **A3/A5/A7/B9/C11 的真实运行证据**：代码闭环，但本轮未执行测试/联调。验证方式：按第八节用例逐条执行，记录 HTTP 状态、数据库前后快照。
2. **B4“使用说明/尺寸/新旧程度”语义覆盖度**：`description` 可充当使用说明、`condition_level` 充当新旧，但“尺寸/规格”无字段，**无法确认为完整实现**。验证方式：对照老师文档字段逐项核对页面与 DTO。
3. **B8“已出售”浏览**：无 `SOLD` 状态，无法确认老师所指“已出售商品”如何呈现。需与老师/需求确认口径后再实现。
4. **C13 现有商家 `fee_rate=0.0500`**：数据库历史数据与五级费率不一致，无法确认是测试数据还是业务约定；不得直接改库。验证方式：只读查询各商家 level 与 fee_rate 分布，记录后由修复阶段制定迁移方案。
5. **图片“真实上传保存”**：当前仅有 URL 入参，无文件存储证据，无法确认满足“上传”要求。
6. **测试证据有效性**：仓库内 `OrderPaymentSafetyTest`、`SettlementServiceTest` 等为历史通过，本轮未重跑；不得表述为“本轮已验证”。

---

## 六、缺口优先级

### P0（直接影响老师必选功能验收）
1. A1 注册图片验证码（随机、一次性、过期、错误校验）。
2. A2 用户城市/性别/16 位银行账号字段与校验。
3. A4 商家姓名/性别/手机号/银行账号 + 营业执照/身份证真实上传。
4. A8 管理员用户列表“查看+修改+删除”。
5. C4/C5/C6 24 小时退货（后端时间校验）+ 商家审核。
6. C8 管理员给指定用户充值（ADMIN 鉴权 + 流水）；关闭/隔离任意用户自助充值。
7. C12 7 天自动确认（真实调度）。
8. D2 五级费率精确映射 + D3 管理员设置等级（结算必须按等级费率）。
9. B6/B7 买家文字+五星评价、服务态度评价；D5/D6 商家评价买家与好评率。

### P1（核心交易与资金业务缺失）
1. C9/C10 积分累计与抵扣（余额、并发、事务）。
2. C13 结算费率与等级一致性校验（含历史数据处置方案）。
3. B4 原价/折扣价/尺寸字段与下单取价规则。
4. B2 店铺维度展示与店铺商品页。
5. C7 钱包前端页面与流水展示（后端已有）。
6. D4 满意度+交易额动态调级（依赖评价与交易额统计）。

### P2（配套管理与展示）
1. E4/E5/E6 销量/好评率排序与排序 UI。
2. B8 已出售/已下架浏览口径与页面。
3. A7 `user_audit` 审核流水写入。
4. B9/A5 审核记录与商家等级变更记录展示（管理端可追溯）。
5. A6 角色矩阵文档与测试；若采用 `role=MERCHANT` 需全链路兼容改造。

---

## 七、两天实施计划（按真实依赖排序）

### Day 1（P0 数据与权限底座）
1. **数据库变更（仅新增脚本，不在开发库执行）**：新增 `sql/s3-feature-migration.sql`，为 `sys_user` 增 `city/gender/bank_account`，为 `merchant` 增 `real_name/gender/phone/bank_account`；评估 `bank_account` 唯一性与长度。
2. **A1 验证码**：新增 `CaptchaService`（内存/Redis 一次性存储）+ `CaptchaController`；`UserService.register` 增加验证码参数校验；`RegisterView` 增加图片与刷新。
3. **A2/A4 资料与上传**：扩展 DTO/Entity/Response；新增 `FileUploadController`（类型白名单、大小上限、随机文件名、禁止路径穿越）；商家申请页改为上传组件；管理员审核页展示图片。
4. **A8 用户管理**：新增管理员修改/删除接口（白名单、外键冲突处理），前端全量列表与操作；删除前校验订单/钱包/商家引用。
5. **C8 充值**：新增管理员充值接口与页面（目标用户、金额、流水、前后余额），复用 `walletMapper.addBalance` 与 `wallet_record`；同时限制 `/wallet/recharge`（建议仅 ADMIN 或仅 test profile）。
6. **B6/B7 + D5 评价基础**：新增 review Entity/Mapper/Service/Controller；买家评价（订单项、仅已完成、一次性、五星+文字+服务态度），商家评价买家（review_type 区分）；写入后重算商家满意度。

### Day 2（P0 交易规则 + P1 展示）
1. **C4/C5/C6 退货**：基于 `return_request` 实现申请（后端校验 `completed_at + 24h`）、商家审核、退款/库存策略；前端订单详情与商家订单页入口。
2. **C12 自动确认**：`@EnableScheduling` + 每日/每小时任务扫描 PAID 超 7 天，复用 `MerchantOrderService.confirmReceipt` 的核心结算；幂等与日志。
3. **D2/D3 等级费率**：新增等级策略类与管理员设置等级接口/页面；结算按等级费率校验/推导；输出历史 `fee_rate` 数据核对报告（不直接改库）。
4. **C9/C10 积分**：支付成功后累计积分；下单/支付支持积分抵扣（100:1），校验可用积分、事务与并发。
5. **B4/B2/E4-E6**：商品字段与店铺展示；销量/好评率排序及前端排序下拉。
6. **回归与验收**：按第八节执行，重点回归支付/结算/订单状态/库存。

**复用与影响**
- 可复用：`WalletService.lockWallet/deductBalance`、`SettlementService`、`OrderService.payOrder` 的事务与锁序、`ProductService` 查询构造、`TestDatabaseGuard` 测试基座。
- 必须新增：验证码、上传、评价、退货、积分、等级策略、调度、管理员充值与用户管理接口。
- 高风险影响：`payOrder` 加积分/抵扣会改变资金链路，必须维持“订单→钱包→平台”锁序与幂等；结算改费率来源会影响 `SettlementServiceTest`；用户/商家表加列会影响所有 Entity 与响应 DTO。

---

## 八、最终验收方案（逐项可执行）

> 统一前置：后端 8080、前端 5173、MySQL 测试库 `campus_second_hand_test`；每条记录请求/响应与数据库前后快照；禁止用开发库订单 254/255。

### A 组
1. **A1 验证码**：打开注册页→验证码图片随机且可刷新；错误验证码注册→400；正确验证码注册→201；同一验证码二次使用→400；等待过期→400。
2. **A2 资料**：注册填写城市/性别/16 位银行账号→保存成功；15/17 位或含字母→400；个人中心可见并可修改。
3. **A3 待审核登录**：新注册账号登录→400“尚未审核通过”；管理员审核 ACTIVE 后登录→200 且有 token；REJECTED 登录→400。
4. **A4 商家资料**：上传营业执照/身份证图片→文件落盘且返回 URL；填写姓名/性别/手机/银行账号→提交成功；缺必填→400；URL 不能代替上传（检查磁盘文件存在）。
5. **A5 商家审核**：未审核商家访问发布商品→业务拒绝；APPROVED 后可发布；REJECTED 后不可使用。
6. **A6 角色**：USER 访问 `/admin/users`→前端拦截且后端 403；ADMIN 访问商家发布→拒绝；商家访问他人商品操作→403。
7. **A7 用户审核**：待审核列表仅 PENDING；审核后状态变更；重复审核→400。
8. **A8 用户管理**：管理员全量列表可见；修改姓名/手机→生效；删除无关联用户→成功；删除有订单用户→明确拒绝且数据不变。

### B 组
1. **B1**：商家发布→PENDING；管理员通过→APPROVED；上架→ON_SALE；下架→OFF_SALE；买家列表不再出现。
2. **B2**：商品列表/详情显示店铺名；店铺页仅该商家商品。
3. **B3/B4**：详情显示库存、销量、原价、折扣价、尺寸、成色、议价、说明、多图；下单金额取折扣价（若实现）。
4. **B5**：上传 3 张图→详情按顺序展示；第 11 张→400。
5. **B6/B7**：买家对已完成订单评价→五星+文字+服务态度；重复评价→400；商家详情可见评价与平均分。
6. **B8**：买家可切换“在售/已售出/已下架”并看到对应商品（按最终口径）。
7. **B9**：管理员审核通过/拒绝；重复审核→400；审核记录可追溯。

### C 组
1. **C1/C2**：购物车加入两个商家商品→一次下单生成 1 主单 + 2 子单，金额与明细正确。
2. **C3**：钱包充足支付→余额减、PAY 流水 1 条、平台入账 1 条、订单/子单 PAID、销量增加；余额不足→全部不变。
3. **C4/C5**：确认收货后 23:59 内申请退货→成功；24:00 后→400（以服务器时间与 `completed_at` 为准）。
4. **C6**：商家审核退货→通过/拒绝状态正确；未审核前不可退款。
5. **C7**：前端钱包页显示余额与流水；与数据库 `wallet/wallet_record` 一致。
6. **C8**：普通用户调用管理员充值接口→403；管理员给指定用户充值→目标余额增加、流水 1 条、操作者为管理员。
7. **C9**：支付 12.30 元→获得 12 积分；重复支付不重复累计。
8. **C10**：200 积分抵扣 2 元→实付减 2、积分减 200；积分不足/超额抵扣→400；并发抵扣不出现负积分。
9. **C11**：确认收货→商家钱包增加（订单额-手续费）、平台账户减少、结算记录与流水各 1；重复确认→400。
10. **C12**：构造 PAID 且 `paid_at` 超 7 天数据→调度执行后自动 COMPLETED 并结算；重复执行不重复结算。
11. **C13/D2**：分别以 level 1-5 商家结算 100 元→手续费 0.10/0.20/0.50/0.75/1.00 元；`fee_rate` 与等级不一致时按最终策略拒绝或纠正。

### D 组
1. **D1/D3**：管理员将商家设为 1-5 级→页面与数据库一致；非法等级→400。
2. **D4**：构造不同满意度/交易额→定时调级结果符合阈值；调级后新结算使用新费率。
3. **D5/D6**：商家评价买家→生成 review（review_type 区分）；好评率重算正确并影响商品排序。

### E 组
1. **E1**：搜索商品名片段→结果均包含关键词。
2. **E2**：列表包含多个商家商品，且能识别店铺。
3. **E3**：选择价格升/降序→顺序正确且分页稳定。
4. **E4**：选择销量排序→按 `sales` 降序。
5. **E5**：选择好评率排序→按真实评价聚合降序。
6. **E6**：排序下拉可切换并保持分页/筛选条件。

---

## 九、本轮停止说明

本文件仅完成核查与规格定义，未修改任何业务代码、配置、数据库或资金数据；未执行资金操作与全量测试。待审批后按 `tasks.md` 执行实现与验收。

---

## 十、批次 2 规格：A6 管理员指定用户充值 + A5 退货退款

> 适用范围：仅 A6、A5。不开发 A7/A8/A9。
> 批次 1（A1 验证码、A2 用户资料、A3 商家资料+上传、A4 管理员用户管理）已完成并验证，本轮不重复开发。

### 10.1 现状复核结论

- `POST /wallet/recharge` 仅凭登录 Token 给本人加余额，普通用户可调用，是必须关闭的资金越权入口。
- 钱包写操作已有 `walletMapper.selectByUserIdForUpdate`（行锁）、`addBalance`、`deductBalance`，`wallet_record.business_no` 已有唯一索引 `uk_wallet_business_no`，可直接作为幂等兜底。
- 订单结构：`orders`（主订单）→ `merchant_order`（商家子订单）→ `order_item`（订单明细）。
- `return_request` 表已存在且未被使用，外键为 `order_item_id`，因此退货处理单位定为**订单明细（order_item）**；商家审核归属通过 `order_item → merchant_order.merchant_id → merchant.user_id` 判定。
- 确认收货（`MerchantOrderService.confirmReceipt`）在同一事务内完成子订单 PAID→COMPLETED 与结算：平台收款 A，结算后平台出账 `seller_amount=S`（商家钱包入账 S），平台保留手续费 `fee_amount=F`，并写 `settlement_record`、`platform_flow(MERCHANT_SETTLEMENT)`、`wallet_record(MERCHANT_INCOME)`。
- 因此退货发生在“已确认收货、已结算”之后，退款不能只给买家加钱。

### 10.2 A6 管理员指定用户充值（决策完成）

**接口与权限**
1. 删除 `POST /wallet/recharge` 映射及 `WalletService.recharge(...)`，普通用户不再有任何自助充值入口（返回 404/405，由 Spring 处理）。
2. 新增 `POST /admin/wallet/recharge`（放在 `AdminController`，复用管理员鉴权口径）：
   - 请求体 `AdminRechargeRequest`：`targetUserId`（必填）、`amount`（必填，>0，最多 2 位小数，≤10000）、`requestNo`（必填，`[A-Za-z0-9_-]{8,40}`）。
   - 使用 `UserService.getCurrentUser(authorization)` 获取当前用户；`role != ADMIN` 抛 `ForbiddenException`（HTTP 403）；非 ACTIVE 同样拒绝。
   - 目标用户必须存在且 `status=ACTIVE`，否则 400。
3. 充值流水：`wallet_record.record_type = ADMIN_RECHARGE`，`amount` 为正数，`order_id = null`，`business_no = "ADMIN-RECHARGE-" + requestNo`，`description` 记录“管理员 {adminId}/{username} 为用户 {targetUserId} 充值”。
4. 幂等与事务：
   - 同一事务内：校验 → `getOrCreateWallet(targetUserId)` → 锁定目标钱包 → 查 `business_no` 是否已存在（存在则拒绝“重复的充值请求”）→ 插入 `wallet_record` → `addBalance` 并校验影响行数=1。
   - 并发重复请求由 `uk_wallet_business_no` 唯一索引兜底：插入冲突抛 `DuplicateKeyException`，转换为业务异常并整体回滚，余额与流水均不落地。
   - 金额/目标用户校验在写操作之前完成；任何一步失败，事务整体回滚。
5. 响应 `{success,message,data:{walletId,balance,updatedAt,targetUserId}}`。
6. 历史 `RECHARGE` 流水不修改、不删除；旧接口删除后不再产生新的 `RECHARGE`。

**前端**
- `api/adminUser.js` 新增 `rechargeUser(userId, {amount, requestNo})`。
- `AdminUsersView.vue` 全部用户列表新增“充值”按钮（仅管理员路由可见），弹窗输入金额，前端生成 `requestNo = Date.now()+随机串`，提交后刷新列表并提示目标用户新余额。
- 普通用户前端无任何充值入口；权限最终由后端 403 保证。

**测试（MockMvc + 测试库）**
- 普通用户调用 → 403，目标余额与流水不变。
- 管理员充值 → 200，目标钱包余额增加、流水 1 条且类型/金额/业务号正确。
- 同一 `requestNo` 重复提交 → 400/业务拒绝，余额只增加一次、流水仅 1 条。
- 目标用户不存在/非 ACTIVE → 400，无资金变化。
- 金额 0、负数、三位小数、超上限 → 400，无资金变化。
- 测试类：`AdminWalletRechargeTest`，前缀 `S3B2_`，`@ActiveProfiles("test")` + `@Import(TestDatabaseGuardConfig.class)`，并显式 `SELECT DATABASE()` 断言为 `campus_second_hand_test`。

### 10.3 A5 退货申请与商家审核（决策完成）

**处理单位与 24 小时口径**
1. 处理单位为 `order_item`（与 `return_request.order_item_id` 一致）；退款金额取该明细快照 `order_item.amount`。
2. 24 小时起点为**商家子订单确认收货时间 `merchant_order.completed_at`**（依据：批次 1 核查文档 C4/C5 已明确“基于子订单 completed_at”；主订单 `completed_at` 只在全部子单完成时才写入，不能代表本子单收货时间）。
3. 允许条件：子订单 `status=COMPLETED` 且 `completed_at` 非空，且服务器当前时间不晚于 `completed_at + 24h`（恰好 24:00 允许，超过即拒绝）。前端展示剩余时间仅作提示，后端强制校验。

---

## 十一、第九阶段规格：店铺主页 / 公开店铺评价 / 在售商品

> 目标：买家从商品卡片或商品详情进入商家店铺主页，查看商家公开资料、A8 等级、A9 口径信用统计、其他买家对商家的公开评价（分页）、该商家在售商品（分页）。
> 硬约束：费率 `fee_rate` 不对买家公开；不新增/修改表结构；不改 A8 费率/结算/调级、不改 A9 评价规则、不改订单/支付/退款、不改第七阶段原价与尺寸；禁止 Git 写操作与开发库业务数据写入；测试只用 `campus_second_hand_test`。

### 11.1 现状核查结论（开发前检查结果）

1. **评价方向（以现有代码为准，不按名称猜测）**
   - `ReviewService.TYPE_BUYER_TO_SELLER = "BUYER_TO_SELLER"`：买家评价商家，同时作为商品评价（`getProductReviews` 与 `rating_desc` 排序均使用该类型）。
   - `ReviewService.TYPE_MERCHANT_TO_BUYER = "MERCHANT_TO_BUYER"`：商家评价买家，仅用于买家信用统计（`/reviews/me/received?reviewType=`）。
   - 店铺公开评价只允许 `BUYER_TO_SELLER` 且归属商家由 `merchant_order.merchant_id` 判定；不得混入 `MERCHANT_TO_BUYER`。
2. **可复用统计/分页（`ReviewMapper`，不改口径）**
   - `selectMerchantReviews(merchantId, offset, size)`：JOIN `order_item/merchant_order/merchant/sys_user`，`review_type='BUYER_TO_SELLER' AND mo.merchant_id=?`，`ORDER BY r.created_at DESC, r.id DESC LIMIT`。
   - `countMerchantReviews(merchantId)`、`selectMerchantStats(merchantId)`（`VALID_CONDITION` = 排除对应订单明细存在 `APPROVED` 退货的评价）。
3. **不能直接复用的部分**
   - `GET /reviews/merchant/{merchantId}` 返回 `ReviewView`，含 `reviewerId/revieweeId/reviewType/merchantOrderId` 等内部字段，且未校验商家 `audit_status`，不满足公开接口字段最小化与商家状态校验要求。
   - `ReviewService.toSummary` 在有效评价为 0 时 `positiveRate=0`，与“无有效评价不得显示虚构 0 分”冲突，店铺接口需按 null 语义映射（统计 SQL 仍复用）。
4. **商家表字段**：`merchant` 仅 `id,user_id,shop_name,shop_description,id_card_image,business_license_image,real_name,gender,phone,bank_account,level,fee_rate,satisfaction_rate,created_at,audit_status`；**无头像字段、无 deleted 字段**。公开判定：记录存在且 `audit_status='APPROVED'`，否则 404。
5. **商品查询**：`ProductService.getOnSaleProducts` + `buildOnSaleWrapper`（`status='ON_SALE' AND deleted=0`）+ `applySort`（默认 `created_at DESC, id DESC`）+ 批量图片查询（无 N+1），已满足可见性与稳定排序；缺 merchantId 过滤与每页 50 上限。

### 11.2 后端变更（文件级、决策完成）

**新增 DTO**
1. `dto/ShopInfoResponse.java`（仅公开字段）：
   `merchantId, shopName, shopDescription, level, reviewCount, validReviewCount, positiveRate, satisfactionRate, averageRating, onSaleProductCount`。
   - `level` 取 `merchant.level`（A8 等级，只读）。
   - `positiveRate/satisfactionRate/averageRating` 在 `validReviewCount=0` 时为 **null**（JSON null，前端显示“暂无评价/暂无评分”），不得返回 0。
   - **禁止字段**：`feeRate`、`userId`、`realName`、`gender`、`phone`、`bankAccount`、`idCardImage`、`businessLicenseImage`、`auditStatus`、`createdAt`。
   - `shopDescription` 为 null/空白时原样返回 null，由前端显示“暂无店铺简介”。
2. `dto/ShopReviewView.java`：
   `id, reviewerName(服务端脱敏), rating, content, createdAt, productId, productName, valid, refunded（= !valid）`。
   - 脱敏规则：`username` 长度 ≤1 → `"匿名用户"`；否则首字符 + `"***"`（不返回 `reviewerId/revieweeId/reviewType/merchantOrderId/merchantId`）。
   - `productId/productName` 来自同一 SQL 的 `order_item` 快照，不逐条查订单/商品。
3. `dto/ShopReviewPageResponse.java`：
   `list, total, page, size, totalPages, reviewCount, validReviewCount, positiveRate, satisfactionRate, averageRating`（统计字段与店铺信息同口径，供评价区展示）。

**新增 Service：`service/ShopService.java`**
4. `requirePublicMerchant(Long merchantId)`：
   - `merchantId == null || <= 0` → `NotFoundException("店铺不存在或暂未开放")`；
   - `merchantMapper.selectById` 为 null 或 `audit_status != 'APPROVED'` → 同一 `NotFoundException`（不泄露审核状态差异）。
5. `getShopInfo(Long merchantId)`：`requirePublicMerchant` → `ReviewMapper.selectMerchantStats` → 映射 `ShopInfoResponse`（valid=0 时三统计为 null）→ `productMapper.selectCount(status='ON_SALE' AND deleted=0 AND merchant_id=?)` 得 `onSaleProductCount`。
6. `getShopReviews(Long merchantId, Integer page, Integer size)`：`requirePublicMerchant` → 归一化分页（page<1→1；size null/<1→10；size>50→50）→ 复用 `selectMerchantReviews/countMerchantReviews/selectMerchantStats` → 映射 `ShopReviewView`（`valid=false` 标 `refunded=true`，仍保留展示）。
7. `getShopProducts(Long merchantId, Integer page, Integer size)`：`requirePublicMerchant` → 调用 `ProductService.getShopProducts(merchantId,page,size)`（size 上限 50）。
8. 所有查询只读；不写任何评价、商品、商家、订单数据。

**修改 `service/ProductService.java`（增量，不改既有买家列表行为）**
9. `buildOnSaleWrapper` 增加 merchantId 重载：`buildOnSaleWrapper(Long merchantId, Long categoryId, String keyword, String conditionLevel)`，在 SQL 条件中追加 `merchant_id = ?`；原三参方法委托为 `null merchantId`，`GET /products` 行为不变。
10. 新增 `public ProductPageResponse getShopProducts(Long merchantId, int page, int size)`：
    - page<1 拒绝（400）；size 为空/小于1 按 10，超过 50 按 50 处理；
    - COUNT 与分页查询均带 merchantId 条件（数据库层过滤，不在前端过滤）；
    - `ORDER BY created_at DESC, id DESC`，`LIMIT offset,size`；
    - 复用现有批量图片查询，返回 `ProductPageResponse(page,size,total,totalPages,records[{product,imageUrls}])`。
11. 为消除重复，`getOnSaleProducts` 与 `getShopProducts` 共用私有 `queryOnSalePage(wrapper, sort, page, size)`；`/products` 的 100 上限、排序白名单与默认排序保持不变。

**新增 `controller/ShopController.java`（公开 GET，返回 `{success,message,data}`）**
12. `GET /shops/{merchantId}` → `getShopInfo`，message「查询店铺信息成功」。
13. `GET /shops/{merchantId}/reviews?page=&size=` → `getShopReviews`，默认 page=1、size=10。
14. `GET /shops/{merchantId}/products?page=&size=` → `getShopProducts`，默认 page=1、size=10。
15. 不新增/修改任何已有接口；异常由现有 `GlobalExceptionHandler` 转 404/400。

### 11.3 A9 统计口径（严格沿用）

1. 有效评价 = `BUYER_TO_SELLER` 且对应 `order_item` 不存在 `return_request.status='APPROVED'`（直接复用 `ReviewMapper.VALID_CONDITION`）。
2. 好评 = `rating >= 4`；好评率 = 好评数 / 有效评价数 × 100%（2 位小数）。
3. 满意度 = 有效评价平均星级 / 5 × 100%（2 位小数）。
4. `PENDING` 退货：仍属于有效评价（A9 原规则）；`REJECTED`：不排除。
5. 已通过退货的评价：列表保留展示并标“退款交易”，不计入好评率/满意度/平均星级。
6. 无有效评价：三个统计值返回 null，前端显示“暂无评分”，不显示 0 分。
7. 不修改、不删除、不重算任何历史评价记录；`merchant.satisfaction_rate` 字段不写。

### 11.4 前端变更（文件级）

1. 新增 `frontend/src/api/shop.js`：`getShopInfo(merchantId)`、`getShopReviews(merchantId,{page,size})`、`getShopProducts(merchantId,{page,size})`，复用 `api/request.js`。
2. 新增 `frontend/src/views/ShopView.vue`，路由 `/shops/:id`（`name:'shop'`）：
   - A 店铺信息：名称、简介（空→“暂无店铺简介”）、等级（如“Lv.3”）、好评率/满意度（null→“暂无评分”）、在售商品数量；**不渲染 fee_rate**。
   - B 店铺评价：星级、内容、时间（`utils/order.js#formatDateTime`）、商品名、`refunded` 标“退款交易”、独立分页（默认 10，size 选项 10/20/50）、空态“暂无评价”、独立 loading 与错误提示。
   - C 在售商品：复用 `ProductCard.vue`，独立分页与 loading，空态“该店铺暂时没有在售商品”，保留详情/购物车入口。
   - 切换评价页码只请求评价接口；切换商品页码只请求商品接口；互不影响。
   - 店铺不存在/未开放：整页错误态 + “返回上一页”。
   - 移动端断点适配，沿用现有布局风格。
3. `frontend/src/router/index.js`：新增 `/shops/:id`；将原 `/merchants/:id` 改为 `redirect` 到 `/shops/:id`（旧链接不 404，`MerchantReviewsView.vue` 文件保留不改）。
4. `components/ProductCard.vue`：新增“进店”入口，`@click.stop` 后 `emit('shop', product.merchantId)`，不改变原有 `view`/购物车行为。
5. `views/HomeView.vue`：监听 `@shop` → `router.push('/shops/'+merchantId)`；搜索/排序/分页逻辑不动。
6. `views/ProductDetailView.vue`：商家信息区按钮由“查看店铺评价”改为“进入店铺”，跳 `/shops/{product.merchantId}`；返回使用 `router.back()`。

### 11.5 后端自动化测试：`src/test/java/com/campus/backend/ShopPublicApiTest.java`

- 基座：`@SpringBootTest` + `@ActiveProfiles("test")` + `@Import(TestDatabaseGuardConfig.class)`，MockMvc；数据前缀 `S9_SHOP_`，`@BeforeEach/@AfterEach` 清理；只读断言针对开发语义，不写开发库。
- 17 项用例：
  1. 正常商家店铺信息（名称/等级/在售数量/统计一致）。
  2. 不存在商家 ID → 404 且无店铺数据。
  3. `audit_status=PENDING/REJECTED` → 404。
  4. 店铺评价只含 `BUYER_TO_SELLER`（拒绝 `MERCHANT_TO_BUYER` 混入）。
  5. 同一商家下商品评价即店铺评价，但其他商家评价不混入。
  6. `MERCHANT_TO_BUYER` 记录绝不出现在店铺评价。
  7. `APPROVED` 退货评价：列表保留且 `refunded=true`，`validReviewCount/positiveCount` 排除。
  8. `PENDING` 退货仍计入有效评价；`REJECTED` 不排除（A9 原规则）。
  9. 无评价商家：`positiveRate/satisfactionRate/averageRating` 为 null，列表空。
  10. 评价分页：默认 size=10、超 50 截断为 50、page<1 归一为 1。
  11. 评价排序稳定：`created_at DESC, id DESC`，分页无重复遗漏。
  12. 店铺商品仅本商家（`merchant_id` 过滤）。
  13. `PENDING/OFF_SALE/deleted=1` 不出现。
  14. 商品分页默认 10、最大 50、total/totalPages 正确。
  15. 无在售商品：空列表 + total=0。
  16. 公开响应不含 `feeRate/realName/phone/bankAccount/userId/reviewerId/revieweeId` 等字段（JSON 路径断言）。
  17. 异常参数（`merchantId` 非数字/负数、`size=abc`）→ 4xx，不 500。
- 回归：`ReviewTest`、`ProductPaginationTest`、`ProductSearchSortTest` 必须保持通过。

### 11.6 验证步骤（执行顺序）

1. `mvn -Dtest=ShopPublicApiTest test` → 17/17。
2. 回归：`mvn -Dtest=ReviewTest,ProductPaginationTest,ProductSearchSortTest test`。
3. `npm run build`（`frontend`）。
4. 真实前后端 HTTP：`GET /shops/{id}`、`/reviews?page=1&size=10`、`/products?page=1&size=10`、无效 ID（404）、翻页；只读，不改开发库数据。
5. 浏览器 E2E：首页商品卡片“进店”→ 店铺页 → 评价/商品各自翻页 → 商品详情 → 返回店铺；商品详情商家区进入店铺；移动端窄屏检查；控制台无错误。
6. 更新 `tasks.md` 阶段 9（T36–T45），逐项标注：未开始 / 开发中 / 代码完成 / 自动化测试通过 / HTTP 验证通过 / 浏览器端到端验证通过 / PM 验收通过（不勾选）。
7. 输出 16 项交付报告后停止。

### 11.7 需 PM 确认的默认决策（无阻塞，如无异议按此执行）

1. 商家公开判定：仅 `audit_status='APPROVED'`；其余（含 PENDING/REJECTED/不存在）统一 404「店铺不存在或暂未开放」。
2. 评价人脱敏：首字符 + `***`；长度 ≤1 显示「匿名用户」。
3. 无有效评价时好评率/满意度/平均星级返回 JSON null，前端显示「暂无评分」，不显示 0。
4. 店铺商品每页上限 50（`/products` 原 100 上限不变）。
5. 旧路由 `/merchants/:id` 302 式前端重定向到 `/shops/:id`，不删除旧页面文件。
6. 不新增 DDL、不新增索引（`review(order_item_id)`、`merchant_order(merchant_id)`、`product(merchant_id,status,deleted)` 已有可用索引，实测慢查询再单独提报）。

**申请接口**
- `POST /returns`，请求 `{orderItemId, reason}`（reason 1–1000 字）。
- 鉴权与校验顺序：
  1. 当前用户 ACTIVE；
  2. `order_item` 存在 → `merchant_order` 存在 → `orders` 存在；
  3. 主订单 `user_id == 当前用户`，否则拒绝“无权申请该订单退货”；
  4. 加锁顺序与确认收货一致：先 `orders` 行锁，再 `merchant_order` 行锁；
  5. 子订单必须 COMPLETED 且未超过 24h；
  6. 同一 `order_item_id` 已存在任意退货记录（PENDING/APPROVED/REJECTED）则拒绝“该订单商品已提交过退货申请”，防止重复申请；
  7. 插入 `return_request(status=PENDING, user_id=当前用户)`。
- 并发重复提交由子订单行锁串行化，第二个请求在锁释放后能看到已插入记录并拒绝。

**审核接口**
- `PUT /returns/{id}/audit`，请求 `{decision: APPROVED|REJECTED, remark}`。
- 鉴权：当前用户对应 `merchant` 记录且 `audit_status=APPROVED`；通过该退货的 order_item → merchant_order 校验 `merchant_id` 属于当前商家，否则 403/400“无权审核该退货申请”。
- 并发与重复审核：`return_request` 行锁 + 条件更新 `UPDATE return_request SET status=?, audit_time=?, merchant_remark=? WHERE id=? AND status='PENDING'`；影响行数≠1 即拒绝“该退货申请已审核”。
- 拒绝：`remark` 必填，写 `status=REJECTED`、审核时间与原因，不触达资金。
- 通过：先条件更新 PENDING→APPROVED，再在同一事务执行资金冲正；任一步失败整体回滚（状态回到 PENDING、资金不变）。

**审核通过的资金回退方案（基于现有支付/结算账务）**

设订单明细金额 `A = order_item.amount`，结算快照 `settlement_record` 必须存在且 `status=SETTLED`，并校验 `total_amount == A`、`fee_amount + seller_amount == A`；记 `S = seller_amount`，`F = fee_amount`。

| 步骤 | 操作 | 账户变动 | 流水 |
|---|---|---|---|
| 1 | 锁定商家钱包并扣减 S | 商家钱包 −S | `wallet_record(RETURN_CLAWBACK, −S, business_no=RETURN-CLAWBACK-{returnId})` |
| 2 | 平台账户 +S | 平台 +S | `platform_flow(RETURN_CLAWBACK, +S, balance_before/after)` |
| 3 | 平台账户 −A 退给买家 | 平台 −A | `platform_flow(RETURN_REFUND, −A, balance_before/after)` |
| 4 | 买家钱包 +A | 买家钱包 +A | `wallet_record(RETURN_REFUND, +A, business_no=RETURN-REFUND-{returnId})` |

净结果：买家回到支付前；商家回到结算前；平台净减少 F（退还手续费），资金守恒（`−A + S = −F`）。不修改 `settlement_record`、`platform_flow(MERCHANT_SETTLEMENT)`、`wallet_record(MERCHANT_INCOME)` 等历史记录；不修改商品库存/销量。

- 锁顺序：商家钱包 → 买家钱包（若与商家为同一用户则只锁一次）→ `platform_account(id=1)`；与结算“商家钱包→平台账户”保持一致，降低死锁概率。
- 余额不足：商家钱包不足 S 时抛业务异常，整个事务回滚，退货保持 PENDING，所有余额/流水不变；平台在 +S 后余额必然 ≥A（本单支付款曾入平台），仍用条件扣减做防御。
- 重复退款防护：`return_request` 行锁 + 条件状态更新 + 两条 `wallet_record.business_no` 唯一索引三重保护。
- 订单状态同步：某子订单全部 order_item 均为 APPROVED 时，子订单条件更新为 `REFUNDED`；全部子订单均为 REFUNDED 时主订单条件更新为 `REFUNDED`；部分退货时保持原状态，不改 `paid_at/completed_at`。
- 明确不做：不因退货恢复商品库存/销量（二手单件商品，且结算逻辑不含库存回滚）；不回写历史结算记录。

**查询接口（供前端查看）**
- `GET /returns/my?page&size`：买家查看自己的退货（含订单号、子单号、商品名、金额、状态、原因、商家备注、申请/审核时间）。
- `GET /returns/merchant?status&page&size`：商家查看自己店铺的退货申请。
- 列表只读，不改变资金。

**前端**
- 买家：`OrderDetailView.vue` 在 COMPLETED 且 24h 内的子订单明细上增加“申请退货”入口（弹窗填写原因），并显示该明细的退货状态；新增 `ReturnsView.vue` + `/returns` 路由用于查看退货记录。
- 商家：`MerchantOrdersView.vue` 增加“退货审核”页签，列出本店退货申请，通过/拒绝（拒绝必填原因）并刷新。
- 新增 `api/return.js`；`router/index.js` 增加路由与角色约束。

**数据库影响**
- 不新增/不修改表结构：复用现有 `return_request`（id/order_item_id/user_id/reason/status/merchant_remark/created_at/audit_time）与 `wallet_record.business_no` 唯一索引。
- 不执行 DDL，不修改开发库资金数据，不触碰订单 254/255 及子订单 292/293。

**测试（测试库 + 服务级事务验证）**
- `ReturnServiceTest`，前缀 `S3B2_RET_`，每例自建买家/商家/商品/主订单/子订单/明细/结算快照，结束后按外键顺序清理并恢复平台账户余额。
- 覆盖：24h 内申请成功；超过 24h 拒绝；非本人订单拒绝；非 COMPLETED 拒绝；重复申请拒绝；其他商家审核拒绝；审核通过后买家 +A、商家 −S、平台 −F 且三条流水正确；重复审核/重复通过不重复退款；拒绝需原因且资金不变；商家钱包不足时整体回滚（退货仍 PENDING、所有余额与流水不变）。
- 所有资金测试先 `TestDatabaseGuard.verify(dataSource)` 并 `SELECT DATABASE()` 断言为 `campus_second_hand_test`。

### 10.4 涉及文件清单（实现阶段）

后端新增：
- `dto/AdminRechargeRequest.java`、`dto/ReturnApplyRequest.java`、`dto/ReturnAuditRequest.java`、`dto/ReturnRequestResponse.java`
- `entity/ReturnRequest.java`、`mapper/ReturnRequestMapper.java`
- `service/ReturnService.java`、`controller/ReturnController.java`

后端修改：
- `controller/WalletController.java`（删除自助充值端点）、`controller/AdminController.java`（新增管理员充值端点）
- `service/WalletService.java`（删除 `recharge`，新增 `adminRecharge`）
- `mapper/MerchantOrderMapper.java`、`mapper/OrderMapper.java`（新增 REFUNDED 条件更新）
- 不改 `SettlementService`、`OrderService.payOrder` 的既有核心逻辑。

前端新增：
- `api/return.js`、`views/ReturnsView.vue`

前端修改：
- `api/adminUser.js`、`views/admin/AdminUsersView.vue`（充值入口）
- `views/OrderDetailView.vue`（申请退货+状态）、`views/merchant/MerchantOrdersView.vue`（退货审核）
- `router/index.js`（`/returns` 路由）

### 10.5 验证命令

- 编译：`mvn -q -DskipTests compile`（在 `backend/campus-backend`）
- 定向测试：`mvn -q -Dtest=AdminWalletRechargeTest,ReturnServiceTest test`（禁止全量）
- 前端构建：`pnpm build`（在 `frontend`）
- 如实区分 MockMvc/服务级测试与真实 HTTP 联调；本轮不做浏览器联调则明确写“未做”。

### 10.6 验收标准

1. 普通用户无法通过任何接口给自己加余额；管理员可指定 ACTIVE 用户充值且幂等。
2. 退货仅限本人、COMPLETED、确认收货 24h 内、同一明细一次；商家只能审核本店申请。
3. 审核通过完成买家退款、商家冲正、平台手续费回退，四类流水齐全且金额守恒；重复审核/重复退款被拒绝。
4. 任一步失败整体回滚；历史订单、结算、流水不被修改。
5. 定向测试真实通过（连接 `campus_second_hand_test`），前端构建通过；未做真实浏览器联调则如实说明。

## 十二、第十阶段规格：钱包余额与钱包流水页面

### 12.1 现状核查结论（开发前检查结果）

- 钱包读取链路：`WalletController`（`GET /wallet`、`GET /wallet/records`）→ `WalletService.getWallet/getRecords`。两者均只接受 `Authorization` 头，**没有任何 userId 入参**，userId 来自 `jwtUtil.getUserId(token)` 并回查 `sys_user`（必须 `ACTIVE`），不存在前端传 userId 的越权面。
- 余额：`GET /wallet` 返回 `{walletId, balance, updatedAt}`；首次访问按既有规则自动初始化钱包（余额 0），本阶段不改该规则、不新增 DDL。
- 流水：`GET /wallet/records?page&size` 返回 `{list:[{id,amount,recordType,description,orderId,createdAt}],total,page,size,totalPages}`；默认 `size=10`，`1..50` 之外抛 400；排序 `created_at DESC, id DESC`，分页在 SQL 层完成。
- 实际流水类型（以 `OrderService`、`SettlementService`、`ReturnService`、`WalletService` 写入代码为准）：
  | recordType | 来源 | 金额符号 | 中文展示 |
  | --- | --- | --- | --- |
  | `ADMIN_RECHARGE` | A6 管理员充值 | 正 | 管理员充值 |
  | `PAY` | 订单支付 | 负 | 商品消费 |
  | `MERCHANT_INCOME` | 商家结算入账 | 正 | 商家结算收入 |
  | `RETURN_REFUND` | A5 退货退款给买家 | 正 | 退货退款 |
  | `RETURN_CLAWBACK` | A5 退货冲正扣回商家 | 负 | 退货冲正扣回 |
  | 其他 | — | 按实际 | 其他资金变动（保留原始类型） |
- `wallet_record` **没有** balance_before/balance_after 字段（只有 `platform_flow` 有），因此前端不展示变动前后余额，也不自行推算。
- `wallet_record.business_no` 存在且唯一，可用于展示业务单号；本阶段只在只读 DTO 中补充该字段。
- 缺口：未登录/凭证无效时 `WalletController.extractToken` 与 `WalletService.getCurrentUserId` 抛 `IllegalArgumentException`，实际返回 400 而非 401；需改为 `UnauthorizedException`（仅认证语义，不触碰任何资金写入逻辑）。
- 前端：无 `api/wallet.js`、无钱包页面、无 `/wallet` 路由；`HomeView.vue` 顶部导航与 `ProfileView.vue` 可加入口；全站不存在普通用户自助充值入口。

### 12.2 后端变更（最小只读）

1. `service/WalletService.java`：`getCurrentUserId` 中“未提供 token / token 无效 / 用户不存在 / 状态异常”改抛 `UnauthorizedException`（403 语义不变），`getWallet`、`getRecords` 查询逻辑与资金写入方法（`adminRecharge`、`lockWallet`、`deductBalance`、`getOrCreateWallet`）**零改动**。
2. `controller/WalletController.java`：`extractToken` 缺少/格式错误时抛 `UnauthorizedException`；`handle(...)` 保留 400 业务异常分支。
3. `dto/WalletRecordResponse.java`：新增只读字段 `businessNo`，在 `getRecords` 映射时赋值；不新增表字段、不改表结构。
4. 不新增接口；不修改 A5/A6 任何写入路径。

### 12.3 前端变更（文件级）

- 新增 `frontend/src/api/wallet.js`：`getWallet()`→`GET /wallet`；`getWalletRecords({page,size})`→`GET /wallet/records`，均返回 `body.data`。
- 新增 `frontend/src/views/WalletView.vue`：
  - 余额区：真实余额两位小数、最近刷新时间、刷新按钮、移动端自适应；加载中/失败重试/未登录（路由守卫已拦截）。
  - 流水区：类型中文映射（未知→“其他资金变动”并展示原始类型）、收入/支出**文字+颜色**双重标识（正数“收入 +x.xx”，负数“支出 -x.xx”）、时间（`formatDateTime`）、业务说明、关联订单号、业务单号（有则展示）。
  - 分页：`el-pagination`，每页 10/20/50，默认 10，显示总数；空态“暂无钱包流水”；失败态重试。
  - 刷新时机：进入页面、手动刷新、`window` focus/visibilitychange 时重新请求；不按按钮改本地余额、无充值/提现/转账/改余额入口。
- 修改 `frontend/src/router/index.js`：新增 `/wallet`，`name: 'wallet'`，`requiresAuth: true`，`roles: [...LOGIN_ROLES]`。
- 修改 `frontend/src/views/HomeView.vue`：登录态导航新增“我的钱包”链接（所有登录角色可见）；不新增充值入口。
- 修改 `frontend/src/views/ProfileView.vue`：页头操作区新增“我的钱包”链接按钮。

### 12.4 后端自动化测试：`src/test/java/com/campus/backend/WalletQueryTest.java`

前缀 `S10_WALLET_`；`@ActiveProfiles("test")` + `@Import(TestDatabaseGuardConfig.class)`；JdbcTemplate 造用户/钱包/流水并在前后清理。14 个用例：

1. 本人余额查询成功（金额与库内一致）。
2. 本人流水查询成功（仅本人记录）。
3. 未登录访问 `/wallet` 与 `/wallet/records` 均 401。
4. URL 携带 `?userId=<他人>` 仍只返回本人余额（忽略入参）。
5. URL 携带 `?userId=<他人>` 仍只返回本人流水，不泄漏他人记录。
6. 普通用户 `POST /admin/wallet/recharge` → 403，余额与流水不变。
7. `ADMIN_RECHARGE` 流水类型、正金额、说明正确。
8. `PAY` 流水为负金额。
9. `RETURN_REFUND` 流水为正金额。
10. `MERCHANT_INCOME` 流水为正金额。
11. 分页：12 条记录 page=1/size=10 返回 10 条、total=12、totalPages=2；page=2 返回 2 条；size=51 → 400。
12. 同一 `created_at` 按 id 倒序稳定。
13. 空流水返回 `list=[]`、`total=0`。
14. 未知类型 `LEGACY_X` 原样返回且 200，不报错。

### 12.5 验证步骤

1. `mvn -q -Dtest=WalletQueryTest test`；再跑资金回归 `AdminWalletRechargeTest,ReturnServiceTest,OrderPaymentSafetyTest,SettlementServiceTest,AutoConfirmTest`。
2. `frontend` 下 `npm run build`。
3. HTTP 只读：无 Token 访问两接口须 401；不执行任何充值/支付/退款写操作，不读取或输出凭证。
4. 浏览器 E2E（真实前后端，需用户手动登录）：`/wallet` 余额、流水类型/方向、分页、空态、`?userId=` 篡改无效、移动端 376px、无自主充值入口；管理员用户管理页充值入口保持原状。
5. 更新 `tasks.md` T46–T57 状态并输出 15 项交付报告，停止等待 PM 验收。

### 12.6 明确不做

不新增/修改表结构；不改 A5/A6 资金规则；不加自助充值/提现/转账；不做积分体系；不提交 Git 写操作；不写开发库资金数据。
