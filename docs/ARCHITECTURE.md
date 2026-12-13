# Architecture

## 1. Phong cách kiến trúc

Microservices, monorepo, **triển khai tăng dần**.

Hiện có 2 service độc lập:

| Service | Cổng | Sở hữu dữ liệu | Trách nhiệm |
|---|---|---|---|
| `auth-service` | 8081 | `users`, `sessions`, `user_contacts`, `projection_outbox` | đăng ký/đăng nhập, JWT/JWKS, refresh session, Google OAuth, hồ sơ HR, Admin quản lý HR |
| `job-service` | 8080 | `categories`, `tags`, `hr_profiles`, `hr_profile_contacts`, `jobs`, `job_tags`, `job_views` | job public, catalog, HR quản lý job, Admin moderation, projection HR |

Chưa tạo: Company, Application, Notification, Search, Gateway.

Frontend `frontend/` (Next.js 16, React 19, TypeScript, Tailwind 4) hiện có slice public:
danh sách + bộ lọc + phân trang + chi tiết job, SSR từ `job-service`.

## 2. Sơ đồ runtime

```text
Browser
   │  cookie access_token / refresh_token
   ▼
Nginx (production, chưa làm) ──► /api/auth/**  ──► auth-service :8081 ──► auth_service DB
                              └─► /api/** khác  ──► job-service  :8080 ──► job_service DB
                                                        │
                                                        │ verify JWT qua JWKS
                                                        └──► auth-service /api/auth/jwks
```

Dev dùng Docker Compose: 1 PostgreSQL (2 database), 2 service.

## 3. Ranh giới dữ liệu

- Mỗi service chỉ đọc/ghi database của mình.
- Không FK xuyên database; `jobs.hr_user_id` FK tới **projection nội bộ** `hr_profiles`.
- Dữ liệu chia sẻ giữa service được **projection hoá**, không join runtime.

## 4. Xác thực và phân quyền

```text
login (password/Google) ──► auth-service
   ├── access JWT RS256 (15m), cookie HttpOnly
   └── refresh token opaque (7d), hash SHA-256 trong sessions
job-service ──► GET /api/auth/jwks ──► verify signature/kid/iss/aud/exp
```

- `roles`: `["HR"]` hoặc `["ADMIN"]` (uppercase trong claim).
- HR endpoint yêu cầu role `HR` **và** `hr_profiles.account_status = ACTIVE`.
- Admin endpoint yêu cầu role `ADMIN`.
- Service-to-service: `X-Internal-Token` (`INTERNAL_TOKEN`).

## 5. Đồng bộ HR: outbox + ACK

```text
Admin approve/block/unblock (auth-service)
   ├── tăng users.profile_version
   ├── ghi projection_outbox (snapshot đích: ACTIVE|BLOCKED)
   ├── commit
   └── sau commit: PUT /internal/hr-profiles/{id}  (job-service)
          ├── 200 APPLIED → outbox DONE → auth chuyển BLOCKING→BLOCKED / UNBLOCKING→ACTIVE
          └── lỗi → outbox PENDING + backoff (15s × 2^n, max 10m), scheduler 30s retry
```

- `profile_version` chỉ tăng khi payload projection đổi.
- Job Service nhận `BLOCKED` → loại HR khỏi public ngay, kể cả khi auth chưa ACK.
- Đây là **eventual consistency**, không distributed transaction; đã ghi trong `docs/DECISIONS.md`.

## 6. Vòng đời job

```text
draft ──submit──► pending ──approve──► approved ──► closed
                    │                     ├──► hidden ──unhide──► approved
                    └──reject──► rejected └──► expired (scheduler)
rejected ──submit──► pending
approved + sửa field substantive ──► pending (duyệt lại)
```

Public visibility: `approved` **và** chưa hết hạn **và** HR `ACTIVE`.

## 7. Phân tầng trong mỗi service

```text
controller  → HTTP boundary, validate request, gọi service
dto         → request/response contract (record + Bean Validation)
service     → nghiệp vụ, transaction boundary
repository  → Spring Data JPA (+ Specification cho filter động)
entity      → persistence model
security    → JWT verify, cookie, rate limit, request guard
config      → properties, scheduling, guard production
exception   → ApiException + GlobalExceptionHandler (error envelope)
```

Không tạo lớp rỗng: chỉ tách khi có trách nhiệm thực.

## 8. Hạ tầng hiện có / chưa có

| Thành phần | Trạng thái |
|---|---|
| PostgreSQL 16 | có |
| Flyway | có |
| Docker Compose (dev) | có |
| GitHub Actions CI | có |
| Nginx reverse proxy | có (gateway :8000, TLS ở production) |
| API Gateway | chưa (Nginx đủ cho 2 service) |
| Service discovery | chưa (URL tĩnh qua env) |
| Redis | chưa (rate limit in-memory) |
| RabbitMQ | chưa (projection dùng REST + outbox) |
| Metrics + dashboards (Prometheus/Grafana) | có (profile `observability`) |
| Distributed tracing | chưa (có `X-Request-Id`) |
| Frontend Next.js (public slice) | có |

Nguyên tắc: chỉ thêm khi có lý do vận hành/nghiệp vụ rõ ràng.

## 9. Tài liệu liên quan

- `docs/API_CONTRACTS.md` — contract từng endpoint
- `docs/DATABASE_SCHEMA.md` — bảng, constraint, index
- `docs/DECISIONS.md` — quyết định và đánh đổi
- `docs/SECURITY.md` — bảo mật
- `docs/DEPLOYMENT.md` — chạy local/production
- `docs/TESTING.md` — test layers và CI

## 10. Gateway và observability (Bước 9)

```text
Browser ──► Nginx gateway :8000
              ├── /api/auth/** → auth-service:8081
              ├── /api/**      → job-service:8080
              └── /actuator/** → 404 (nội bộ)
```

- Gateway tĩnh (Nginx), không phải Spring Cloud Gateway; route theo path, không discovery động.
- `/api/admin/users` thuộc auth-service (quản lý HR); `/api/admin/jobs|categories|tags` thuộc job-service.
  Nginx dùng prefix riêng cho `/api/admin/users` để không lẫn với admin của job-service.
- Mỗi request có `X-Request-Id` (gateway sinh hoặc dùng header client), service trả lại và log kèm MDC.
- Actuator (`/actuator/health|info|metrics`) chỉ dùng nội bộ, không expose qua gateway.
