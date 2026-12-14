#!/usr/bin/env bash
#
# Chuẩn bị VPS 1 GB cho bản native. Chạy bằng root:
#   sudo ./deploy/native/vps-prepare.sh
#
# Script chỉ cài runtime + swap + thư mục app. KHÔNG đụng app cũ, Postgres, Nginx
# và KHÔNG khởi động service mới.
#
set -euo pipefail

[ "$(id -u)" -eq 0 ] || { echo "Chạy bằng root/sudo" >&2; exit 1; }

APP_HOME="${APP_HOME:-/home/deploy/remote-job-platform}"
DEPLOY_USER="${DEPLOY_USER:-deploy}"
SWAPFILE="${SWAPFILE:-/swapfile2}"

echo "==> Kiểm tra user $DEPLOY_USER"
id "$DEPLOY_USER" >/dev/null || { echo "Không thấy user $DEPLOY_USER" >&2; exit 1; }

echo "==> Swap bổ sung (1 GB)"
if [ ! -f "$SWAPFILE" ]; then
  fallocate -l 1G "$SWAPFILE"
  chmod 600 "$SWAPFILE"
  mkswap "$SWAPFILE"
fi
if ! swapon --show=NAME --noheadings | grep -qx "$SWAPFILE"; then
  swapon "$SWAPFILE"
fi
grep -qE "^${SWAPFILE}[[:space:]]" /etc/fstab || echo "$SWAPFILE none swap sw 0 0" >> /etc/fstab

echo "==> swappiness=30"
sysctl -w vm.swappiness=30
echo 'vm.swappiness=30' > /etc/sysctl.d/99-swappiness.conf

echo "==> Cài JRE 21 + công cụ"
export DEBIAN_FRONTEND=noninteractive
apt-get update
apt-get install -y --no-install-recommends openjdk-21-jre-headless curl ca-certificates gnupg

echo "==> Cài Node 22 nếu chưa có (cần /usr/bin/node cho systemd)"
NODE_MAJOR="$(node -v 2>/dev/null | sed -E 's/^v([0-9]+).*/\1/' || echo 0)"
if [ "${NODE_MAJOR:-0}" -lt 20 ] || [ ! -x /usr/bin/node ]; then
  curl -fsSL https://deb.nodesource.com/setup_22.x | bash -
  apt-get install -y nodejs
fi

echo "==> Thư mục ứng dụng"
install -d -o "$DEPLOY_USER" -g "$DEPLOY_USER" \
  "$APP_HOME" "$APP_HOME/releases" "$APP_HOME/env"
chmod 700 "$APP_HOME/env"

echo "==> Kiểm tra"
java -version
node -v
swapon --show
free -h
df -h /

cat <<MSG

Xong phần runtime. Chưa thay đổi app cũ.

Tiếp theo (user deploy):
  1. Lần đầu, giải nén release và trỏ current:
       mkdir -p $APP_HOME/releases
       tar -xzf /tmp/remote-job-native-<sha>.tar.gz -C $APP_HOME/releases
       ln -sfn releases/<sha> $APP_HOME/current
     Các lần sau dùng:
       $APP_HOME/current/deploy/native/install-release.sh /tmp/remote-job-native-<sha>.tar.gz
  2. Copy env mẫu từ $APP_HOME/current/deploy/native/env/ vào $APP_HOME/env/,
     điền secret, chmod 600.
  3. Tạo role/DB Postgres khi chuẩn bị cutover:
       sudo -u postgres psql -c "CREATE ROLE remotejob LOGIN PASSWORD '...';"
       sudo -u postgres psql -c "CREATE DATABASE auth_service OWNER remotejob;"
       sudo -u postgres psql -c "CREATE DATABASE job_service OWNER remotejob;"
MSG
