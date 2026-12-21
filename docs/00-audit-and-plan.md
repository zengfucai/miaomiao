# 喵喵购物（MiaoMiao Shopping）项目审计报告与实施计划

- 审计日期：2026-12-21
- 审计对象：`https://github.com/zengfucai/MiniStock`（本地克隆 `D:\DevelopmentEnvironment\JavaCode\MiniStock`）
- 当前代码基线：`9bed612 修复自动部署 pkill 误杀`（main 分支，工作区干净）
- 对应需求：阶段 0「项目审计与改造准备」

---

## 一、现有项目实际技术栈

| 层 | 现状 |
|---|---|
| 后端 | Java 17、Spring Boot 3.5.16、MyBatis 3.0.4（纯注解 Mapper）、MySQL Connector/J、spring-security-crypto（仅 BCrypt）、spring-boot-starter-validation |
| 认证 | HttpSession 手写登录态（`session.userId` / `session.role`），无 Security Filter 链，无统一拦截器 |
| 数据库 | MySQL 8，库名 `ministock`，7 张表：users / accounts / stocks / positions / trade_applications / trade_records / fund_records |
| 前端 | Vue 3.5 + Vite 7 + Vue Router 4 + Axios；无 Pinia、无 UI 组件库；4 个页面（Login/Register/UserHome/AdminHome），单文件 1000 行级 |
| 部署 | GitHub Actions（`.github/workflows/deploy.yml`）：Maven + npm 构建，SSH/SCP 上传到 `sg-sgp11.altare.global:26510`，替换 `/var/www/ministock` 并执行 `/root/start-ministock.sh` |
| Redis | 项目未引入，服务器/本机配置情况未知（本机 Docker Desktop 引擎未启动，暂不可用） |

## 二、代码审计结论

### 1. 可保留复用的基础设施
- Spring Boot 3.5 + Java 17 + MyBatis 注解 Mapper + MySQL 8 组合**已验证可运行，保留不换**（ORM 不改成 JPA）。
- BCrypt 密码哈希方式保留。
- Vue 3 + Vite + Vue Router + Axios 基础保留；构建脚本与目录结构（`frontend/`、`backend/`）保留。
- GitHub Actions「构建 -> SCP -> 远程替换 -> 重启」部署模式保留，更新为新项目产物。

### 2. 需要重构的模块
| 问题 | 处理 |
|---|---|
| 所有 Controller 手写 `Map` 响应、`try/catch RuntimeException` | 统一 `ApiResponse` + 全局异常处理 + 业务/401/403 分层异常 |
| 权限仅靠 `session.role == ADMIN` 零散判断；`UserController` 多个接口（`/api/user`、`/api/user/{id}/status`、`/api/user/{id}/balance`）**完全无鉴权**，可越权查看全部用户、修改他人余额和状态 | 重写：统一 `AuthInterceptor` + `@RequirePermission`，后端强制校验，数据按商家/店铺隔离 |
| 密码规则过弱（只校验长度 6），登录无日志 | 改为 8-32 位且含字母数字；新增 `sys_login_log` |
| 种子 SQL 明文 `admin/admin123` 且密码非 BCrypt | 改为启动时 `DataInitializer` 用 BCrypt 创建管理员，密码可通过环境变量覆盖 |
| 旧 SQL 有乱码（GBK 写入的股票名称） | 新库统一 utf8mb4 + utf8mb4_unicode_ci |
| 前端大量单文件硬编码、轮询 `/auth/me` 每 3 秒一次 | 引入 Pinia 管理登录态 + Element Plus 组件库；路由守卫按角色/权限跳转 |
| `frontend/node_modules`、`frontend/dist`、`.idea` 被提交进 Git | 补充 `.gitignore`，取消跟踪 `node_modules` |
| `com.ministack.Main` 与 `com.ministock.MiniStockApplication` 重复入口 | 重写为单一入口 `com.miaomiao.MiaoMiaoApplication` |

### 3. 需废弃的股票业务
`StockController/StockService/TradeController/TradeService/UserService(股票版)`、entity `Account/Stock/Position/TradeApplication/TradeRecord/FundRecord/User`、对应 Mapper、数据库 7 张旧表全部废弃。旧代码保留在 Git 历史中可追溯，旧库 `ministock` **未删除未修改**。

### 4. 数据库迁移方案
- 新建独立数据库 `miaomiao`，迁移脚本按版本存放于 `database/migrations/`，执行记录写入 `schema_migration` 表。
- **不覆盖**旧库 `ministock`；改造前已用 mysqldump 备份到 `backup/ministock-backup-20261221.sql`（已加入 .gitignore，不提交）。
- `V1__platform_phase1.sql`：阶段 1 的 12 张业务表 + 角色/权限/自营商家/自营店铺/系统配置种子数据，可重复执行（幂等）。
- 后续每个阶段新增 `V2__...`、`V3__...`，只增不删。

### 5. 改造风险
| 风险 | 应对 |
|---|---|
| 服务器路径仍为 `/var/www/ministock`、启动脚本名 `start-ministock.sh` | 部署工作流通过变量沿用旧路径，并自动把启动脚本里的旧 jar 名替换为新 jar 名；后续可在服务器改名为 miaomiao |
| 服务器 MySQL 需要手动建新库并执行迁移 | 文档写明步骤；部署工作流不自动改数据库 |
| 线上旧库数据（用户）无法直接复用 | 旧系统为股票业务，账号无业务价值，不迁移；如需保留可后续写一次性迁移 |
| Redis 本机 Docker 引擎未启动 | 阶段 1 不强依赖 Redis，权限实时查库保证一致性；后续阶段（会话/限流/购物车/聊天在线状态）接入，通过配置开关降级 |
| 支付/短信/对象存储/物流均需外部资质与密钥 | 按要求先完成接口、模拟环境与配置管理，并明确标记未接入 |

---

## 三、目标架构（模块化单体）

```
backend/src/main/java/com/miaomiao/
├── common/      统一响应、异常、分页、Web 工具
├── config/      CORS、拦截器注册、启动初始化
├── security/    AuthInterceptor、AuthContext、@PublicApi、@RequirePermission
├── user/        账号、角色、权限、登录日志、个人中心
├── merchant/    商家入驻申请与审核、商家主体
├── shop/        店铺、店铺员工 RBAC、店铺数据隔离
├── admin/       平台管理后台接口
└── audit/       操作审计日志
（后续阶段新增：catalog / inventory / cart / order / payment / delivery / aftersale / finance / promotion / review / chat / notice / platform）

frontend/src/
├── layouts/     MallLayout（商城前台）、MerchantLayout（商家后台）、AdminLayout（平台后台）
├── views/mall   Home/Login/Register/MerchantApply/Account
├── views/merchant  Workbench / ShopManage
├── views/admin  Overview/Users/Merchants/Shops/Roles/AuditLogs
├── stores/user.js（Pinia：身份、权限、店铺）
└── api/         http.js + index.js（按模块封装）
```

### 角色与权限模型（阶段 1 已实现）
- **平台角色**（`sys_role.scope=PLATFORM`，存于 `sys_user_role`，权限强制在后端校验）：
  - `SUPER_ADMIN` 超级管理员：全部平台权限
  - `PLATFORM_OPERATOR` 平台运营：总览、用户管理、商家审核、店铺管理、日志查看
  - `PLATFORM_FINANCE` 平台财务：总览、财务与提现管理、日志查看（财务接口在后续阶段落地）
- **会员身份**（`scope=MEMBER`）：`BUYER`（注册即得）、`MERCHANT`（入驻审核通过授予，同时保留 BUYER 购物能力）
- **店铺角色**（`scope=SHOP`，存于 `shop_staff`，授权范围绑定 `shop_id`）：
  `SHOP_OWNER`（全部）、`SHOP_PRODUCT`（商品+库存）、`SHOP_ORDER`（订单+发货+售后+客服）、`SHOP_FINANCE`（财务查看+财务操作）、`SHOP_SERVICE`（客服）
- 店铺数据隔离统一走 `ShopAccessService`：商家负责人可访问名下所有店铺；员工仅能访问被授权的在职店铺且需具备对应权限；其他人 403。

## 四、分阶段实施计划

| 阶段 | 内容 | 状态 |
|---|---|---|
| 0 | 审计、备份、新库与迁移机制、架构骨架 | ✅ 完成 |
| 1 | 注册登录、买家/商家身份、商家入驻审核、多店铺、员工 RBAC、平台后台基础 | ✅ 完成（见 `docs/phase1-delivery-report.md`） |
| 2 | 分类/品牌、SPU/SKU、实体与虚拟商品、商品审核、库存与预占流水、运费模板、卡密 | ✅ 完成（见 `docs/phase2-delivery-report.md`） |
| 3 | 商城前台：首页装修、分类、搜索、商品详情、店铺主页、购物车、响应式 | ✅ 完成（见 `docs/phase3-delivery-report.md`） |
| 4 | 交易与支付：多店铺购物车统一结算、总/子订单与快照、库存预占、模拟支付、线下转账 | ✅ 完成（见 `docs/phase4-delivery-report.md`） |
| 5 | 履约与售后：多包裹发货、物流、虚拟商品交付、自动确认收货、退款/退货/换货/平台介入 | ✅ 完成（见 `docs/phase5-delivery-report.md`） |
| 6 | 财务：佣金规则与快照、商家结算、提现、资金流水、对账 | ✅ 完成（见 `docs/phase6-delivery-report.md`） |
| 7 | 运营：平台/店铺优惠券与分摊、营销活动、评价、WebSocket 聊天、通知、首页装修、统计 | ✅ 完成（一期见 `docs/phase7-delivery-report.md`；二期 WebSocket 聊天与通知实时推送已完成并补充轮询降级） |
| 8 | 上线准备：权限/支付/并发库存/对账/备份恢复测试、部署验证、监控 | ✅ 完成（见 `docs/phase8-delivery-report.md`） |
## 五、长期架构约束：配置与业务代码解耦

- 所有环境相关地址（API Base URL、前后端域名、服务器 IP/端口、WebSocket、文件/CDN 地址、第三方接口、MySQL/Redis 连接、OAuth 回调等）统一通过环境变量或配置文件注入，禁止在业务代码中硬编码。
- 后端使用 `application.yml` + `application-{dev,test,prod}.yml`，敏感信息仅通过环境变量注入且不提交 Git。
- 前端使用 `VITE_*` 环境变量与统一配置模块 `frontend/src/config/index.js`，默认相对路径 `/api` 配合同域反向代理。
- 提供 `.env.example`、`backend/.env.example`、`frontend/.env.example` 模板；本地敏感覆盖文件 `.env.local` / `.env.*.local` 已被 `.gitignore` 忽略。
- 冒烟脚本与 GitHub Actions 部署参数同样环境变量化；详细说明见 `docs/configuration.md`。
- 后续所有新功能开发必须优先使用统一配置，并定期排查硬编码地址。
