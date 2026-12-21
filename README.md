# 喵喵购物 MiaoMiao Shopping

前后端分离的电商系统：Spring Boot 3 + MySQL 8 + Redis + Vue 3 / Vite。

## 目录结构

```text
miaomiao/
├── backend/                 # Spring Boot 后端源码与 Dockerfile
├── frontend/                # Vue 3 前端源码、Dockerfile 与 Nginx 配置模板
├── database/migrations/     # V1~V8 幂等数据库迁移/初始化 SQL
├── docker-compose.yml       # MySQL / Redis / Backend / Frontend 统一编排
├── .env.example             # 环境变量模板（真实 .env 不提交）
├── scripts/                 # 数据库备份/恢复等辅助脚本
└── docs/docker-deployment.md # Docker 部署、迁移与运维手册
```

## Docker 快速开始（可迁移服务器）

服务器只需要 Ubuntu、Git、Docker Engine、Docker Compose 插件和 SSH，不需要安装 Java、Maven、Node.js、MySQL、Redis、Nginx。

```bash
git clone https://github.com/zengfucai/miaomiao.git /opt/projects/miaomiao
cd /opt/projects/miaomiao

cp .env.example .env
# 编辑 .env，至少修改数据库/Redis/管理员密码与域名配置
vi .env

mkdir -p /data/mysql /data/redis /data/uploads /data/backups
chown -R 999:999 /data/mysql /data/redis

docker compose up -d --build
docker compose ps
```

首次使用全新 `/data/mysql` 启动时，MySQL 容器会自动执行 `database/migrations/V1~V8`，创建 53 张表并初始化种子数据；后端启动时自动创建超级管理员账号（由 `.env` 中 `MM_ADMIN_USERNAME` / `MM_ADMIN_PASSWORD` 控制）。

访问 `http://服务器IP:${HTTP_PORT}`，或通过域名/反向代理接入。

## 常用运维命令

```bash
# 启动 / 更新（本地提交并 push 后，在服务器执行）
git pull --ff-only
docker compose up -d --build

# 停止（保留数据） / 重启
docker compose stop
docker compose restart

# 状态 / 日志
docker compose ps
docker compose logs -f --tail=200 backend
docker compose logs -f --tail=200 frontend

# 数据库备份
bash scripts/docker-backup.sh

# 恢复数据库（把备份文件恢复到容器内 MySQL）
bash scripts/docker-restore.sh /data/backups/miaomiao-YYYYMMDD-HHMMSS.sql
```

> 禁止执行 `docker compose down -v`、`docker volume rm`、`docker system prune --volumes` 等会删除业务数据的命令。

## 配置原则

- 所有域名、端口、数据库/Redis 连接、管理员密码均通过 `.env` 注入，不写入业务代码。
- 真实 `.env`、数据库文件、上传文件、日志、`node_modules`、`dist`、`target` 不提交 Git。
- 修改 `VITE_API_BASE_URL` 等前端构建参数后，需要重新执行 `docker compose up -d --build frontend`。

完整部署、数据迁移、备份恢复和新服务器迁移步骤见 [docs/docker-deployment.md](docs/docker-deployment.md)。