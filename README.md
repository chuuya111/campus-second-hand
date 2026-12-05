# 校园二手交易平台

面向校园场景的二手商品交易平台，支持学生发布与购买闲置物品，覆盖“买家浏览下单 → 积分抵扣/钱包支付 → 商家发货 → 买家确认收货 → 平台结算”的完整链路，并提供商家入驻、商品审核、用户审核、分类管理、商家等级、钱包与积分、退货退款、评价等能力。

> 当前定位：课程作业与本地演示版本，仅适配本机前后端分离运行。未做远程部署、域名、HTTPS、容器化等生产化改造。

## 1. 技术栈

### 后端

| 组件 | 版本/说明 |
|---|---|
| Java | 17 |
| Spring Boot | 4.1.2 |
| MyBatis-Plus | 3.5.18（`mybatis-plus-spring-boot4-starter`） |
| MySQL | 8.0 |
| JWT | JJWT 0.12.6 |
| 密码加密 | spring-security-crypto（BCrypt） |
| 构建 | Maven Wrapper（`mvnw` / `mvnw.cmd`） |
| 其他 | Lombok、spring-boot-starter-validation、spring-boot-starter-webmvc |

### 前端

| 组件 | 版本 |
|---|---|
| Vue | 3.5.x |
| Vite | 7.3.8 |
| Element Plus | 2.14.x |
| Pinia | 3.0.x |
| Vue Router | 4.6.x |
| Axios | 1.21.x |
| dayjs | 1.11.x |
| 包管理 | pnpm（仓库提供 `pnpm-lock.yaml`） |

## 2. 已实现功能

### 2.1 用户端

- 注册：用户名、密码、姓名、手机、邮箱，注册时必须填写 4 位图片验证码（验证码一次性使用，失败后需刷新）。
- 登录与鉴权：JWT 登录；新注册用户状态为 `PENDING`，需管理员审核为 `ACTIVE` 后才能登录。
- 商品浏览：首页展示商品列表，支持关键词搜索、分类筛选、排序和分页。
- 商品详情与店铺主页：查看商品详情、店铺信息、店铺在售/已售/已下架商品与店铺评价。
- 购物车：加入购物车、修改数量、单条勾选/取消勾选、全选（仅针对当前可购买商品）、单条或批量删除，按勾选商品结算。
- 下单：购物车结算与“立即购买”两种方式。
- 订单：订单列表、订单详情、取消订单、删除订单（软删除）、确认收货。
- 支付：支持“积分抵扣 + 钱包余额支付剩余现金”，支付结果以服务端校验为准。
- 退货：在订单详情提交退货申请，在“我的退货”查看审核状态与退款结果。
- 评价：确认收货后评价商家/商品；个人中心可查看商家对自己的评价。
- 个人中心：修改个人资料（含头像图片地址）、修改密码、进入“我的钱包”和“我的积分”。
- 钱包：`/wallet` 页面查看余额与钱包流水（详见 2.4）。
- 积分：`/points` 页面查看积分账户、可用积分与积分流水。

### 2.2 商家端

- 商家入驻：普通用户提交商家申请（含身份证、营业执照、结算银行账号等资料），由管理员审核。
- 商品管理：发布商品、编辑商品、上架/下架、删除商品；编辑已上架商品需先下架，保存后重新提交管理员审核。
- 商家订单：查看本店订单列表与订单详情。
- 退货审核：查看本店退货申请并审核；审核通过后按结算快照完成退款与商家货款冲正。
- 评价管理：评价买家、查看买家对店铺的评价及满意度统计。
- 费率查看：商家订单页展示当前手续费率，费率由商家等级决定，商家不可自行修改。

### 2.3 管理员端

- 用户管理：待审核用户审核；全部用户查询、关键词筛选、编辑资料、删除用户、为指定用户充值。
- 商家管理：商家入驻审核；全部商家查询与筛选；商家等级调整（1–5 级）；查看调级历史；查看月度等级评估结果。
- 商品审核：审核商家提交的商品，通过后仍需商家自行上架。
- 分类管理：商品分类新增、编辑、启用/停用、删除。
- 评价管理：按评价类型（买家评价商家/商家评价买家）和有效性（有效/已退款无效）查询评价。
- 平台钱包：查看平台账户余额、手续费记录与平台资金流水。
- 订单管理：查看平台订单列表与订单详情，详情展示结算状态、费率、手续费与商家结算金额（取自结算快照）。

### 2.4 钱包与资金（重点说明）

- 钱包页面：路由 `/wallet`（页面 `WalletView.vue`），登录用户（USER/ADMIN）均可访问。
  - 展示当前余额：`GET /wallet`。
  - 展示钱包流水分页：`GET /wallet/records?page=&size=`，支持每页 10/20/50 条、手动刷新、页面重新获得焦点时自动刷新。
  - 流水类型包括：管理员充值、商品消费、商家结算收入、退货退款、退货冲正扣回。
- 用户自助充值：**没有**。普通用户端不提供充值按钮或充值接口，余额不足时需联系管理员充值。
- 管理员充值：管理员在“用户管理”页对指定用户充值，`POST /admin/wallet/recharge`，单次金额不超过 10000 元，请求携带 `requestNo` 做幂等控制，重复提交不会重复入账。
- 钱包支付：订单详情页读取当前钱包余额；支付时先使用积分抵扣，剩余现金从钱包扣除，最终金额与扣款结果由后端计算和校验。
- 退款：退货审核通过后按结算快照退回钱包，并写入退款流水；积分按规则返还或扣回。
- 平台钱包：管理员页面 `/admin/platform-wallet`，展示平台账户余额（`GET /admin/platform/wallet`）、手续费记录（`GET /admin/platform/fee-records`）与平台流水（`GET /admin/platform/flows`）。平台账户与管理员个人钱包相互独立。

### 2.5 积分

- 积分账户与流水：`/points` 页面只读展示，接口为 `GET /points`、`GET /points/records`。
- 积分抵扣：订单支付时可用积分抵扣现金，规则为 100 积分 = 1 元，使用数量必须为 100 的整数倍，抵扣后订单至少保留 0.01 元现金。
- 积分发放与回收：确认收货发放积分；订单支付扣减积分；退货退款时返还积分或扣回已发积分。

### 2.6 商家等级

- 等级为 1–5 级，对应手续费率约为 0.1%、0.2%、0.5%、0.75%、1%。
- 管理员可手动调级并填写原因；新商家及管理员调级后存在 90 天保护期。
- 系统按月度评估规则生成等级评估结果，管理员可查看评估结果与调级历史。

## 3. 环境准备

1. 安装 JDK 17，确认 `java -version` 输出 17。
2. 项目自带 Maven Wrapper，无需单独安装 Maven；首次构建需要联网下载 Maven 与依赖。
3. 安装 Node.js（建议 20 及以上）与 pnpm（`npm i -g pnpm`）。
4. 安装并启动 MySQL 8.0，默认端口 3306，准备可建库建表的账号。
5. 首次启动前端前执行 `pnpm install`，需要联网下载依赖。

## 4. 数据库创建与初始化

### 4.1 数据库名称

后端配置使用的数据库名称为 **`2024011474`**，对应 `backend/campus-backend/src/main/resources/application.properties`：

```properties
spring.datasource.url=jdbc:mysql://localhost:3306/2024011474?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true
```

如本机 MySQL 账号或端口不同，请同步修改 `spring.datasource.username`、`spring.datasource.password` 与 URL 中的端口。

### 4.2 创建数据库

```sql
CREATE DATABASE `2024011474`
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_ai_ci;
```

### 4.3 导入顺序（空库）

`sql` 目录中的脚本**没有** `USE` / `CREATE DATABASE` 语句，导入前必须先创建并选中 `2024011474` 数据库：

```bash
cd backend/campus-backend/sql

# 方式一：命令行显式指定数据库
mysql -h 127.0.0.1 -P 3306 -u root -p 2024011474 < schema.sql
mysql -h 127.0.0.1 -P 3306 -u root -p 2024011474 < init-data.sql
```

或在 MySQL 客户端中先执行：

```sql
USE `2024011474`;
SOURCE schema.sql;
SOURCE init-data.sql;
```

说明：

- `schema.sql`：创建 **21 张表**（主键、索引、唯一约束、外键、自增、默认值、utf8mb4）。脚本包含 `DROP TABLE IF EXISTS`，**只能导入新建的空库**。
- `init-data.sql`：写入 4 个基础商品分类和 1 条平台主账户占位记录（`platform_account` id=1，余额 0.00），可重复执行。
- **不要执行** `s3-*`、`s7-*`、`s11-*`、`s12-*`、`cart.sql`、`platform_flow.sql` 等历史迁移脚本。空库初始化只需要 `schema.sql` 与 `init-data.sql`；部分历史脚本含旧数据库名守卫，在 `2024011474` 上执行会主动中止。
- 21 张表：`cart`、`category`、`merchant`、`merchant_level_evaluation`、`merchant_level_history`、`merchant_order`、`order_item`、`orders`、`platform_account`、`platform_flow`、`points_record`、`product`、`product_audit`、`product_image`、`return_request`、`review`、`settlement_record`、`sys_user`、`user_audit`、`wallet`、`wallet_record`。

### 4.4 导入后检查

```sql
SELECT COUNT(*) FROM information_schema.tables
WHERE table_schema = '2024011474';          -- 应为 21

SELECT id, account_name, balance FROM platform_account;  -- 应为 1 行，余额 0.00

SELECT id, name, sort_order, status FROM category ORDER BY sort_order;  -- 应为 4 行
```

## 5. 后端启动

```bash
cd backend/campus-backend

# Windows
.\mvnw.cmd spring-boot:run

# macOS / Linux
./mvnw spring-boot:run
```

- 默认端口：`8080`。
- 数据库连接配置：`src/main/resources/application.properties`。
- 上传目录为相对路径 `uploads`，必须从 `backend/campus-backend` 目录启动，图片才会写入并映射到该目录。
- 快速检查：启动后访问 `http://localhost:8080/products?page=1&size=5`，应返回 JSON。

## 6. 前端启动

```bash
cd frontend
pnpm install
pnpm dev
```

- 开发服务器地址：`http://localhost:5173/`。
- 生产构建：`pnpm build`，输出到 `frontend/dist`（构建产物不随源码提交）。
- 前端 API 地址固定为 `http://localhost:8080`，配置文件为 `src/api/request.js`。

## 7. 访问地址

| 服务 | 地址 |
|---|---|
| 前端页面 | http://localhost:5173/ |
| 后端接口 | http://localhost:8080/ |

## 8. 管理员账号开通与演示准备

仓库不包含任何演示账号、管理员账号、密码或 Token。首次演示按以下步骤准备：

1. 启动后端与前端。
2. 通过注册页注册一个普通账号（注册后状态为 `PENDING`）。
3. 在数据库中执行（用户名替换为实际注册用户名）：

   ```sql
   UPDATE sys_user
   SET role = 'ADMIN', status = 'ACTIVE'
   WHERE username = '你的管理员用户名';
   ```

4. 退出并重新登录，即可看到管理员入口。
5. 由管理员审核其他演示账号与商家申请；如需演示支付，可在“用户管理”页为演示账号充值（单次不超过 10000 元）。

密码由部署者自行设置，本仓库不记录任何账号密码。

## 9. 常见启动问题

| 现象 | 排查方向 |
|---|---|
| 后端启动报数据库连接失败 | MySQL 是否启动、3306 是否被占用、`application.properties` 中的库名/账号/密码是否正确、`2024011474` 是否已创建 |
| 后端报“平台账户不存在，支付失败” | 未执行 `init-data.sql`，或 `platform_account` 缺少 id=1 记录 |
| 前端页面能打开但列表为空/请求失败 | 后端是否在 8080 启动；浏览器控制台是否有 CORS 或网络错误 |
| 登录提示账号不可用 | 新注册用户为 `PENDING`，需管理员审核为 `ACTIVE`；或账号密码错误 |
| 支付提示“钱包余额不足” | 普通用户没有自助充值入口，请管理员在“用户管理”页充值后再支付 |
| 上传图片后访问 404 | 是否从 `backend/campus-backend` 目录启动后端；`uploads` 目录是否存在且可写 |
| 8080 / 5173 被占用 | 关闭占用进程，或调整端口；修改端口时需同步修改前端 API 地址与后端 CORS 白名单 |
| SQL 导入报外键错误 | 先导入 `schema.sql`，再导入 `init-data.sql`；不要在已有数据的库上重复导入 schema |
| SQL 中文乱码 | 确认数据库与连接字符集为 `utf8mb4`，导入终端支持 UTF-8 |

## 10. 配置说明

| 配置 | 位置 | 说明 |
|---|---|---|
| 数据库地址/库名 | `backend/campus-backend/src/main/resources/application.properties`（`spring.datasource.url`） | 固定使用 `2024011474`，本机 `localhost:3306` |
| 数据库账号/密码 | 同上 | 默认 `root`、空密码，按本机 MySQL 实际账号修改 |
| JWT 密钥 | 同上（`jwt.secret`） | **仅用于本地演示**，不是生产密钥；正式部署必须替换为强随机值 |
| 图片上传目录 | 同上（`app.upload.dir=uploads`） | 相对启动目录；通过 `/uploads/**` 对外访问 |
| 上传大小限制 | 同上 | 单文件 2MB、单请求 3MB |
| 商家等级评估任务 | 同上 | 默认每月 1 日 04:30 执行 |
| 前端 API 地址 | `frontend/src/api/request.js`（`baseURL`） | 默认 `http://localhost:8080` |
| 跨域白名单 | `backend/.../config/WebCorsConfig.java` | 仅允许 `localhost/127.0.0.1:5173/5174` |

## 11. 目录结构

提交包解压后外层目录为 `campus-secondhand-submit/`，内部结构如下（GitHub 仓库根目录即从 `backend/`、`frontend/` 开始）：

```text
campus-secondhand-submit/
├─ README.md
├─ backend/
│  └─ campus-backend/
│     ├─ pom.xml
│     ├─ mvnw / mvnw.cmd
│     ├─ .mvn/wrapper/maven-wrapper.properties
│     ├─ src/main/java/com/campus/backend/
│     │  ├─ controller/  service/  mapper/  entity/  dto/
│     │  ├─ config/  exception/  task/  utils/
│     │  └─ CampusBackendApplication.java
│     ├─ src/main/resources/application.properties
│     ├─ sql/
│     │  ├─ schema.sql
│     │  ├─ init-data.sql
│     │  └─ （历史迁移脚本，仅供查阅，空库初始化不要执行）
│     └─ uploads/                # 运行图片资源
└─ frontend/
   ├─ package.json
   ├─ pnpm-lock.yaml
   ├─ vite.config.js
   ├─ index.html
   ├─ public/favicon.svg
   └─ src/
      ├─ main.js  App.vue
      ├─ api/  views/  components/  router/  stores/  styles/  utils/
```

## 12. 已验证与未验证事项

### 已验证

- 后端主代码编译：在最终提交目录执行 `mvnw.cmd compile -DskipTests`，编译成功（退出码 0）。
- 前端构建：执行 `pnpm build`，构建成功（退出码 0）。

### 未验证

- `schema.sql` / `init-data.sql` 在空库 `2024011474` 中的实际导入。
- 后端完整启动、接口联调与数据库读写。
- 浏览器端到端页面流程（注册、下单、支付、退款、评价等）。
- 自动化测试：测试源码未包含在提交包中，未执行。

## 13. 当前限制

- 普通用户没有自助充值入口，只能由管理员在“用户管理”页充值。
- 商家端订单详情不展示结算明细；结算金额、手续费与结算状态仅管理员订单详情可查看。
- 前端 API 地址固定为 `http://localhost:8080`，后端 CORS 仅放行本机 5173/5174，未适配远程部署。
- 路由没有 404 兜底页面，访问未知路径会显示空白。
- 没有独立商品列表页，商品列表位于首页。
- 未内置演示账号、管理员账号或默认密码。
- 前后端需分别启动，后端不托管前端构建产物。
- 图片保存在本地 `uploads` 目录，未接入对象存储或 CDN。
- 首次构建需要联网下载 Maven 与前端依赖。

## 14. 安全与演示说明

- `jwt.secret`、数据库空密码等均为本地演示配置，不适用于生产环境。
- 仓库不包含任何账号、密码、Token 或生产密钥。
- 请勿将本项目直接用于公网生产部署；如需部署，应替换 JWT 密钥、设置强数据库密码、限制 CORS 来源并启用 HTTPS。
