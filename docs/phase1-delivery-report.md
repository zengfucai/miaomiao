# 阶段 1 交付报告：用户与权限体系

日期：2026-12-21

## 一、已完成功能

### 账号与身份
- 统一账号注册：用户名（4-20 位字母数字下划线）、密码（8-32 位含字母数字、BCrypt 存储）、昵称/手机/邮箱校验；注册身份可选买家或商家（商家天然具备买家能力）。
- 登录 / 登出：登录成功防会话固定（`changeSessionId`），记录登录日志（IP、UA、成功/失败原因）。
- 个人中心：查看资料、修改昵称/手机/邮箱、修改密码（校验原密码，修改后需重新登录）。

### 商家入驻与多店铺
- 任意登录用户可提交商家入驻申请（名称、主体类型、联系人、电话、证件号、说明）；同一用户仅允许一条待审核申请；已入驻不可重复申请。
- 平台审核：通过后创建商家主体、授予 `MERCHANT` 身份；驳回需填写原因；审核使用 `WHERE status='PENDING'` 条件更新，重复审核被拦截。
- 一个商家主体可创建多家店铺，新店铺默认 `PENDING` 待平台审核；商家负责人自动写入 `shop_staff` 成为 `SHOP_OWNER`。

### 店铺员工与 RBAC
- 负责人可邀请注册用户加入店铺并分配店铺角色（商品运营/订单履约/店铺财务/客服），可调整角色、移除/恢复员工，不可分配 `SHOP_OWNER`，不可修改负责人。
- 权限由后端强制校验；员工被移除后立即失去访问权限。
- 店铺角色与权限项全部落库（`sys_role` / `sys_permission` / `sys_role_permission`），平台可在角色权限页调整非超管角色权限。

### 平台管理后台
- 数据总览（用户、商家申请、店铺统计；明确标注交易指标口径待交易阶段接入）。
- 用户管理：分页搜索、启用/禁用（不能禁用自己/超管，超管不可禁用）、分配平台角色（仅超管可操作，至少保留一名超管）。
- 商家入驻审核、店铺管理（通过/驳回/暂停/关闭/恢复营业，自营店铺不可停用）。
- 角色权限配置、操作审计日志（谁、何时、对谁、做了什么、IP）、登录日志。

### 安全与审计
- `AuthInterceptor` 拦截 `/api/**`：未登录 401、无权限 403、统一 JSON。
- `@RequirePermission` 声明式权限；所有管理接口后端校验，前端隐藏按钮仅作体验优化。
- 店铺数据隔离集中在 `ShopAccessService`。
- 所有关键后台操作写入 `audit_log`；密码字段永不返回前端（`@JsonIgnore`）。

## 二、修改的文件与模块

- 数据库：新增 `database/migrations/V1__platform_phase1.sql`（新库 `miaomiao`，12 张表 + 种子数据）。
- 后端：新增 `com.miaomiao` 包下 common/config/security/user/merchant/shop/admin/audit 约 40 个类；移除 `com.ministock`、`com.ministack` 旧股票代码；`pom.xml` 更名 `miaomiao-backend:1.0.0` 并引入 Lombok；`application.yml` 指向新库。
- 前端：重写为 Pinia + Element Plus + 三套布局 + 11 个页面；移除旧股票页面；`vite.config.js` 增加 `/api` 代理；`index.html` 品牌更新。
- 部署：`.github/workflows/deploy.yml` 更新为新项目构建/上传/重启流程；新增根目录 `.gitignore`。
- 文档与脚本：`docs/00-audit-and-plan.md`、`docs/phase1-delivery-report.md`、`scripts/smoke-phase1.ps1`。

## 三、数据库变更

新建 `miaomiao` 库：`schema_migration`、`sys_user`、`sys_role`、`sys_permission`、`sys_role_permission`、`sys_user_role`、`merchant_application`、`merchant`、`shop`、`shop_staff`、`system_config`、`sys_login_log`、`audit_log`。旧库 `ministock` 未改动，已备份。

## 四、新增接口

| 模块 | 接口 |
|---|---|
| 认证 | `POST /api/auth/register`、`POST /api/auth/login`、`POST /api/auth/logout`、`GET /api/auth/me` |
| 个人 | `GET /api/user/profile`、`PUT /api/user/profile`、`PUT /api/user/password` |
| 入驻 | `POST /api/merchant/apply`、`GET /api/merchant/applications`、`GET /api/merchant/my` |
| 店铺 | `POST/GET /api/merchant/shops`、`GET/PUT /api/shops/{id}`、`GET /api/shops/{id}/roles`、`GET/POST /api/shops/{id}/staff`、`PUT/DELETE /api/shops/{id}/staff/{staffId}` |
| 平台 | `GET /api/admin/overview`、`GET /api/admin/users`、`PUT /api/admin/users/{id}/status`、`PUT /api/admin/users/{id}/platform-roles`、`GET /api/admin/roles`、`GET /api/admin/permissions`、`PUT /api/admin/roles/{id}/permissions`、`GET /api/admin/merchant-applications`、`POST /api/admin/merchant-applications/{id}/approve|reject`、`GET /api/admin/shops`、`POST /api/admin/shops/{id}/approve|reject`、`PUT /api/admin/shops/{id}/status`、`GET /api/admin/audit-logs`、`GET /api/admin/login-logs` |

## 五、测试结果

1. 后端集成测试 `Phase1IntegrationTest`（MockMvc + 真实 MySQL + 事务回滚）：**6/6 通过**
   - 注册参数校验与重复用户名；登录与商家双身份；未登录 401 与买家访问后台 403；
   - 商家入驻审核、重复审核拦截、未审核不能开店、多店铺创建；
   - 店铺员工邀请、权限细分拦截（无设置权限 403）、跨商家数据隔离 403、移除员工立即失效、平台审核幂等；
   - 平台运营与超管角色隔离、最后一个超管不可移除。
2. 编译打包：`mvn package` 成功产出 `miaomiao-backend-1.0.0.jar`；`npm run build` 成功产出 `frontend/dist`。
3. 真实 HTTP 冒烟（启动 jar 后 `scripts/smoke-phase1.ps1`）：**20 步全部符合预期**（401/403/审核幂等/邀请员工/越权拦截/审计日志），测试数据已清理。

## 六、当前存在的问题与未实现部分

- 本机 Docker Desktop 引擎未能启动，Redis 暂未接入；阶段 1 不依赖 Redis，后续在限流/会话/购物车/聊天阶段接入（预留配置开关，Redis 不可用时降级）。
- 平台财务权限项 `admin:finance:manage` 已预置，但对应财务接口在阶段 6 落地。
- 商品、库存、交易、支付、售后、结算、营销、评价、聊天、通知、首页装修等阶段 2-8 尚未开始。
- 服务器上的启动脚本 / nginx 站点目录仍为旧名称（工作流已兼容并自动替换 jar 名，后续可手动改名）。
- 图片上传（商品图/资质图/聊天图片）需要对象存储或服务器存储方案，暂用 URL 字段占位。

## 七、下一阶段计划（阶段 2：商品和库存）

分类/品牌管理 → SPU/SKU 模型（实体商品重量/尺寸/运费模板，虚拟商品卡密/兑换码/数字文件/权益）→ 商品审核流与审核记录 → 库存四类数量与流水、条件更新防超卖 → 运费模板（按件/按重量/地区/包邮）→ 卡密独立库存与唯一分配。