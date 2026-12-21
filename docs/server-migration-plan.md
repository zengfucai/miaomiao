# 服务器检查与旧环境迁移记录

## 1. 当前服务器检查结果（2026-12-21）

目标服务器：`root@sg-sgp11.altare.global:26510`

| 检查项 | 结果 |
|---|---|
| 系统 | Ubuntu 24.04.5 LTS |
| 运行形态 | 受限容器环境：PID 1 为 tini，无 systemd |
| 权限 | `CapEff=0`、`CapBnd=0`，`unshare -Ur` 失败、`mount` 失败、cgroup 只读 |
| Docker | 未安装，且当前实例无权限运行 Docker Engine |
| 宿主机运行环境 | Nginx 1.24.0（端口 80、26611）、Java 17 进程运行 `miaomiao-backend-1.0.0.jar`（8080）、MySQL 8.0.46（3306，`mysqld_safe` 启动） |
| 已安装软件 | `mysql-server 8.0.46`、`mysql-client 8.0.46`、`nginx 1.24.0`、`openjdk-17-jre-headless 17.0.21.1`；未安装 `git`、`maven`、`nodejs`、`npm`、`redis`、`docker` |
| Redis | 未安装，未监听 6379 |
| 数据库 | `miaomiao` 53 张表约 2.70 MB（1 个管理员）；`ministock` 7 张表约 0.27 MB |
| 最新全量备份 | `/root/miaomiao-backups/miaomiao-pre-docker-20261221-093330.sql.gz`（53 张表，已 gzip 校验）；`ministock-pre-docker-20261221-093330.sql.gz`；本地 `backup/` 目录已同步副本 |
| 历史备份 | `/root/miaomiao-backups/ministock-pre-rename-20261221-084050.sql` |

结论：当前服务器是**无特权容器**，缺少 `CAP_SYS_ADMIN`、无法创建 namespace/mount，也没有 Docker socket，无法在其内部安装或启动 Docker Engine。需要迁移到 **KVM/裸金属或支持 Docker 的容器实例** 后才能执行 `docker compose up -d --build`。

## 2. 迁移前必须保留的数据

- `miaomiao` 数据库全部 53 张表与现有业务数据（含 `sys_user` 管理员、商品/订单等数据）。
- 旧 `ministock` 数据库 7 张表：按要求保留，不做删除/覆盖。
- 现有备份文件 `/root/miaomiao-backups/` 与 `/root/legacy-ministock-backup/`。

## 3. 新 Docker 服务器迁移步骤

1. 在新服务器安装 Git、Docker Engine、Docker Compose 插件、SSH。
2. `git clone https://github.com/zengfucai/miaomiao.git /opt/projects/miaomiao`，复制 `.env.example` 为 `.env` 并配置真实密码与域名。
3. 创建 `/data/mysql`、`/data/redis`、`/data/uploads`、`/data/backups`。
4. 当前服务器已完成在线只读备份（无需停服），备份文件位于 `/root/miaomiao-backups/`，本地 `backup/` 也保留一份：

```bash
TS=20261221-093330
# miaomiao-pre-docker-$TS.sql.gz 已校验 gzip、包含 53 张表
# ministock-pre-docker-$TS.sql.gz 已校验 gzip
```

5. 启动新服务器 MySQL/Redis 容器，导入 `miaomiao` 备份，启动全部容器并验证：
   - 首页 `200`
   - `/api/auth/login` 使用原管理员账号登录成功
   - 数据表 53 张、关键表记录数一致
   - WebSocket `/api/ws/chat` 可连接（未登录返回 401 表示路由已生效）
6. 验证稳定后再停止并清理旧环境。

## 4. 旧环境清理清单（待新环境验证成功后确认执行）

### 可清理（确认后）

- 旧前端静态目录：`/var/www/miaomiao`
- 旧 Nginx 站点配置：`/etc/nginx/sites-available/miaomiao`、`/etc/nginx/sites-enabled/miaomiao`
- 旧启动脚本与部署脚本：`/root/start-miaomiao.sh`、`/root/apply-migrations.sh`
- 旧运行产物：`/root/miaomiao-backend-1.0.0.jar`、`/root/miaomiao-migrations`、`/root/backend.log`、`/root/mysql.log`
- 历史归档：`/root/legacy-ministock-backup`（确认旧数据备份完整后）
- 宿主机软件包：`nginx`、`mysql-server`、`mysql-client`、`openjdk-17-jre-headless`（仅在新 Docker 环境验证成功后卸载）

### 必须保留

- 备份文件：`/root/miaomiao-backups/`、本地 `backup/`、新服务器 `/data/backups/`、`/data/uploads/`
- SSH 配置与密钥
- 系统基础组件；新服务器需额外安装 Git、Docker Engine、Docker Compose 插件

### 暂时不能卸载

- 在当前服务器无法运行 Docker 期间，旧 Nginx、Java、MySQL **不能卸载**，否则线上站点会中断。
- 新容器环境完成部署并验证业务数据正常前，禁止停止/卸载旧 MySQL，禁止删除 `/var/lib/mysql`。