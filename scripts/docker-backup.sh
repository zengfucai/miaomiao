#!/usr/bin/env bash
# 在项目根目录或服务器 /opt/projects/miaomiao 下执行：
#   bash scripts/docker-backup.sh
# 输出到 ${BACKUP_DATA_DIR:-/data/backups}/miaomiao-YYYYMMDD-HHMMSS.sql，并保留最近 14 份。
set -euo pipefail

cd "$(dirname "$0")/.."

if [ -f "${ENV_FILE:-.env}" ]; then
  set -a
  # shellcheck disable=SC1091
  . "./${ENV_FILE:-.env}"
  set +a
fi

BACKUP_DIR="${BACKUP_DATA_DIR:-/data/backups}"
mkdir -p "$BACKUP_DIR"
TS="$(date +%Y%m%d-%H%M%S)"
OUT="$BACKUP_DIR/${MYSQL_DATABASE:-miaomiao}-${TS}.sql"

docker compose exec -T mysql sh -c \
  'mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 --single-transaction --routines --triggers --events --set-gtid-purged=OFF --no-tablespaces "$MYSQL_DATABASE"' \
  > "$OUT"

echo "[backup] 已生成: $OUT ($(wc -c < "$OUT") bytes)"
ls -1t "$BACKUP_DIR"/"${MYSQL_DATABASE:-miaomiao}"-*.sql 2>/dev/null | tail -n +15 | xargs -r rm -f