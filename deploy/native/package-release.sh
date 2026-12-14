#!/usr/bin/env bash
#
# Đóng gói bản native cho VPS 1 GB: 2 jar + frontend standalone.
# Chạy ở máy build (KHÔNG build trên VPS):
#   ./deploy/native/package-release.sh
# Kết quả: dist/remote-job-native-<sha>.tar.gz (+ .sha256)
#
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT_DIR"

SHA="$(git rev-parse --short HEAD 2>/dev/null || echo nogit)"
RELEASE_NAME="remote-job-native-${SHA}"
OUT_DIR="$ROOT_DIR/dist"
OUT_FILE="$OUT_DIR/${RELEASE_NAME}.tar.gz"
WORK_DIR="$(mktemp -d)"
trap 'rm -rf "$WORK_DIR"' EXIT
STAGE="$WORK_DIR/$RELEASE_NAME"

mkdir -p "$STAGE/auth" "$STAGE/job" "$STAGE/frontend" "$OUT_DIR"

echo "==> Build auth-service jar"
(cd services/auth-service && ./mvnw -q -DskipTests package)
cp services/auth-service/target/auth-service-*.jar "$STAGE/auth/app.jar"

echo "==> Build job-service jar"
(cd services/job-service && ./mvnw -q -DskipTests package)
cp services/job-service/target/job-service-*.jar "$STAGE/job/app.jar"

echo "==> Build frontend (standalone)"
if [ ! -d frontend/node_modules ]; then
  (cd frontend && npm ci)
fi
(cd frontend && NEXT_STANDALONE=1 npm run build)
cp -a frontend/.next/standalone/. "$STAGE/frontend/"
mkdir -p "$STAGE/frontend/.next/static"
cp -a frontend/.next/static/. "$STAGE/frontend/.next/static/"
cp -a frontend/public "$STAGE/frontend/"
cp -a frontend/messages "$STAGE/frontend/"

echo "==> Copy deploy assets"
mkdir -p "$STAGE/deploy/native"
cp -a deploy/native/. "$STAGE/deploy/native/"

# Bỏ file build thừa trong frontend standalone nếu có.
find "$STAGE/frontend" -maxdepth 1 -name 'package-lock.json' -delete 2>/dev/null || true

cat > "$STAGE/manifest.txt" <<EOF
release=$RELEASE_NAME
sha=$(git rev-parse HEAD 2>/dev/null || echo unknown)
built_at=$(date -u +%Y-%m-%dT%H:%M:%SZ)
target=vps-1gb-1cpu-native
EOF

echo "==> Archive $OUT_FILE"
tar -czf "$OUT_FILE" -C "$WORK_DIR" "$RELEASE_NAME"
(cd "$OUT_DIR" && sha256sum "$(basename "$OUT_FILE")" > "$(basename "$OUT_FILE").sha256")
ls -lh "$OUT_FILE" "$OUT_FILE.sha256"
echo "Xong: $OUT_FILE"
