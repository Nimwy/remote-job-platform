#!/usr/bin/env bash
#
# E2E smoke test chạy xuyên 2 service qua HTTP thật.
#
# Yêu cầu:
#   - stack đang chạy (docker compose up -d)
#   - auth-service đã seed Admin: ADMIN_EMAIL + ADMIN_PASSWORD
#
# Cách dùng:
#   ADMIN_EMAIL=... ADMIN_PASSWORD=... ./scripts/e2e-smoke.sh
#   AUTH_URL=http://localhost:8081 JOB_URL=http://localhost:8080 ./scripts/e2e-smoke.sh
#
set -euo pipefail

AUTH_URL="${AUTH_URL:-http://localhost:8081}"
JOB_URL="${JOB_URL:-http://localhost:8080}"
ADMIN_EMAIL="${ADMIN_EMAIL:-}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-}"

WORK_DIR="$(mktemp -d)"
trap 'rm -rf "$WORK_DIR"' EXIT

ADMIN_JAR="$WORK_DIR/admin.jar"
HR_JAR="$WORK_DIR/hr.jar"
VISITOR_JAR="$WORK_DIR/visitor.jar"
BODY_FILE="$WORK_DIR/body.json"
STATUS=""

log()  { printf '  %s\n' "$*"; }
step() { printf '\n== %s\n' "$*"; }
fail() { printf '\nFAIL: %s\n' "$*" >&2; exit 1; }

# Đọc JSON theo path dạng "items.0.id" từ file body.
jbody() {
  python3 -c '
import json, sys
with open(sys.argv[2], encoding="utf-8") as handle:
    data = json.load(handle)
for part in [p for p in sys.argv[1].split(".") if p]:
    data = data[int(part)] if isinstance(data, list) else data.get(part)
    if data is None:
        print("")
        raise SystemExit(0)
print(data)
' "$1" "$BODY_FILE"
}

# req METHOD URL JAR [JSON] — ghi body vào $BODY_FILE, status vào $STATUS
req() {
  local method="$1" url="$2" jar="$3" data="${4:-}"
  if [ -n "$data" ]; then
    STATUS=$(curl -sS --max-time 15 -o "$BODY_FILE" -w '%{http_code}' -X "$method" \
      -b "$jar" -c "$jar" -H 'Content-Type: application/json' -d "$data" "$url")
  else
    STATUS=$(curl -sS --max-time 15 -o "$BODY_FILE" -w '%{http_code}' -X "$method" \
      -b "$jar" -c "$jar" "$url")
  fi
}

expect() {
  local expected="$1" label="$2"
  if [ "$STATUS" != "$expected" ]; then
    printf '\nBody: %s\n' "$(cat "$BODY_FILE")" >&2
    fail "$label: mong đợi HTTP $expected, nhận $STATUS"
  fi
  log "$label -> $STATUS"
}

wait_for() {
  local label="$1" attempts="$2" sleep_seconds="$3"
  shift 3
  local i=1
  while [ "$i" -le "$attempts" ]; do
    if "$@"; then
      log "$label -> ok (lần $i)"
      return 0
    fi
    i=$((i + 1))
    sleep "$sleep_seconds"
  done
  fail "$label: hết thời gian chờ"
}

public_total() {
  local query="$1"
  local encoded
  encoded=$(python3 -c 'import sys,urllib.parse;print(urllib.parse.quote(sys.argv[1]))' "$query")
  req GET "$JOB_URL/api/jobs?q=$encoded" "$VISITOR_JAR"
  if [ "$STATUS" != "200" ]; then
    printf '0'
    return 0
  fi
  jbody total
}

has_public_job() {
  [ "$(public_total "$1")" -ge 1 ]
}

lacks_public_job() {
  [ "$(public_total "$1")" -eq 0 ]
}

health_ok() {
  curl -sSf --max-time 5 "$1/api/health" >/dev/null 2>&1
}

# --- Tiền điều kiện ---
step "Kiểm tra stack"
[ -n "$ADMIN_EMAIL" ] && [ -n "$ADMIN_PASSWORD" ] \
  || fail "cần ADMIN_EMAIL và ADMIN_PASSWORD (seed Admin trong auth-service)"

wait_for "auth-service /api/health" 30 2 health_ok "$AUTH_URL"
wait_for "job-service /api/health" 30 2 health_ok "$JOB_URL"

STAMP="$(date +%s)"
HR_EMAIL="e2e.hr.${STAMP}@example.com"
HR_PASSWORD="e2eSecret123"
JOB_TITLE="E2E Job ${STAMP}"

# --- 1. Admin đăng nhập ---
step "Admin đăng nhập"
req POST "$AUTH_URL/api/auth/login" "$ADMIN_JAR" \
  "{\"email\":\"$ADMIN_EMAIL\",\"password\":\"$ADMIN_PASSWORD\"}"
expect 200 "login admin"
[ "$(jbody role)" = "admin" ] || fail "tài khoản seed không phải admin"

# --- 2. HR đăng ký ---
step "HR đăng ký"
req POST "$AUTH_URL/api/auth/register" "$HR_JAR" \
  "{\"name\":\"E2E HR\",\"email\":\"$HR_EMAIL\",\"password\":\"$HR_PASSWORD\",\"company_name\":\"E2E Corp\"}"
expect 201 "register HR"
HR_ID=$(jbody id)
log "hr_user_id=$HR_ID"

# --- 3. Admin duyệt HR ---
step "Admin duyệt HR"
req POST "$AUTH_URL/api/admin/users/$HR_ID/approve" "$ADMIN_JAR"
expect 202 "approve HR (202 = chờ projection ACK)"

# --- 4. HR đăng nhập ---
step "HR đăng nhập"
req POST "$AUTH_URL/api/auth/login" "$HR_JAR" \
  "{\"email\":\"$HR_EMAIL\",\"password\":\"$HR_PASSWORD\"}"
expect 200 "login HR"

# --- 5. Đảm bảo có category, rồi HR tạo job ---
step "Chuẩn bị category"
req GET "$JOB_URL/api/categories" "$ADMIN_JAR"
expect 200 "GET categories"
CATEGORY_COUNT=$(python3 -c '
import json, sys
with open(sys.argv[1], encoding="utf-8") as handle:
    print(len(json.load(handle)))
' "$BODY_FILE")

if [ "$CATEGORY_COUNT" -eq 0 ]; then
  req POST "$JOB_URL/api/admin/categories" "$ADMIN_JAR" \
    '{"name":"E2E Category","slug":"e2e-category"}'
  expect 201 "tạo category cho e2e"
  CATEGORY_ID=$(jbody id)
else
  CATEGORY_ID=$(jbody 0.id)
fi
log "category_id=$CATEGORY_ID"

step "HR tạo job (chờ projection ACTIVE)"
create_job() {
  req POST "$JOB_URL/api/hr/jobs" "$HR_JAR" "$(cat <<JSON
{"title":"$JOB_TITLE","category_id":$CATEGORY_ID,"job_type":"fulltime",
 "description":"E2E description","requirements":"E2E requirements",
 "location":"Vietnam","timezone":"UTC+7",
 "salary_min":1000,"salary_max":2000,"currency":"USD"}
JSON
)"
  [ "$STATUS" = "201" ]
}

wait_for "HR tạo được job" 30 2 create_job
JOB_ID=$(jbody id)
log "job_id=$JOB_ID"

# --- 6. Submit + Admin duyệt job ---
step "Submit và duyệt job"
req POST "$JOB_URL/api/hr/jobs/$JOB_ID/submit" "$HR_JAR"
expect 200 "HR submit job"
[ "$(jbody status)" = "pending" ] || fail "job không ở trạng thái pending"

req POST "$JOB_URL/api/admin/jobs/$JOB_ID/approve" "$ADMIN_JAR"
expect 200 "Admin approve job"

# --- 7. Job xuất hiện public ---
step "Job xuất hiện ở danh sách public"
wait_for "job có trong /api/jobs" 15 1 has_public_job "$JOB_TITLE"

# --- 8. Chi tiết + đếm view 24h ---
step "Chi tiết job và đếm view"
req GET "$JOB_URL/api/jobs/$JOB_ID" "$VISITOR_JAR"
expect 200 "GET job detail"
VIEWS_FIRST=$(jbody views)
[ "$VIEWS_FIRST" = "1" ] || fail "view lần đầu phải là 1, nhận $VIEWS_FIRST"

req GET "$JOB_URL/api/jobs/$JOB_ID" "$VISITOR_JAR"
expect 200 "GET job detail lần 2 (cùng visitor)"
VIEWS_SECOND=$(jbody views)
[ "$VIEWS_SECOND" = "1" ] || fail "view lần 2 phải vẫn là 1, nhận $VIEWS_SECOND"

# --- 9. Khoá HR → job biến mất ---
step "Admin khoá HR"
req POST "$AUTH_URL/api/admin/users/$HR_ID/block" "$ADMIN_JAR"
expect 202 "block HR (202 = chờ projection ACK)"
wait_for "job biến mất khỏi public" 30 2 lacks_public_job "$JOB_TITLE"

# --- 10. Mở khoá → job hiện lại ---
step "Admin mở khoá HR"
req POST "$AUTH_URL/api/admin/users/$HR_ID/unblock" "$ADMIN_JAR"
expect 202 "unblock HR"
wait_for "job hiện lại public" 30 2 has_public_job "$JOB_TITLE"

# --- 11. Ẩn/hiện job ---
step "Admin ẩn job"
req POST "$JOB_URL/api/admin/jobs/$JOB_ID/hide" "$ADMIN_JAR"
expect 200 "hide job"
wait_for "job bị ẩn khỏi public" 15 1 lacks_public_job "$JOB_TITLE"

req POST "$JOB_URL/api/admin/jobs/$JOB_ID/unhide" "$ADMIN_JAR"
expect 200 "unhide job"
wait_for "job hiện lại sau unhide" 15 1 has_public_job "$JOB_TITLE"

# --- 12. Dọn dữ liệu ---
step "Dọn dữ liệu e2e"
req DELETE "$JOB_URL/api/admin/jobs/$JOB_ID" "$ADMIN_JAR"
expect 200 "delete job"
req POST "$AUTH_URL/api/admin/users/$HR_ID/block" "$ADMIN_JAR"
expect 202 "khoá lại HR e2e"

printf '\nE2E PASS\n'
