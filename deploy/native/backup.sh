#!/usr/bin/env bash
#
# Backup 2 DB native (Postgres host) ra file .dump, giữ BACKUP_KEEP bản.
# Cron gợi ý: 0 2 * * * /home/deploy/remote-job-platform/current/deploy/native/backup.sh
#            >> /home/deploy/backups/backup.log 2>&1
#
set -euo pipefail
umask 077

APP_HOME="${APP_HOME:-$HOME/remote-job-platform}"
ENV_DIR="${ENV_DIR:-$APP_HOME/env}"
BACKUP_DIR="${BACKUP_DIR:-$HOME/backups}"
BACKUP_KEEP="${BACKUP_KEEP:-7}"

get() {
  { grep -E "^$2=" "$1" || true; } | tail -n 1 | cut -d= -f2- | sed -e "s/^[\"']//" -e "s/[\"']$//"
}

JOB_ENV="$ENV_DIR/job.env"
[ -f "$JOB_ENV" ] || { echo "Không thấy $JOB_ENV" >&2; exit 1; }
export PGPASSWORD="$(get "$JOB_ENV" DB_PASSWORD)"
DB_USER="$(get "$JOB_ENV" DB_USER)"
: "${DB_USER:=remotejob}"

mkdir -p "$BACKUP_DIR"
stamp="$(date +%F_%H%M%S)"

for db in auth_service job_service; do
  out="$BACKUP_DIR/${db}_${stamp}.dump"
  echo "Backup $db -> $out"
  pg_dump -h 127.0.0.1 -p 5432 -U "$DB_USER" -d "$db" -Fc -f "$out.part"
  pg_restore -l "$out.part" > /dev/null
  mv "$out.part" "$out"
done

for db in auth_service job_service; do
  # shellcheck disable=SC2012
  ls -1t "$BACKUP_DIR/${db}_"*.dump 2>/dev/null | tail -n +"$((BACKUP_KEEP + 1))" | xargs -r rm -f
done

echo "Backup OK: $BACKUP_DIR"
