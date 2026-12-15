#!/usr/bin/env bash
#
# Seed ~20 job public giả vào job_service local để test chatbot.
# Chạy trong worktree local, cần stack Docker đang chạy (db healthy).
#
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
INFRA_DIR="$ROOT_DIR/infrastructure"
SQL_FILE="$ROOT_DIR/scripts/seed-demo-jobs.sql"

[ -f "$SQL_FILE" ] || { echo "Không thấy $SQL_FILE" >&2; exit 1; }
[ -f "$INFRA_DIR/.env" ] || { echo "Không thấy $INFRA_DIR/.env" >&2; exit 1; }

set -a
# shellcheck disable=SC1090
. "$INFRA_DIR/.env"
set +a

cd "$INFRA_DIR"
docker compose exec -T db psql -U "$POSTGRES_USER" -d job_service -v ON_ERROR_STOP=1 < "$SQL_FILE"
