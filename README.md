# 校园二手交易平台

面向校园场景的二手商品交易平台，支持学生发布与购买闲置物品，覆盖“买家浏览下单 → 钱包支付 → 商家发货/买家确认收货 → 平台结算”的完整链路，并提供商家入驻、商品审核、用户审核与分类管理等后台能力。

> 当前定位：本地演示与课程交付版本。仅适配本机前后端分离运行，尚未做远程部署、域名、HTTPS、容器化等生产化改造。

## 1. 技术栈

### 后端

| 组件 | 版本 |
|---|---|
| Java | 17 |
| Spring Boot | 4.1.2 |
| MyBatis-Plus | 3.5.18 |
| MySQL | 8.0（导出验证版本 8.0.45） |
| JJWT | 随 pom 管理 |
| 构建 | Maven Wrapper（`mvnw` / `mvnw.cmd`） |

### 前端

| 组件 | 版本 |
|---|---|
| Node.js | 已在 24.3.0 验证（建议 20 及以上） |
| pnpm | 已在 10.18.2 验证 |
| Vue | 3.5.x |
| Vite | 7.3.8 |
| Element Plus | 2.14.x |
| Pinia | 3.0.x |
| Vue Router | 4.6.x |
| Axios | 1.21.x |

## 2. 环境准备

1. 安装 JDK 17，并确认 `java -version` 输出 17。
2. 项目自带 Maven Wrapper，无需单独安装 Maven。
3. 安装 Node.js（20+）与 pnpm（`npm i -g pnpm`）。
4. 安装并启动 MySQL 8.0，记住端口（默认 3306）与账号。

## 3. 数据库创建与 SQL 导入

详细说明（含校验 SQL、管理员开通、测试库区别）见
[`backend/campus-backend/sql/README.md`](backend/campus-backend/sql/README.md)。

简要步骤：

```sql
CREATE DATABASE `campus_second_hand`
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_ai_ci;
```

```bash
cd backend/campus-backend/sql
mysql -h 127.0.0.1 -P 3306 -u root -p campus_second_hand < schema.sql
mysql -h 127.0.0.1 -P 3306 -u root -p campus_second_hand < init-data.sql
```

- `schema.sql`：19 张表的完整结构（主键、索引、唯一约束、外键、自增、默认值、utf8mb4）。
- `init-data.sql`：4 个基础商品分类 + 平台主账户占位记录（余额 0.00），可重复执行。
- 不含任何用户、钱包、订单、资金流水、结算记录等业务数据。
- 管理员账号不预置，需按 `sql/README.md` 第 5 节手动开通。

## 4. 后端启动

```bash
cd backend/campus-backend
# Windows
.\mvnw.cmd spring-boot:run
# macOS / Linux
./mvnw spring-boot:run
```

- 默认端口：`8080`。
- 数据库连接配置位于 `src/main/resources/application.properties`。
- 启动成功标志：日志出现 `Started CampusBackendApplication`。
- 快速验证：浏览器访问 `http://localhost:8080/products?page=1&size=5` 应返回 JSON。

## 5. 前端启动

```bash
cd frontend
pnpm install
pnpm dev
```

- 开发服务器地址：`http://localhost:5173/`。
- 生产构建：`pnpm build`（输出到 `frontend/dist`）。

## 6. 访问地址

| 服务 | 地址 |
|---|---|
| 前端页面 | http://localhost:5173/ |
| 后端接口 | http://localhost:8080/ |

## 7. 角色说明

| 角色 | 说明 | 主要入口 |
|---|---|---|
| 普通用户（USER） | 注册后需管理员审核通过（状态 ACTIVE）才能登录；可浏览商品、加购物车、下单、支付、查看订单、确认收货、修改资料 | 首页、购物车、我的订单、个人中心 |
| 商家 | 已审核通过的普通用户提交商家入驻申请，管理员审核通过后成为商家；可发布商品、管理上下架、查看商家订单 | 商家入驻、我的商品、订单管理 |
| 管理员（ADMIN） | 审核用户、审核商家、审核商品、管理商品分类 | 用户审核、商家审核、商品审核、分类管理 |

## 8. 已完成的核心功能

- 用户注册、登录、JWT 鉴权；管理员审核用户后方可登录。
- 商品浏览、搜索、分类筛选、商品详情。
- 购物车增删改与下单。
- 订单创建、取消、钱包余额支付。
- 商家入驻申请与管理员审核。
- 商家发布/编辑商品、上下架、删除；管理员商品审核。
- 商家订单列表/详情；买家确认收货。
- 确认收货时在同一事务内完成平台结算与资金流水记录（后端能力）。
- 管理员商品分类管理（新增、编辑、启停用、删除）。
- 个人资料修改与密码修改。

## 9. 尚未完成或暂不支持

- 前端没有钱包页面：无法查看余额或充值（后端已有钱包余额/充值/流水接口，但前端未对接）。
- 结算结果没有前端展示；商家订单详情不显示结算记录。
- 仅支持本机运行：前端 API 地址固定为 `http://localhost:8080`，后端 CORS 仅放行本机 5173/5174，未适配远程部署。
- 无 404 兜底路由，输入未知路径会显示空白。
- 购物车不支持勾选/取消勾选，结算默认使用后端已选中的商品。
- 没有独立商品列表页，商品列表内嵌在首页。
- 管理员用户页仅展示待审核用户，无全量用户管理。
- 未内置演示账号、管理员账号或任何默认密码。

## 10. 常见启动问题

| 现象 | 排查方向 |
|---|---|
| 后端启动报数据库连接失败 | MySQL 是否启动、3306 是否被占用、`application.properties` 中的地址/账号是否正确、库是否已创建 |
| 后端报“平台账户不存在，支付失败” | 未执行 `init-data.sql`，或 `platform_account` 缺少 id=1 记录 |
| 前端页面能开但列表为空/请求失败 | 后端是否在 8080 启动；浏览器控制台是否有 CORS 或网络错误 |
| 登录提示账号不可用 | 新注册用户状态为 `PENDING`，需管理员审核为 `ACTIVE`；或账号密码错误 |
| 支付提示“钱包余额不足” | 演示账号钱包余额不足；当前前端没有充值入口，需由部署方预置演示余额 |
| 8080 / 5173 被占用 | 关闭占用进程，或按需调整端口（前端需同步修改 API 地址与后端 CORS） |
| SQL 导入报外键错误 | 先导入 `schema.sql` 再导入 `init-data.sql`；不要在已有数据的库上重复导入 schema |
| SQL 中文乱码 | 确认库/连接字符集为 `utf8mb4`，导入命令使用支持 UTF-8 的终端 |

## 11. 演示账号说明

仓库内不包含任何演示账号、管理员账号、密码或 Token。需要演示时：

1. 启动前后端。
2. 通过注册页注册账号（状态为 `PENDING`）。
3. 按 `sql/README.md` 第 5 节开通首个管理员（`UPDATE sys_user SET role='ADMIN', status='ACTIVE'`）。
4. 由管理员在页面审核其他演示账号与商家申请。

密码由部署者自行设置，本 README 不记录任何账号密码。

## 12. 配置项说明

| 配置 | 位置 | 说明 |
|---|---|---|
| 数据库地址/库名 | `backend/campus-backend/src/main/resources/application.properties`（`spring.datasource.url`） | 默认连接本机 `campus_second_hand` |
| 数据库账号/密码 | 同上（`spring.datasource.username` / `spring.datasource.password`） | 按本机 MySQL 实际账号填写 |
| JWT 密钥 | 同上（`jwt.secret`） | 当前为本地演示配置，正式使用前必须替换为强随机值；建议改为环境变量注入，修改后需重新登录 |
| 前端 API 地址 | `frontend/src/api/request.js` 的 Axios `baseURL` | 默认 `http://localhost:8080`，远程部署时需同步修改 |
| 跨域白名单 | `backend/.../config/WebCorsConfig.java` | 默认仅允许 `localhost:5173/5174` |
| 测试库配置 | `src/main/resources/application-test.properties` | 仅供自动化测试，指向 `campus_second_hand_test`，勿用于演示 |

## 13. 目录结构

```text
kaifa/
├─ backend/
│  └─ campus-backend/
│     ├─ src/main/java/com/campus/backend/
│     │  ├─ controller/      # HTTP 接口
│     │  ├─ service/         # 业务逻辑（订单、钱包、结算、审核等）
│     │  ├─ mapper/          # MyBatis-Plus Mapper
│     │  ├─ entity/          # 实体类
│     │  ├─ dto/             # 请求/响应对象
│     │  ├─ config/          # CORS 等配置
│     │  └─ utils/           # JWT 等工具
│     ├─ src/main/resources/ # application.properties、Mapper XML
│     ├─ src/test/           # 自动化测试与测试资源（勿用于演示）
│     └─ sql/                # schema.sql、init-data.sql、数据库说明
├─ frontend/
│  ├─ src/
│  │  ├─ api/                # Axios 接口封装
│  │  ├─ views/              # 页面
│  │  ├─ stores/             # Pinia 状态
│  │  ├─ router/             # 路由与权限守卫
│  │  └─ components/         # 通用组件
│  ├─ package.json
│  └─ vite.config.js
└─ README.md
```

## 14. 验证状态说明

本 README 中的启动步骤基于实际执行结果整理：

- 后端 `compile` 与实际启动成功（约 9.4 秒，端口 8080）。
- 前端 `pnpm build` 成功，`pnpm dev` 启动成功（端口 5173）。
- 已用真实浏览器打开首页与登录页，页面渲染与商品列表加载正常，控制台无阻断性错误。
- 已通过真实 HTTP 只读请求验证商品、分类接口。
- **未执行全量自动化测试**；`schema.sql` / `init-data.sql` 尚未在独立空库中实际导入验证，交付前请按 `sql/README.md` 执行一次空库导入核对。
