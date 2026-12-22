#!/usr/bin/env bash
# 在服务器上按文件名顺序执行 /root/miaomiao-migrations/*.sql（脚本均为幂等）。
# 只有当 GitHub Secrets 配置了 DB_HOST/DB_PORT/DB_NAME/DB_USER/DB_PASSWORD 时才会真正执行，
# 否则打印提示并跳过，不阻塞部署。
set -euo pipefail

MIG_DIR="${MIG_DIR:-/root/miaomiao-migrations}"

# GitHub Secrets 未配置数据库连接时，回退读取服务器本机保存的环境变量（权限 600，不进仓库）
if [ -z "${DB_PASSWORD:-}" ] && [ -f /root/.miaomiao.env ]; then
  set -a
  # shellcheck disable=SC1091
  . /root/.miaomiao.env
  set +a
fi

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

# 迁移前自动逻辑备份（保留最近 7 份）；备份工具参数不兼容时降级重试，仍失败则告警但继续，
# 避免 MariaDB/旧版 mysqldump 不认识 --set-gtid-purged 导致整个部署被卡死。
if command -v mysqldump >/dev/null 2>&1; then
  BACKUP_DIR="${DB_BACKUP_DIR:-/root/miaomiao-backups}"
  mkdir -p "$BACKUP_DIR"
  BACKUP_FILE="$BACKUP_DIR/${DB_NAME}-$(date +%Y%m%d-%H%M%S).sql"
  echo "[migrate] 迁移前备份 -> $BACKUP_FILE"
  if ! mysqldump -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASSWORD" \
      --default-character-set=utf8mb4 --single-transaction --routines --triggers --events \
      --set-gtid-purged=OFF --no-tablespaces "$DB_NAME" > "$BACKUP_FILE" 2>/tmp/mm-dump.err; then
    echo "[migrate] 完整备份失败，降级为基础备份：$(cat /tmp/mm-dump.err | tail -n 3)"
    if ! mysqldump -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASSWORD" \
        --default-character-set=utf8mb4 --single-transaction "$DB_NAME" > "$BACKUP_FILE" 2>/tmp/mm-dump.err; then
      echo "[migrate] 备份失败（不阻塞迁移）：$(cat /tmp/mm-dump.err | tail -n 3)"
      rm -f "$BACKUP_FILE"
    fi
  fi
  ls -1t "$BACKUP_DIR"/"${DB_NAME}"-*.sql 2>/dev/null | tail -n +8 | xargs -r rm -f
else
  echo "[migrate] 未找到 mysqldump，跳过迁移前备份"
fi

# 按版本号自然排序（V2 必须在 V10 之前），逐个执行，失败立即中止并打印出错文件
for f in $(ls "$MIG_DIR"/*.sql 2>/dev/null | sort -V); do
  echo "[migrate] 执行 $f"
  if ! mysql -h "$DB_HOST" -P "$DB_PORT" -u "$DB_USER" -p"$DB_PASSWORD" --default-character-set=utf8mb4 "$DB_NAME" < "$f"; then
    echo "[migrate] 失败：$f"
    exit 1
  fi
done
echo "[migrate] 迁移脚本执行完成"