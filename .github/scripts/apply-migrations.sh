#!/usr/bin/env bash
# 在服务器上按文件名顺序执行 /root/miaomiao-migrations/*.sql（脚本均为幂等）。
# 只有当 GitHub Secrets 配置了 DB_HOST/DB_PORT/DB_NAME/DB_USER/DB_PASSWORD 时才会真正执行，
# 否则打印提示并跳过，不阻塞部署。
set -euo pipefail

MIG_DIR="${MIG_DIR:-/root/miaomiao-migrations}"

if [ -z "${DB_HOST:-}" ] || [ -z "${DB_NAME:-}" ] || [ -z "${DB_USER:-}" ] || [ -z "${DB_PASSWORD:-}" ]; then
  echo "[migrate] 未配置数据库 Secrets（DB_HOST/DB_NAME/DB_USER/DB_PASSWORD），跳过自动迁移。"
  echo "[migrate] 请手动在服务器执行： mysql -h <host> -u <user> -p <db> < /root/miaomiao-migrations/V2__catalog_inventory_shipping.sql"
  exit 0
fi

if ! command -v mysql >/dev/null 2>&1; then
  echo "[migrate] 服务器未安装 mysql 客户端，跳过自动迁移，请手动执行 $MIG_DIR 下脚本。"
  exit 0
fi

DB_PORT="${DB_PORT:-3306}"
for f in $(ls "$MIG_DIR"/*.sql 2>/dev/null | sort); do
  echo "[migrate] 执行 $f"
  mysql -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASSWORD" --default-character-set=utf8mb4 "$DB_NAME" < "$f"
done
echo "[migrate] 迁移脚本执行完成"