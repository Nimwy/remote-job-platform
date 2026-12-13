#!/usr/bin/env bash
#
# Backup 2 database PostgreSQL ra file .sql.gz, giữ N ngày.
#
# Dùng:
#   ./infrastructure/scripts/backup.sh                 # dùng infrastructure/.env
#   ENV_FILE=... BACKUP_DIR=... RETENTION_DAYS=14 ./infrastructure/scripts/backup.sh
#
# Production: đặt cron/systemd timer gọi script này, ví dụ 02:00 hằng ngày.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
INFRA_DIR="$(dirname "$SCRIPT_DIR")"
ENV_FILE="${ENV_FILE:-$INFRA_DIR/.env}"
BACKUP_DIR="${BACKUP_DIR:-$INFRA_DIR/backups}"
RETENTION_DAYS="${RETENTION_DAYS:-7}"
COMPOSE_FILE="${COMPOSE_FILE:-$INFRA_DIR/docker-compose.prod.yml}"

[ -f "$ENV_FILE" ] || { echo "Không thấy env file: $ENV_FILE" >&2; exit 1; }
set -a
# shellcheck disable=SC1090
. "$ENV_FILE"
set +a

mkdir -p "$BACKUP_DIR"
STAMP="$(date +%Y%m%d-%H%M%S)"

for database in auth_service job_service; do
  target="$BACKUP_DIR/${database}-${STAMP}.sql.gz"
  echo "Backup ${database} -> ${target}"
  docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE" exec -T db \
    pg_dump -U "$POSTGRES_USER" -d "$database" --no-owner --no-privileges \
    | gzip -9 > "$target"
  # Kiểm tra file không rỗng và gzip hợp lệ
  [ -s "$target" ] || { echo "Backup rỗng: $target" >&2; exit 1; }
  gzip -t "$target"
done

echo "Dọn backup cũ hơn ${RETENTION_DAYS} ngày"
find "$BACKUP_DIR" -name '*.sql.gz' -type f -mtime "+${RETENTION_DAYS}" -print -delete

echo "Xong. Backup tại: $BACKUP_DIR"
