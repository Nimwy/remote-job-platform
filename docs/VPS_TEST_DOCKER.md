# VPS Docker test — nhánh `deploy/vps-docker-test`

Mục tiêu: test nhanh bản chatbot/SSE trên VPS nhỏ (hiện tại 1 vCPU / 961 MiB RAM /
swap 2 GiB / ~7 GiB trống) bằng Docker, model vẫn chạy local trên Windows qua Tailscale.
Đây **không phải** cấu hình production cho nhiều người dùng; không build image trên VPS,
không chạy container `gateway`/`certbot`/observability.

## Kiến trúc test

```text
Browser ──https://devremote.cc──► Host Nginx + Certbot (giữ sẵn trên VPS)
                                      ├─ /api/auth/**, /api/admin/users/**, /api/hr/profile/** → 127.0.0.1:8081
                                      ├─ /api/chat/stream (no-buffering, timeout 130s)       → 127.0.0.1:8080
                                      ├─ /api/**                                               → 127.0.0.1:8080
                                      └─ /                                                     → 127.0.0.1:3100

Docker network:
  db (postgres:16-alpine) ── auth-service ── job-service
                                  ▲               ▲
                                  └──── frontend ─┘
job-service ──Tailscale──► Windows Ollama :11434/v1 (qwen2.5:3b)
```

Các file trong repo:

- `infrastructure/docker-compose.prod.yml`: image, DB, env service (đã thêm `CHAT_*`, sửa env frontend).
- `infrastructure/docker-compose.vps-test.yml`: override RAM/log/port loopback/restart.
- `infrastructure/.env.vps-test.example`: mẫu env test (copy thành `.env.vps-test`, không commit).
- `infrastructure/nginx/vps-test/devremote.cc.conf`: site Nginx host (không dùng gateway container).
- `infrastructure/nginx/vps-test/remote-job-proxy.inc`: snippet proxy headers.
- `deploy/vps-test/build-images.sh`: build 3 image + push GHCR tùy chọn.

---

## 1. Build image trên WSL/máy local (không build trên VPS)

Yêu cầu: Docker WSL đang chạy, đã `docker login ghcr.io` nếu push GHCR.

```bash
cd ~/projects/remote-job-platform-chatbot
git switch deploy/vps-docker-test
./deploy/vps-test/build-images.sh            # build local
# hoặc push GHCR (khuyến nghị):
PUSH=1 ./deploy/vps-test/build-images.sh
```

Mặc định tag `ghcr.io/nimwy/remote-job-platform/{auth-service,job-service,frontend}:vps-test`.
Nếu dùng registry/tag khác, truyền `REGISTRY=... TAG=...` và cập nhật `.env.vps-test`.

Nếu chưa có quyền push GHCR, có thể `docker save` rồi `scp` (không bắt buộc trong script):

```bash
docker save ghcr.io/nimwy/remote-job-platform/auth-service:vps-test \
  ghcr.io/nimwy/remote-job-platform/job-service:vps-test \
  ghcr.io/nimwy/remote-job-platform/frontend:vps-test | gzip > /tmp/rjp-vps-test-images.tgz
scp /tmp/rjp-vps-test-images.tgz deploy@<vps>:/home/deploy/
# Trên VPS: docker load < /home/deploy/rjp-vps-test-images.tgz
```

---

## 2. Chuẩn bị VPS (chạy trên VPS trước khi xoá app cũ)

### 2.1. Backup bắt buộc

Đừng xoá gì trước khi backup và copy backup ra máy khác:

```bash
BACKUP=/home/deploy/backups/old-project-$(date +%F-%H%M%S)
sudo install -d -o deploy -g deploy -m 700 "$BACKUP"

sudo -u postgres pg_dumpall --globals-only > "$BACKUP/globals.sql"
for db in remoteit remoteit_e2e remoteit_test; do
  sudo -u postgres pg_dump -Fc "$db" > "$BACKUP/$db.dump"
done

sudo tar -C /home/deploy/remoteit \
  --exclude='frontend/node_modules' \
  --exclude='frontend/.next' \
  --exclude='backend/.venv' \
  --exclude='.git' \
  -czf "$BACKUP/remoteit-code-config.tgz" .

sudo tar -czf "$BACKUP/nginx-and-certs.tgz" /etc/nginx /etc/letsencrypt 2>/dev/null || true
sudo systemctl cat remoteit-backend.service pm2-deploy.service \
  | sudo tee "$BACKUP/old-services.txt" >/dev/null
sudo chmod 600 "$BACKUP"/*.sql "$BACKUP"/*.dump
sudo chown -R deploy:deploy "$BACKUP"
```

Copy backup ra ngoài VPS:

```bash
scp -r deploy@<vps>:/home/deploy/backups/old-project-* ~/backups/
```

### 2.2. Gỡ app cũ

```bash
# 1) Dừng backend cũ
sudo systemctl disable --now remoteit-backend.service

# 2) Dừng PM2/frontend cũ
sudo systemctl disable --now pm2-deploy.service
sudo -u deploy bash -lc 'pm2 kill' || true
ss -ltnp | grep -E ':(3000|8000)\b' || true

# 3) Gỡ unit cũ
sudo rm -f /etc/systemd/system/remoteit-backend.service \
            /etc/systemd/system/pm2-deploy.service
sudo systemctl daemon-reload

# 4) Gỡ GitHub Actions Runner cũ (deregister bằng token của repo cũ trên GitHub)
sudo systemctl disable --now actions.runner.Nimwy-remote-it-job.vpsre.service
sudo -u deploy bash -lc 'cd /home/deploy/actions-runner && ./config.sh remove --token <RUNNER_REMOVE_TOKEN>'

# 5) Xoá Nginx site cũ, giữ Nginx + Certbot + /etc/letsencrypt
sudo rm -f /etc/nginx/sites-enabled/remoteit /etc/nginx/sites-available/remoteit

# 6) Xoá app/file cũ sau khi backup đã copy ra ngoài
sudo rm -rf /home/deploy/remoteit /home/deploy/actions-runner \
            /home/deploy/.pm2 /home/deploy/.npm /home/deploy/.cache/pip

# 7) Xoá DB/role cũ (chỉ sau khi backup xong)
sudo -u postgres psql <<'SQL'
DROP DATABASE IF EXISTS remoteit WITH (FORCE);
DROP DATABASE IF EXISTS remoteit_e2e WITH (FORCE);
DROP DATABASE IF EXISTS remoteit_test WITH (FORCE);
DROP ROLE IF EXISTS remoteit;
SQL

# 8) Dừng host PostgreSQL (Docker dùng container db mới)
sudo systemctl disable --now postgresql@16-main.service
```

Kiểm tra tài nguyên/port trước khi cài Docker:

```bash
free -h
df -h /
ss -ltnp | grep -E ':(80|443|3000|5432|8000|8080|8081)\b' || true
```

### 2.3. Cài Docker + Tailscale

```bash
sudo apt-get update
sudo apt-get install -y docker.io docker-compose-v2

# Ưu tiên Tailscale bản chính thức
curl -fsSL https://tailscale.com/install.sh | sh
sudo tailscale up
```

Trên Windows:
- Cài Tailscale, đăng nhập cùng tailnet với VPS.
- Đặt `OLLAMA_HOST=0.0.0.0:11434` (User/System env), khởi động lại Ollama.
- Windows không sleep; firewall chỉ allow TCP 11434 từ IP Tailscale của VPS
  (hoặc interface Tailscale).
- Lấy IP Tailscale Windows (100.x.y.z) và kiểm tra từ VPS:

```bash
tailscale status
curl -fsS http://100.x.y.z:11434/v1/models
```

---

## Tinh chỉnh RAM thực tế (đã smoke test local)

Cấu hình trong `docker-compose.vps-test.yml` được kiểm tra bằng stack local:

- JVM auth/job: `-Xms32m -Xmx128m -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=32m -XX:+UseSerialGC -XX:ActiveProcessorCount=1 -Xss512k`.
  - Không dùng `MaxMetaspaceSize=96m`: job-service bị `OutOfMemoryError: Metaspace` khi request SSE đầu tiên.
- `mem_limit`: db 160m, auth 384m, job 384m, frontend 192m (Docker cho phép dùng swap gấp đôi nếu cần).
- Số liệu đo local sau khi cả 4 container healthy: db ~49 MiB, auth ~288 MiB, job ~306 MiB, frontend ~50 MiB.
- VPS chỉ 961 MiB RAM nên vẫn sát ngưỡng; theo dõi `docker stats`, `free -h`, `dmesg -T | grep -i oom`.
  Nếu OOM: giảm tiếp heap/Node hoặc chuyển sang dùng host PostgreSQL / native systemd nhánh `main`.
- Frontend Dockerfile nhận build-arg `JOB_API_URL`/`AUTH_API_URL` để bake Next rewrites đúng service name;
  lúc runtime vẫn set `JOB_API_URL`/`AUTH_API_URL` cho SSR.

## 3. Deploy stack Docker test

Trên VPS, chuẩn bị thư mục app/compose/env:

```bash
mkdir -p /home/deploy/remote-job-platform/{compose,env}
cd /home/deploy/remote-job-platform
```

Copy các file cần thiết từ repo checkout (hoặc dùng `scp` từ WSL):
- `infrastructure/docker-compose.prod.yml`
- `infrastructure/docker-compose.vps-test.yml`
- `infrastructure/nginx/vps-test/devremote.cc.conf`
- `infrastructure/nginx/vps-test/remote-job-proxy.inc`
- `.env.vps-test.example` → `.env.vps-test` rồi điền secrets (chmod 600).

Lưu ý: `docker-compose.prod.yml` tham chiếu `./postgres/init`; cần copy thư mục
`infrastructure/postgres/init` cạnh compose (hoặc checkout repo tại VPS). Cách gọn nhất:
`git clone`/`git pull` repo nhánh `deploy/vps-docker-test` vào `/home/deploy/remote-job-platform/repo`
rồi dùng đường dẫn file compose trong repo, tạo `.env.vps-test` (không commit) tại
`infrastructure/.env.vps-test`.

Điền `.env.vps-test`:
- `POSTGRES_PASSWORD`, `INTERNAL_TOKEN` (`openssl rand -hex 32`), `JWT_PRIVATE_KEY` (base64 PKCS#8),
  `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `CHAT_SETTINGS_ENC_KEY` (`openssl rand -base64 32`).
- `CHAT_BASE_URL=http://100.x.y.z:11434/v1` (IP Tailscale Windows).
- `REGISTRY=ghcr.io/nimwy/remote-job-platform`, `TAG=vps-test`.
- `chmod 600 .env.vps-test`.

Login GHCR nếu package private:

```bash
docker login ghcr.io -u <github-user>   # dán PAT có read:packages
```

Pull và start tuần tự (không start gateway/certbot/observability):

```bash
cd /home/deploy/remote-job-platform/repo/infrastructure

docker compose -f docker-compose.prod.yml -f docker-compose.vps-test.yml \
  --env-file .env.vps-test pull db auth-service job-service frontend

docker compose -f docker-compose.prod.yml -f docker-compose.vps-test.yml \
  --env-file .env.vps-test up -d db
# chờ healthy
docker compose -f docker-compose.prod.yml -f docker-compose.vps-test.yml \
  --env-file .env.vps-test up -d auth-service
# chờ healthy
docker compose -f docker-compose.prod.yml -f docker-compose.vps-test.yml \
  --env-file .env.vps-test up -d job-service
# chờ healthy
docker compose -f docker-compose.prod.yml -f docker-compose.vps-test.yml \
  --env-file .env.vps-test up -d frontend
```

Kiểm tra bên trong container gọi được Ollama local:

```bash
docker compose -f docker-compose.prod.yml -f docker-compose.vps-test.yml \
  --env-file .env.vps-test exec job-service \
  wget -qO- http://100.x.y.z:11434/v1/models
```

Nếu container không tới được Tailscale IP: kiểm tra `ip_forward`/Tailscale ACL; phương án
dự phòng là proxy nhỏ trên host (ví dụ `socat` listen loopback/port nội bộ) rồi trỏ
`CHAT_BASE_URL` vào đó — không mở Ollama ra Internet.

### 3.1. Cài Nginx host + cert hiện có

```bash
cd /home/deploy/remote-job-platform/repo/infrastructure
sudo mkdir -p /etc/nginx/snippets
sudo install -m 644 nginx/vps-test/remote-job-proxy.inc /etc/nginx/snippets/remote-job-proxy.inc
sudo install -m 644 nginx/vps-test/devremote.cc.conf /etc/nginx/sites-available/remote-job-platform
sudo ln -sfn /etc/nginx/sites-available/remote-job-platform /etc/nginx/sites-enabled/remote-job-platform
sudo rm -f /etc/nginx/sites-enabled/remoteit
sudo nginx -t && sudo systemctl reload nginx
```

Nếu certbot renewal đang dùng webroot, kiểm tra `/etc/letsencrypt/renewal/devremote.cc.conf`;
site mới đã có location `/.well-known/acme-challenge/` trỏ `/var/www/certbot`.

---

## 4. Kiểm tra và nghiệm thu

```bash
docker ps --format 'table {{.Names}}\t{{.Status}}\t{{.Ports}}'
docker stats --no-stream
free -h
dmesg -T | grep -i oom | tail -5
```

Kiểm tra HTTP:

```bash
curl -I https://devremote.cc/vi
curl -fsS http://127.0.0.1:8080/api/health
curl -fsS http://127.0.0.1:8081/api/health
curl -fsS http://127.0.0.1:3100/vi/login -o /dev/null -w 'frontend=%{http_code}\n'

# SSE deterministic (không cần Ollama)
curl -N -X POST https://devremote.cc/api/chat/stream \
  -H 'Content-Type: application/json' \
  -H 'Accept: text/event-stream, application/json' \
  -d '{"message":"top 3 job lương cao nhất","locale":"vi"}'

# RAG qua Ollama local (sau khi Admin AI settings đã cấu hình hoặc env CHAT_BASE_URL đúng)
curl -N -X POST https://devremote.cc/api/chat/stream \
  -H 'Content-Type: application/json' \
  -H 'Accept: text/event-stream, application/json' \
  -d '{"message":"Tìm job Java","locale":"vi"}'
```

Checklist:

- [ ] `db`, `auth-service`, `job-service`, `frontend` healthy; không OOM.
- [ ] `https://devremote.cc/vi`, `/vi/jobs` trả 200; login Admin/HR hoạt động.
- [ ] `/vi/admin/ai` test kết nối Ollama qua Tailscale thành công; `CHAT_BASE_URL` đúng.
- [ ] SSE `meta → status → delta → done`; chat RAG/detail/follow-up trả lời bằng model local.
- [ ] Deterministic ranking/list/top-N/count/stats chạy không cần Ollama.
- [ ] Refresh trang tải lịch sử từ DB; Admin `/vi/admin/chat-history` xem được.
- [ ] Restart compose vẫn giữ dữ liệu; `pg_dump` backup thử thành công.
- [ ] Chỉ public port 80/443 (và SSH); 8080/8081/3100/5432/11434 chỉ loopback/Tailscale.
- [ ] Backup app cũ đã copy ra ngoài VPS trước khi xoá; không còn service/DB/runner cũ.

---

## 5. Rollback / dọn dẹp

```bash
cd /home/deploy/remote-job-platform/repo/infrastructure
# Dừng stack test
docker compose -f docker-compose.prod.yml -f docker-compose.vps-test.yml \
  --env-file .env.vps-test down
# Không thêm -v nếu muốn giữ DB test; thêm -v nếu muốn xoá sạch DB/volume test
docker compose -f docker-compose.prod.yml -f docker-compose.vps-test.yml \
  --env-file .env.vps-test down -v
```

- Rollback app cũ: khôi phục Nginx site `remoteit` + backup DB dumps/config, bật lại `remoteit-backend.service`/PM2/runner (chỉ khi còn dùng app cũ).
- Dọn image/cache khi cần giải phóng disk:
  ```bash
  docker image prune -f
  docker builder prune -af
  ```
- Không xoá `/etc/letsencrypt` khi vẫn dùng `devremote.cc`.
