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

## 11. Production (kế hoạch, chưa triển khai)

Mô hình đề xuất: **Docker Compose trên VPS + Nginx + Certbot**, dùng cùng compose file với dev nhưng env production.

```text
Internet ──► Nginx :443 (TLS)
               ├── /api/auth/**  → auth-service :8081
               ├── /api/**       → job-service  :8080
               └── /             → frontend (Next.js, chưa triển khai)
```

Checklist trước khi mở production:

- [ ] `APP_ENV=production` (bật `ProductionGuard`)
- [ ] `AUTH_COOKIE_SECURE=true`, `VISITOR_COOKIE_SECURE=true`, `HSTS_ENABLED=true`
- [ ] `INTERNAL_TOKEN` ≥ 32 ký tự, sinh bằng `openssl rand -hex 32`
- [ ] `POSTGRES_PASSWORD` mạnh, không dùng giá trị mẫu
- [ ] RSA key cố định (mount file/secret) — **không** dùng key sinh lúc startup
- [ ] `ALLOWED_ORIGINS` đúng domain frontend (không dùng `*`)
- [ ] `ADMIN_PASSWORD` mạnh (nếu seed Admin) và đổi sau lần đăng nhập đầu
- [ ] Google OAuth redirect URI trỏ domain thật
- [ ] Backup PostgreSQL định kỳ + đã thử restore
- [ ] Log không chứa token/cookie/password

Gợi ý Nginx:

```nginx
location /api/auth/ { proxy_pass http://127.0.0.1:8081; }
location /api/      { proxy_pass http://127.0.0.1:8080; }
```

> Khi đặt sau Nginx, chỉ bật `app.rate-limit.trust-forwarded-header=true`
> nếu Nginx được cấu hình ghi đè `X-Forwarded-For` (không nối thêm giá trị client gửi).

## 12. Vận hành

- Log: `docker compose logs -f <service>`; production nên gắn driver log + rotate.
- Health: `GET /api/health` của từng service (có kiểm tra DB).
- Migration: chạy tự động khi khởi động; migration mới phải tương thích ngược (rolling restart).
- Rollback: giữ image tag trước đó, `docker compose up -d` với tag cũ; DB rollback cần migration down có kiểm soát.

## 13. Kiểm thử end-to-end

Sau khi stack healthy và `.env` có `ADMIN_EMAIL`/`ADMIN_PASSWORD`:

```bash
cd ~/projects/remote-job-platform
set -a && . infrastructure/.env && set +a
./scripts/e2e-smoke.sh
```

Script đi qua toàn bộ luồng: duyệt HR → tạo/duyệt job → public → view dedup → khoá/mở HR → ẩn/hiện job.
Kết thúc bằng `E2E PASS`. Chi tiết kịch bản: `docs/TESTING.md` mục 11.

## 14. Frontend (dev)

```bash
cd ~/projects/remote-job-platform/frontend
cp .env.example .env.local
npm install
npm run dev        # http://localhost:3000
```

- `API_INTERNAL_URL` (mặc định `http://localhost:8080`) dùng cho SSR fetch.
- Trình duyệt gọi `/api/...` và Next rewrite sang service → same-origin, cookie hoạt động,
  không cần CORS ở dev.
- CI có job `Frontend` riêng: `npm ci` + `npm run build`.

## 15. Gateway (Nginx)

`infrastructure/nginx/conf.d/default.conf` + service `gateway` trong compose.

```text
http://localhost:8000
  ├── /api/auth/**        → auth-service:8081
  ├── /api/admin/users/** → auth-service:8081
  ├── /api/**             → job-service:8080
  └── /actuator/**        → 404 (chỉ dùng nội bộ)
```

- Cổng host đổi qua `GATEWAY_PORT` (mặc định 8000).
- Gateway chờ cả 2 service healthy rồi mới start.
- `proxy_set_header X-Forwarded-For` + `X-Real-IP`; backend chỉ nên tin
  `X-Forwarded-For` khi Nginx ghi đè (không nối thêm giá trị client gửi).
- `X-Request-Id` do Nginx sinh, service dùng lại và trả về client.

Kiểm tra:

```bash
curl -s http://localhost:8000/api/health            # job-service
curl -s http://localhost:8000/api/auth/jwks         # auth-service
curl -s -o /dev/null -w '%{http_code}\n' http://localhost:8000/actuator/health   # 404
curl -sI http://localhost:8000/api/jobs | grep -i x-request-id
```

Production: thêm `listen 443 ssl`, cert Certbot, `client_max_body_size` theo nhu cầu thật.

## 16. Observability

- Actuator ở `/actuator` (health, info, metrics) **chỉ trong mạng nội bộ**; gateway chặn `/actuator`.
- `GET /api/health` vẫn là health check chính (có kiểm tra DB).
- Mỗi request có `X-Request-Id`: dùng lại nếu client/gateway gửi giá trị hợp lệ
  (`[A-Za-z0-9._-]{1,64}`), nếu không thì sinh mới; trả lại header và ghi vào MDC.
- Log pattern: `%5p [%X{requestId:-}]` → trace được request xuyên gateway → service.
- Chưa có Prometheus/Grafana/tracing phân tán; thêm khi cần.
