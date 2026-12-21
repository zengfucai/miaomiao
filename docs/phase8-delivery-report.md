# 阶段 8 交付报告（上线准备）

> 范围：监控与健康检查、请求追踪与访问日志、数据库备份/恢复脚本与演练、权限与登录安全自动化测试、部署前备份与部署后健康校验。支付幂等、并发库存、对账等由既有阶段测试持续覆盖。

## 一、监控与可观测性

### 1. Actuator 健康检查
- `backend/pom.xml` 新增 `spring-boot-starter-actuator` 与 `micrometer-registry-prometheus`。
- `application.yml` 新增 `management` 配置：
  - 默认仅暴露 `health,info`（`MANAGEMENT_ENDPOINTS_EXPOSURE` 可覆盖；需要 Prometheus 抓取时设为 `health,info,prometheus`）。
  - `MANAGEMENT_HEALTH_SHOW_DETAILS` 控制依赖明细（默认 `never`，避免匿名泄露内部信息）。
  - 开启 liveness/readiness 探针：`/actuator/health/liveness`、`/actuator/health/readiness`、`/actuator/health`。
- `info.app.name/version` 通过 `APP_VERSION` 注入。

### 2. 请求追踪与访问日志
- 新增 `config/RequestTraceFilter`：
  - 优先沿用请求头 `X-Request-Id`（≤64 字符），否则生成 16 位追踪 ID；
  - 写入响应头 `X-Request-Id` 与 MDC，日志格式输出 `[requestId]`；
  - 记录 `方法 路径 -> 状态码 (耗时ms)`，5xx 使用 ERROR 级别，`/actuator/*` 不刷访问日志；
  - 日志级别由 `LOG_LEVEL_APP` 控制。

## 二、数据库备份与恢复

### 1. 本地脚本
- `scripts/backup-mysql.ps1`：读取 `scripts/smoke-config.ps1` / 环境变量，调用 `mysqldump --single-transaction --routines --triggers --events` 生成带时间戳的 SQL 备份，输出大小与 SHA-256，并自动保留最近 14 份（备份目录 `backup/` 已在 `.gitignore` 中忽略）。
- `scripts/restore-mysql.ps1`：支持恢复到临时库做演练；默认拒绝覆盖原库，覆盖原库必须显式传入 `-AllowOverwrite`。

### 2. 演练记录
- 本地执行备份：生成 `backup/miaomiao-backup-20261221-001051.sql`（约 167 KB）。
- 恢复到临时库 `miaomiao_restore_test`，校验后删除临时库：
  - 表数量：源库 `53` / 恢复库 `53`；
  - `order_main`：源库 `7` / 恢复库 `7`；
  - `chat_message`：源库 `0` / 恢复库 `0`。
- 备份文件只包含业务表结构与数据，不包含 `CREATE DATABASE/USE`，可安全恢复到任意目标库名。

### 3. 生产自动备份
- `.github/scripts/apply-migrations.sh` 在执行迁移前自动 `mysqldump` 备份到 `/root/miaomiao-backups`（保留最近 7 份），备份失败则中止部署；`DB_BACKUP_DIR` 可覆盖目录。

## 三、安全与上线测试

新增 `Phase8ProductionReadinessTest`：
1. **权限矩阵**：
   - 16 个受保护接口未登录全部返回 401；
   - 买家访问 17 个平台后台接口（用户/角色/商家审核/店铺/日志/财务/支付审核/运营/商品审核）全部 403，写操作审批接口同样 403；
   - 买家访问店铺员工/财务/优惠券接口 403，创建店铺被拒；「我的店铺」仅返回空列表不泄露他人数据；
   - 买家访问/支付不存在或他人订单返回 404，避免订单探测。
2. **登录暴力破解限流**：基于 Redis，连续 5 次密码错误后锁定账号，第 6 次即使密码正确也返回限流提示；测试结束清理限流键。Redis 不可用时自动跳过该用例。
3. **监控与追踪**：`/actuator/health` 返回 `UP`；`X-Request-Id` 支持透传与自动生成。

既有覆盖继续有效：
- `Phase1IntegrationTest`：RBAC、越权隔离；
- `Phase4IntegrationTest`：模拟支付、重复支付拒绝、支付单/卡密不重复、线下转账驳回/重提/审核、超时取消；
- `InventoryConcurrencyTest`：30 线程并发预占不超卖、同业务单号幂等、卡密并发唯一分配；
- `Phase6IntegrationTest`：佣金/结算/提现/退款调整/对账平衡。

## 四、部署验证与监控告警入口

- `.github/workflows/deploy.yml`：
  - 新增 `BACKEND_SERVER_PORT`（GitHub Variable，默认 `8080`）；
  - 重启后端后轮询 `/actuator/health/liveness`（最多 60 秒），未通过时输出后端日志并让工作流失败；
  - 迁移前自动备份（失败即中止），降低数据库变更风险。
- 运维监控建议：
  - 外部存活探测：`GET /actuator/health/liveness`，期望 HTTP 200 且 `status=UP`；
  - 完整依赖健康：`GET /actuator/health`（含 DB/Redis，生产建议仅内网或加访问控制）；
  - 如需 Prometheus 抓取：设置 `MANAGEMENT_ENDPOINTS_EXPOSURE=health,info,prometheus`，抓取 `/actuator/prometheus`（不要直接暴露到公网）；
  - 日志按 `X-Request-Id` 聚合排查请求链路；定时执行/检查 `/root/miaomiao-backups` 备份产物。

## 五、验证结果

- `mvn -q -f backend/pom.xml -Dtest=Phase8ProductionReadinessTest test`：3/3 通过。
- `mvn -q -f backend/pom.xml test`：全量通过（含阶段 1~8 及并发测试）。
- 前端 `npm run build`：成功。
- 本地备份与恢复演练：通过（表数量、订单数一致）。
- GitHub Actions 自动部署：构建、迁移前备份、发布、健康检查全部通过（以最新一次 run 为准）。