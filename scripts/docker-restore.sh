#!/usr/bin/env bash
# 用法：bash scripts/docker-restore.sh /data/backups/miaomiao-YYYYMMDD-HHMMSS.sql
# 恢复前会先自动备份当前数据库，避免误操作丢失现有数据。
set -euo pipefail

if [ $# -lt 1 ]; then
  echo "用法: bash scripts/docker-restore.sh <备份文件路径>"
  exit 1
fi

BACKUP_FILE="$1"
if [ ! -f "$BACKUP_FILE" ]; then
  echo "[restore] 备份文件不存在: $BACKUP_FILE"
  exit 1
fi

cd "$(dirname "$0")/.."

if [ -f "${ENV_FILE:-.env}" ]; then
  set -a
  # shellcheck disable=SC1091
  . "./${ENV_FILE:-.env}"
  set +a
fi

bash scripts/docker-backup.sh

docker compose exec -T mysql sh -c \
  'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 "$MYSQL_DATABASE"' \
  < "$BACKUP_FILE"

echo "[restore] 已恢复: $BACKUP_FILE"