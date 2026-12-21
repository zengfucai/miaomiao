# 配置与部署说明（配置解耦）

本项目遵循「配置与业务代码分离」的长期架构约束：任何服务器地址、域名、IP、端口、WebSocket、文件/CDN 地址、数据库/Redis 连接、OAuth 回调等均不得硬编码在业务代码中，统一通过环境变量或配置文件注入。

## 1. 后端配置

配置文件位于 `backend/src/main/resources/`：

| 文件 | 用途 |
|---|---|
| `application.yml` | 公共配置，所有值支持 `${ENV:默认值}` 环境变量覆盖 |
| `application-dev.yml` | 开发环境（`SPRING_PROFILES_ACTIVE=dev`），默认本机 MySQL/Redis |
| `application-test.yml` | 测试环境（`SPRING_PROFILES_ACTIVE=test`） |
| `application-prod.yml` | 生产环境（`SPRING_PROFILES_ACTIVE=prod`），连接信息强制由环境变量注入，不提供弱密码默认值 |

主要环境变量（模板见根目录 `.env.example`、`backend/.env.example`）：

| 变量 | 说明 | 本地默认 |
|---|---|---|
| `SERVER_PORT` | 后端监听端口 | `8080` |
| `SPRING_PROFILES_ACTIVE` | 运行环境 profile | `dev` |
| `DB_URL` | 完整 JDBC 地址（优先） | 由 `DB_HOST/DB_PORT/DB_NAME` 组合 |
| `DB_HOST` / `DB_PORT` / `DB_NAME` | 数据库地址、端口、库名 | `localhost` / `3306` / `miaomiao` |
| `DB_USERNAME` / `DB_PASSWORD` | 数据库账号密码 | 本地开发默认值 |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | Redis 连接 | `localhost` / `6379` / 本地默认 |
| `CORS_ALLOWED_ORIGIN_PATTERNS` | 可选覆盖；默认值在 `application.yml`，允许本机及 `https://*.zengyu6239.cc.cd` | 代码默认值 |
| `WS_ALLOWED_ORIGIN_PATTERNS` | WebSocket 允许的 Origin，英文逗号分隔 | `*` |
| `SESSION_COOKIE_SAME_SITE` / `SESSION_COOKIE_SECURE` | 会话 Cookie 策略 | `lax` / `false` |
| `MM_ADMIN_USERNAME` / `MM_ADMIN_PASSWORD` | 首次初始化超级管理员 | 本地开发默认 |
| `MANAGEMENT_ENDPOINTS_EXPOSURE` | Actuator 暴露端点（逗号分隔） | `health,info` |
| `MANAGEMENT_HEALTH_SHOW_DETAILS` | 健康检查是否展示依赖明细 | `never` |
| `LOG_LEVEL_APP` | 业务包日志级别 | `INFO` |

`CorsConfig` 不再包含任何域名或 IP 字面量，只读取 `miaomiao.cors.allowed-origin-patterns`。普通域名配置默认写在代码配置文件中，**不需要在服务器启动脚本或部署环境变量里重复设置**；环境变量仅用于特殊情况下临时覆盖，且一旦设置就会覆盖代码默认值。

生产环境示例（仅示意，不要提交真实值）：

```bash
export SPRING_PROFILES_ACTIVE=prod
export SERVER_PORT=8080
export DB_HOST=127.0.0.1
export DB_PORT=3306
export DB_NAME=miaomiao
export DB_USERNAME=miaomiao
export DB_PASSWORD='<生产数据库密码>'
export REDIS_HOST=127.0.0.1
export REDIS_PORT=6379
export REDIS_PASSWORD='<生产 Redis 密码>'
export SESSION_COOKIE_SECURE=true
```

## 2. 前端配置

前端统一从 `frontend/src/config/index.js` 读取配置，业务代码禁止直接写地址或拼接 URL：

| 变量 | 说明 | 默认 |
|---|---|---|
| `VITE_API_BASE_URL` | API 基础地址；同域部署用 `/api` | `/api` |
| `VITE_WS_BASE_URL` | WebSocket 基础地址；留空时按 `VITE_API_BASE_URL` 自动推导（相对 `/api` 时连接同域 `/api/ws/chat`，复用既有反向代理） | 空 |
| `VITE_FILE_BASE_URL` | 文件/CDN 基础地址；留空按同域相对路径 | 空 |
| `VITE_APP_BASE_PATH` | 站点部署基础路径（子目录部署用） | `/` |
| `VITE_APP_TITLE` | 应用标题 | `喵喵购物` |
| `VITE_API_TIMEOUT` | 请求超时（毫秒） | `15000` |
| `VITE_DEV_HOST` / `VITE_DEV_PORT` | Vite 开发服务器 | `localhost` / `5173` |
| `VITE_API_PROXY_PREFIX` / `VITE_API_PROXY_TARGET` | 开发代理前缀与后端地址 | `/api` / `http://localhost:8080` |

- `frontend/.env.development`、`frontend/.env.production` 可提交，保存非敏感默认值。
- 本地个人覆盖使用 `.env.local` 或 `.env.*.local`（已被 `.gitignore` 忽略）。
- 模板见 `frontend/.env.example`。
- 图片等文件资源统一通过 `resolveFileUrl()` 处理；WebSocket 地址通过 `resolveWsUrl()` 生成。
- 后端同时注册 `/ws/chat` 与 `/api/ws/chat`：使用独立 WS 域名/路径时在 Nginx 为 `/ws/` 增加 `proxy_http_version 1.1; proxy_set_header Upgrade $http_upgrade; proxy_set_header Connection "upgrade";`；复用 `/api` 代理时需将上述 Upgrade 头加入 `/api/` location。若反向代理暂不支持 Upgrade，前端聊天页与未读角标会自动降级为 HTTP 轮询，不影响基本收发。

## 3. 冒烟脚本

`scripts/smoke-config.ps1` 集中管理 API 地址和 MySQL 连接，`smoke-phase1.ps1` ~ `smoke-phase5.ps1` 均通过 dot-source 复用它。可覆盖的环境变量：

`SMOKE_API_BASE_URL`、`SMOKE_MYSQL_EXE`、`SMOKE_DB_HOST`、`SMOKE_DB_PORT`、`SMOKE_DB_NAME`、`SMOKE_DB_USER`、`SMOKE_DB_PASSWORD`。

## 4. GitHub Actions 自动部署

`.github/workflows/deploy.yml` 中的服务器地址、端口、站点目录、启动脚本、前端构建变量均优先读取 GitHub **Variables**，未配置时沿用现有默认值；数据库迁移连接来自 **Secrets**。

| 类型 | 名称 | 说明 |
|---|---|---|
| Variable | `DEPLOY_SSH_HOST` / `DEPLOY_SSH_PORT` / `DEPLOY_SSH_USER` | 部署目标服务器 |
| Variable | `DEPLOY_WEB_ROOT` / `DEPLOY_START_SCRIPT` | 站点目录与启动脚本 |
| Variable | `FRONTEND_API_BASE_URL` / `FRONTEND_WS_BASE_URL` / `FRONTEND_FILE_BASE_URL` | 前端构建时注入的服务地址 |
| Variable | `BACKEND_SERVER_PORT` | 部署后健康检查访问的后端本机端口（默认 `8080`，需与后端实际监听端口一致） |
| Variable | `FRONTEND_APP_BASE_PATH` / `FRONTEND_APP_TITLE` / `FRONTEND_API_TIMEOUT` | 站点基础路径、标题、超时 |
| Secret | `SSH_PRIVATE_KEY` | 部署私钥 |
| Secret | `DB_HOST` / `DB_PORT` / `DB_NAME` / `DB_USER` / `DB_PASSWORD` | 自动迁移数据库连接 |

### 常见迁移场景

| 场景 | 需要修改的内容 |
|---|---|
| 更换服务器 IP / 域名 | 修改 GitHub Variable `DEPLOY_SSH_HOST`（前后端同域时前端无需改） |
| 更换后端 API 域名 | 修改 `FRONTEND_API_BASE_URL`（或 Nginx 反向代理 `/api`） |
| 修改服务端口 | 修改后端 `SERVER_PORT`，同步调整 Nginx 代理与 `VITE_API_PROXY_TARGET` |
| HTTP 切换 HTTPS | 配置证书，设置 `SESSION_COOKIE_SECURE=true`，将 `VITE_API_BASE_URL`/`VITE_WS_BASE_URL` 改用 HTTPS/WSS |
| 更换 CDN / 文件存储 | 设置 `VITE_FILE_BASE_URL` |
| 本地迁移到云服务器 | 配置 `.env`/环境变量中的数据库、Redis、端口、跨域来源即可，无需改业务代码 |