#!/usr/bin/env bash
#
# Cài release native đã đóng gói lên VPS. Chạy bởi user deploy:
#   ./install-release.sh /duong/dan/remote-job-native-<sha>.tar.gz
#
# Script chỉ giải nén vào releases/ và đổi symlink current. KHÔNG tự khởi động
# service — bước khởi động/đổi Nginx làm tay ở cutover (xem docs/DEPLOYMENT.md).
#
set -euo pipefail

TARBALL="${1:?Cần đường dẫn file .tar.gz}"
[ -f "$TARBALL" ] || { echo "Không thấy $TARBALL" >&2; exit 1; }

APP_HOME="${APP_HOME:-$HOME/remote-job-platform}"
RELEASES_DIR="$APP_HOME/releases"
CURRENT_LINK="$APP_HOME/current"

mkdir -p "$RELEASES_DIR" "$APP_HOME/env"
chmod 700 "$APP_HOME/env" 2>/dev/null || true

LISTING="$(tar -tzf "$TARBALL")"
FIRST_LINE="${LISTING%%$'\n'*}"
NAME="${FIRST_LINE%%/*}"
[ -n "$NAME" ] || { echo "Tarball rỗng/không hợp lệ" >&2; exit 1; }
DEST="$RELEASES_DIR/$NAME"
[ ! -e "$DEST" ] || { echo "Release đã tồn tại: $DEST" >&2; exit 1; }

echo "==> Giải nén $TARBALL -> $DEST"
tar -xzf "$TARBALL" -C "$RELEASES_DIR"

echo "==> Đổi symlink current -> $NAME"
ln -sfn "releases/$NAME" "$CURRENT_LINK.new"
mv -Tf "$CURRENT_LINK.new" "$CURRENT_LINK"

cat <<EOF
Đã cài release $NAME (chưa khởi động).

Tiếp theo (khi đủ điều kiện cutover):
  sudo install -m 644 $CURRENT_LINK/deploy/native/services/*.service /etc/systemd/system/
  sudo systemctl daemon-reload
  sudo systemctl enable remote-job-auth remote-job-job remote-job-frontend
  sudo systemctl start remote-job-auth
  sudo systemctl start remote-job-job
  sudo systemctl start remote-job-frontend
EOF
