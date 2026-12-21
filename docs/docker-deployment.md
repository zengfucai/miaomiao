# Docker 容器化部署与运维手册

## 1. 架构与约定

```text
本地开发 / GitHub 仓库
        │  git pull / docker compose up -d --build
        ▼
Ubuntu 服务器
├── /opt/projects/miaomiao     # 项目代码与 docker-compose.yml（可随时更新）
└── /data                      # 持久化业务数据（与代码完全分离）
    ├── mysql/                 # MySQL 数据目录
    ├── redis/                 # Redis AOF 数据目录
    ├── uploads/               # 用户上传文件挂载目录
    └── backups/               # 数据库备份
```

容器：

| 服务 | 镜像 | 端口 | 说明 |
|---|---|---|---|
| mysql | `mysql:8.0` | 仅容器网络 3306 | 不对公网暴露；首次启动自动执行 `database/migrations/V1~V8` |
| redis | `redis:7-alpine` | 仅容器网络 6379 | 开启 AOF 持久化，密码来自 `.env` |
| backend | 本地构建 `miaomiao-backend:1.0.0` | 仅容器网络 8080 | 多阶段 Maven 构建 + JRE 运行；健康检查 `/actuator/health/liveness` |
| frontend | 本地构建 `miaomiao-frontend:1.0.0` | 宿主机 `${HTTP_PORT}` → 容器 80 | 多阶段 Node 构建 + 官方 Nginx；静态资源 + `/api` 反代 + WebSocket |

说明：`mysqldump`/数据库初始化只在容器内部执行，所有基础镜像版本固定，不使用 `latest`。

## 2. 服务器基础环境（一次性）

支持 Docker 的 Ubuntu 22.04/24.04 服务器（KVM/裸金属；**不要使用无特权容器**，无 `CAP_SYS_ADMIN` 的容器内无法运行 Docker Engine）。

```bash
sudo apt-get update
sudo apt-get install -y ca-certificates curl gnupg git
# 安装 Docker Engine 与 Compose 插件（以 Docker 官方仓库为例）
sudo install -m 0755 -d /etc/apt/keyrings
curl -fsSL https://download.docker.com/linux/ubuntu/gpg | sudo gpg --dearmor -o /etc/apt/keyrings/docker.gpg
sudo chmod a+r /etc/apt/keyrings/docker.gpg
echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo $VERSION_CODENAME) stable" | sudo tee /etc/apt/sources.list.d/docker.list > /dev/null
sudo apt-get update
sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo systemctl enable --now docker
docker version && docker compose version
```

宿主机无需安装 Java、Maven、Node.js、MySQL、Redis、Nginx。

## 3. 首次部署

### 3.1 拉取代码与配置环境变量

```bash
sudo mkdir -p /opt/projects
sudo git clone https://github.com/zengfucai/miaomiao.git /opt/projects/miaomiao
cd /opt/projects/miaomiao
cp .env.example .env
```

编辑 `.env`，至少修改：

- `MYSQL_ROOT_PASSWORD`、`MYSQL_PASSWORD`、`REDIS_PASSWORD`、`MM_ADMIN_PASSWORD`
- `HTTP_PORT`（若更换对外端口）
- `SESSION_COOKIE_SECURE=true`（HTTPS 访问时；纯 HTTP 直连调试可临时设 `false`）

> 跨域来源默认写在 `application.yml` 中（匹配 `https://*.zengyu6239.cc.cd`），不需要在 `.env` 或服务器启动脚本里重复设置；只有需要临时覆盖时才设置 `CORS_ALLOWED_ORIGIN_PATTERNS`。

生成随机密码示例：

```bash
openssl rand -base64 24
```

### 3.2 数据目录权限

```bash
sudo mkdir -p /data/mysql /data/redis /data/uploads /data/backups
sudo chown -R 999:999 /data/mysql /data/redis
sudo chmod 600 /opt/projects/miaomiao/.env
```

### 3.3 构建并启动

```bash
cd /opt/projects/miaomiao
docker compose up -d --build
docker compose ps
```

首次启动流程：

1. MySQL 初始化 `/data/mysql`，自动执行 `database/migrations/V1~V8`（53 张表、种子数据）。
2. Redis 启动并校验密码。
3. 后端等待 MySQL、Redis 健康后启动，`DataInitializer` 自动创建超级管理员。
4. 前端 Nginx 等待后端健康后启动，对外监听 `${HTTP_PORT}`。

验证：

```bash
curl -fsS http://127.0.0.1:${HTTP_PORT:-26611}/ | head
curl -fsS -X POST http://127.0.0.1:${HTTP_PORT:-26611}/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"你的管理员密码"}'
```

## 4. 现有旧服务器数据迁移（MySQL）

**核心原则：先备份、再导入、验证成功后最后清理旧环境；不得覆盖或清空现有生产库。**

### 4.1 备份旧宿主机数据库

```bash
sudo mkdir -p /data/backups
# 旧宿主机 MySQL（根据实际情况调整账号/库名）
mysqldump -uroot -p --default-character-set=utf8mb4 --single-transaction --routines --triggers --events \
  miaomiao | gzip > /data/backups/miaomiao-pre-docker-$(date +%Y%m%d-%H%M%S).sql.gz
```

### 4.2 停止旧服务并释放端口

确认备份可解压、表数量正确后，按顺序停止旧前端 Nginx、后端 Java、旧 MySQL。迁移期间网站会短暂不可用。

### 4.3 导入 Docker MySQL

```bash
cd /opt/projects/miaomiao
docker compose up -d mysql redis
docker compose ps mysql

# 等待 mysql healthy 后导入（不会重建数据目录）
gunzip -c /data/backups/miaomiao-pre-docker-*.sql.gz | \
  docker compose exec -T mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 "$MYSQL_DATABASE"'
```

导入后启动全部服务并验证数据：

```bash
docker compose up -d --build
docker compose exec -T mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE" -e "SHOW TABLES; SELECT COUNT(*) AS users FROM sys_user;"'
```

### 4.4 用户上传文件

若旧环境存在上传文件目录，迁移到 `/data/uploads/`；容器通过 `${UPLOAD_DATA_DIR}:/data/uploads` 持久化挂载。

## 5. 日常更新与管理命令

```bash
cd /opt/projects/miaomiao

# 拉取最新代码并重新构建启动
git pull --ff-only
docker compose up -d --build

# 启停与重启
docker compose start
docker compose stop
docker compose restart
docker compose restart backend

# 查看状态与健康检查
docker compose ps
docker inspect --format '{{.State.Health.Status}}' $(docker compose ps -q backend)

# 查看日志
docker compose logs -f --tail=200
docker compose logs -f --tail=200 backend
docker compose logs -f --tail=200 frontend

# 进入数据库容器
docker compose exec mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"'

# 执行增量迁移（脚本幂等）
docker compose exec -T mysql sh -c 'for f in /migrations/V*.sql; do echo "RUN $f"; mysql -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 "$MYSQL_DATABASE" < "$f" || exit 1; done'
```

## 6. 数据库备份与恢复

### 备份

```bash
bash scripts/docker-backup.sh
# 默认输出到 ${BACKUP_DATA_DIR:-/data/backups}/miaomiao-时间戳.sql
```

也可手动：

```bash
docker compose exec -T mysql sh -c 'mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction --routines --triggers --events --set-gtid-purged=OFF --no-tablespaces "$MYSQL_DATABASE"' \
  > /data/backups/miaomiao-$(date +%Y%m%d-%H%M%S).sql
```

### 恢复

```bash
# 先备份当前库，再恢复
bash scripts/docker-backup.sh
bash scripts/docker-restore.sh /data/backups/miaomiao-YYYYMMDD-HHMMSS.sql
```

## 7. 迁移到新服务器

1. 新服务器安装 Docker Engine、Docker Compose 插件、Git、SSH。
2. 拷贝或重新克隆项目到 `/opt/projects/miaomiao`。
3. 拷贝 `.env`（真实密钥单独传输，不进 Git）。
4. 在旧服务器执行数据库备份；如果需要保持停机一致，停止写入后再备份。
5. 将备份文件与 `/data/uploads/` 迁移到新服务器 `/data/backups/`、`/data/uploads/`。
6. 新服务器创建 `/data/mysql`、`/data/redis`、`/data/uploads`、`/data/backups`，设置权限。
7. 启动 `docker compose up -d --build mysql redis`，导入数据库备份，再执行 `docker compose up -d --build`。
8. 验证首页、登录、接口、WebSocket 与关键业务数据；切换域名解析/反向代理。

## 8. 旧服务器环境清理原则

只有在**新容器环境验证通过、数据库备份完整、页面/接口/数据正常**并且得到确认后，再卸载旧环境。

可能涉及：Java/JDK、Maven、Node.js/npm、MySQL Server、Redis Server、Nginx，以及旧目录 `/var/www/miaomiao`、`/root/start-miaomiao.sh`、旧 jar/log/迁移脚本等。

禁止事项：

- 禁止删除旧数据库数据目录，除非已完成备份并确认迁移成功且明确授权。
- 禁止执行 `docker compose down -v`、`docker volume rm`、`docker system prune --volumes`。
- 禁止卸载容器镜像内部的软件。

## 9. CI/CD 扩展预留

当前采用“GitHub 保存代码与 Docker 配置、服务器 Git 拉取后 `docker compose up -d --build`”的标准化方式。后续可直接在 GitHub Actions 增加：

1. 自动测试
2. Docker Buildx 构建并推送镜像仓库（使用明确版本号/commit SHA）
3. SSH 到服务器执行 `git pull` 或 `docker compose pull && docker compose up -d`
4. 部署后健康检查与回滚