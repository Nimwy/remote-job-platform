# Deployment

Tài liệu này mô tả chạy local bằng Docker Compose và các lưu ý triển khai.
Production trên VPS/cloud sẽ bổ sung ở bước CI/CD.

## 1. Kiến trúc runtime

```text
docker compose (infrastructure/docker-compose.yml)

  db (postgres:16-alpine)
   ├── database: auth_service
   └── database: job_service

  auth-service  :8081   —> jdbc:postgresql://db:5432/auth_service
  job-service   :8080   —> jdbc:postgresql://db:5432/job_service
                            gọi internal API sang auth-service (JWKS + projection sync ngược)
```

- Mỗi service có database riêng; không service nào đọc DB của service kia.
- `auth-service` gọi `PUT /internal/hr-profiles/{id}` của `job-service` khi duyệt/khoá HR.
- `job-service` verify access JWT bằng JWKS của `auth-service`.

## 2. Yêu cầu

- Docker Engine 24+ và Docker Compose v2+
- Cổng trống: 5432, 8080, 8081 (đổi được qua `.env`)

## 3. Chuẩn bị

```bash
cd ~/projects/remote-job-platform/infrastructure
cp .env.example .env
```

Sửa `infrastructure/.env`:

| Biến | Bắt buộc | Ghi chú |
|---|---|---|
| `POSTGRES_USER` | có | dùng chung cho 2 database |
| `POSTGRES_PASSWORD` | có | mật khẩu riêng, không dùng giá trị mẫu |
| `INTERNAL_TOKEN` | có | `openssl rand -hex 32`; dùng cho internal API |
| `POSTGRES_PORT` / `AUTH_PORT` / `JOB_PORT` | không | mặc định 5432/8081/8080 |
| `ADMIN_EMAIL` / `ADMIN_PASSWORD` | không | chỉ để seed Admin cho dev |

`infrastructure/.env` đã nằm trong `.gitignore` — không commit.

## 4. Chạy

```bash
cd ~/projects/remote-job-platform/infrastructure
docker compose up -d --build
```

Lần đầu sẽ build image Maven (tải dependency) nên mất vài phút.

Kiểm tra:

```bash
docker compose ps
curl -s http://localhost:8080/api/jobs/health
curl -s http://localhost:8081/api/auth/jwks
```

Kỳ vọng:

```json
{"service":"job-service","status":"UP"}
{"keys":[{"kty":"RSA","kid":"dev-1",...}]}
```

Xem log:

```bash
docker compose logs -f job-service
docker compose logs -f auth-service
```

Trong log phải thấy Flyway migrate tới version mới nhất ở cả 2 service.

## 5. Migration

- Flyway chạy tự động khi service khởi động (`spring.flyway.enabled=true`).
- Không sửa file migration đã chạy; tạo version mới (`V6__...`).
- Kiểm tra lịch sử:

```bash
docker compose exec db psql -U "$POSTGRES_USER" -d auth_service \
  -c "select version, description, success from flyway_schema_history order by installed_rank;"

docker compose exec db psql -U "$POSTGRES_USER" -d job_service \
  -c "select version, description, success from flyway_schema_history order by installed_rank;"
```

## 6. Dừng / reset dữ liệu

```bash
# dừng, giữ dữ liệu
docker compose down

# dừng và xoá toàn bộ dữ liệu dev (KHÔNG dùng cho production)
docker compose down -v
```

## 7. Chạy service ngoài Docker (dev nhanh)

Chỉ chạy PostgreSQL bằng compose, còn service chạy bằng Maven:

```bash
cd infrastructure
docker compose up -d db

cd ../services/auth-service
export DB_URL='jdbc:postgresql://localhost:5432/auth_service'
export DB_USER='remotejob'
export DB_PASSWORD='<POSTGRES_PASSWORD trong .env>'
export INTERNAL_TOKEN='<INTERNAL_TOKEN trong .env>'
./mvnw spring-boot:run
```

Tương tự với `job-service` (cổng 8080, thêm `AUTH_SERVICE_JWKS_URL=http://localhost:8081/api/auth/jwks`).

## 8. Test

Test tích hợp dùng Testcontainers (Docker phải đang chạy) và **không** cần compose:

```bash
cd services/job-service && ./mvnw test
cd services/auth-service && ./mvnw test
```

## 9. Xử lý sự cố

| Hiện tượng | Nguyên nhân thường gặp |
|---|---|
| `POSTGRES_PASSWORD` required | chưa tạo `infrastructure/.env` |
| `port is already allocated` | cổng đang bị chiếm — đổi `*_PORT` trong `.env` |
| `database "auth_service" does not exist` | volume cũ trước khi có init script → `docker compose down -v` |
| `Flyway ... validate failed` | sửa migration đã chạy → tạo migration mới, không sửa file cũ |
| job-service 401 khi gọi internal | `INTERNAL_TOKEN` khác nhau giữa 2 service |
| job-service không verify được JWT | `AUTH_SERVICE_JWKS_URL` sai hoặc auth-service chưa healthy |

## 10. Ghi chú production (chưa triển khai)

- `AUTH_COOKIE_SECURE=true` bắt buộc khi chạy HTTPS.
- RSA key pair hiện sinh lúc khởi động (dev) — production cần key cố định/JWKS ổn định.
- Không commit `infrastructure/.env`.
- Rate limiter hiện in-memory theo instance; nhiều instance cần Redis.

## 11. Production

Mô hình: image build bởi CI (GHCR) → server pull → `docker compose -f docker-compose.prod.yml up -d`.

```text
GitHub Actions (deploy.yml) ──► ghcr.io/<owner>/auth-service:<sha|latest>
                            └─► ghcr.io/<owner>/job-service:<sha|latest>

Server:
  docker compose -f docker-compose.prod.yml --env-file .env.production up -d
  ├── db         postgres:16-alpine (volume)
  ├── auth-service / job-service (image GHCR, không build tại server)
  ├── frontend   Next.js standalone (image GHCR), nội bộ :3000
  ├── gateway    nginx 80/443, TLS Let's Encrypt
  └── certbot    renew mỗi 12h
```

### 11.1 Chuẩn bị server

```bash
git clone <repo> /opt/remote-job-platform && cd /opt/remote-job-platform/infrastructure
cp .env.production.example .env.production
chmod 600 .env.production
```

Điền tối thiểu: `REGISTRY`, `TAG`, `DOMAIN`, `POSTGRES_PASSWORD`, `INTERNAL_TOKEN`,
`JWT_PRIVATE_KEY`, `ADMIN_EMAIL/PASSWORD`, `ALLOWED_ORIGINS`, `FRONTEND_URL`.

Sinh khoá JWT cố định (bắt buộc — nếu để trống auth-service dừng ở `APP_ENV=production`):

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt.pem
openssl pkcs8 -topk8 -nocrypt -in jwt.pem -outform DER | base64 -w0
# dán vào JWT_PRIVATE_KEY, đặt JWT_KEY_ID=prod-1
```

### 11.2 Lấy certificate lần đầu

```bash
# 1. DNS domain trỏ về server, port 80 mở
docker compose -f docker-compose.prod.yml --env-file .env.production up -d db gateway
# 2. Xin cert (webroot)
docker compose -f docker-compose.prod.yml --env-file .env.production run --rm certbot   certonly --webroot -w /var/www/certbot -d "$DOMAIN" --email admin@$DOMAIN --agree-tos --no-eff-email
# 3. Start toàn bộ
docker compose -f docker-compose.prod.yml --env-file .env.production up -d
```

`gateway` mount `nginx/prod/default.conf.template`; Nginx image tự `envsubst` `${DOMAIN}`.

### 11.3 Cập nhật phiên bản

```bash
docker compose -f docker-compose.prod.yml --env-file .env.production pull
docker compose -f docker-compose.prod.yml --env-file .env.production up -d
docker image prune -f    # dọn image cũ, không đụng volume
```

Rollback: đặt `TAG=<sha-cũ>` trong `.env.production` rồi `pull && up -d`.

### 11.4 Backup

```bash
./infrastructure/scripts/backup.sh          # dùng .env mặc định
# hoặc trên server:
ENV_FILE=/opt/remote-job-platform/infrastructure/.env.production BACKUP_DIR=/var/backups/remote-job RETENTION_DAYS=14 COMPOSE_FILE=/opt/remote-job-platform/infrastructure/docker-compose.prod.yml /opt/remote-job-platform/infrastructure/scripts/backup.sh
```

Cron gợi ý (02:00 hằng ngày):

```cron
0 2 * * * cd /opt/remote-job-platform/infrastructure && ./scripts/backup.sh >> /var/log/rjp-backup.log 2>&1
```

Script dump `auth_service` + `job_service`, gzip, kiểm tra file hợp lệ, xoá bản cũ hơn `RETENTION_DAYS`.

### 11.5 Observability (tùy chọn)

Profile `observability` thêm Prometheus + Grafana, chỉ bind `127.0.0.1`:

```bash
# .env.production cần GRAFANA_ADMIN_PASSWORD
docker compose -f docker-compose.prod.yml --env-file .env.production \
  --profile observability up -d
```

- Prometheus: `127.0.0.1:9090`, retention 30 ngày (`promdata` volume).
- Grafana: `127.0.0.1:3001`, dashboard `rjp-overview` được provision tự động.
- Xem từ xa: SSH tunnel, ví dụ `ssh -L 3001:127.0.0.1:3001 user@server`.
- Chi tiết metric, PromQL, alert: `docs/OBSERVABILITY.md`.

### 11.6 Checklist trước khi mở production

- [ ] `APP_ENV=production` (bật `ProductionGuard`)
- [ ] `AUTH_COOKIE_SECURE=true`, `VISITOR_COOKIE_SECURE=true`, `HSTS_ENABLED=true`
- [ ] `JWT_PRIVATE_KEY` cố định, `JWT_KEY_ID` ổn định
- [ ] `INTERNAL_TOKEN` ≥ 32 ký tự, khác mọi secret khác
- [ ] `ALLOWED_ORIGINS` đúng domain frontend (không `*`)
- [ ] Không mở port 8080/8081/5432 ra Internet (chỉ 80/443)
- [ ] Backup đã chạy thử và restore đã được kiểm tra
- [ ] `/actuator/**`, `/v3/api-docs`, `/swagger-ui*` trả 404 qua gateway
- [ ] `frontend` image chạy được (`GET /` trả 200), SSR gọi đúng `API_INTERNAL_URL`/`AUTH_INTERNAL_URL`
