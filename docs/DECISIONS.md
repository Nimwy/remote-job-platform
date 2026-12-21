# Decisions

## D-001 — Tách Auth Service và Job Service
- Trạng thái: đã chốt.
- Auth Service sở hữu users/sessions/contacts gốc.
- Job Service sở hữu jobs/catalog và các projection read-only.
- Triển khai tuần tự; chưa dựng toàn bộ hạ tầng microservices.

## D-002 — `hr_profiles` là projection read-only
- Job Service giữ `hr_profiles` gồm `hr_user_id`, `company_name`, `account_status`, `profile_version`, `synced_at`.
- `jobs` chỉ giữ `hr_user_id`, không duplicate trạng thái HR vào từng job.
- Auth Service là nguồn sự thật; gọi internal REST khi profile/trạng thái thay đổi.
- Chưa dùng RabbitMQ; retry/outbox thuộc Auth Service.

## D-003 — Contacts projection
- `hr_profile_contacts` là projection contacts được phép công khai.
- Sync dạng full snapshot: thay toàn bộ contacts, không merge.
- Unique `(hr_user_id, channel)`.
- Channel hợp lệ: `zalo`, `telegram`, `linkedin`, `phone`, `email`.

## D-004 — Internal sync contract
- Endpoint: `PUT /internal/hr-profiles/{hrUserId}`.
- Auth: header `X-Internal-Token` lấy từ env `INTERNAL_TOKEN`.
- Body full snapshot: `profile_version`, `company_name`, `account_status`, `contacts`.
- Idempotency:
  - cùng version + cùng payload → `200 NO_OP`
  - cùng version + payload khác → `409 projection.version_conflict`
  - version cũ hơn → `409 projection.stale_version`
  - version mới hơn → apply + replace contacts
- `profile_version` chỉ tăng khi projection payload thực sự thay đổi.
- Internal token là biện pháp phase 1; production thay bằng mTLS/service token.

## D-005 — Trạng thái public và khoá HR
- Public jobs yêu cầu `hr_profiles.account_status = ACTIVE`.
- Trạng thái xử lý nội bộ của Auth (`BLOCKING`, `BLOCKED`, `UNBLOCKING`, `ACTIVE`) tách khỏi projection.
- Auth chỉ chuyển `BLOCKED`/`ACTIVE` sau khi Job Service ACK.
- Outbox/retry thuộc Auth Service; trả `202` khi còn chờ ACK.
- Transition nội bộ `BLOCKING → BLOCKED` không tăng `profile_version`.
- Đã triển khai: xem D-013.

## D-006 — JWT (tương lai)
- Auth Service ký RS256, Job Service verify bằng `kid`/JWKS.
- Claims: `iss`, `aud`, `exp`, `sub`, `roles`.
- `roles` chuẩn hoá `["HR"]` hoặc `["ADMIN"]`.
- Chưa triển khai trong slice hiện tại.

## D-007 — View counting
- Cookie `visitor_id`; tối đa 1 view/job/24h.
- Dùng `job_views` unique `(job_id, visitor_key)` + `ON CONFLICT DO NOTHING`.
- Tăng `jobs.views` bằng UPDATE atomic, không đọc-sửa-ghi.

## D-008 — Auth Service registration
- Auth Service chạy port `8081`, database riêng `auth_service`.
- HR đăng ký email/password; role `HR`, status `PENDING`.
- Password hash Argon2id; không trả hash qua API.
- Email normalize lowercase; unique.
- API trả `role`/`status` lowercase; DB lưu uppercase.
- Password tối thiểu 8 ký tự (fix so với Python).
- Login/JWT/refresh sẽ ở slice sau.

## D-009 — Access JWT + login/me
- Access JWT RS256, TTL 15 phút.
- Claims: `iss=auth-service`, `aud=job-service`, `sub`, `roles`, `exp`, `iat`, `jti`; header `kid=dev-1`.
- Token đặt trong cookie `access_token` HttpOnly, SameSite=Lax, Path=/, Secure theo config.
- `GET /api/auth/me` đọc cookie, verify signature/iss/aud/exp, load lại user từ DB.
- HR `PENDING` vẫn login/me được; `BLOCKED` bị từ chối.
- Chưa có refresh token/session table; sẽ bổ sung sau.
- Dev key pair generate lúc startup; production cần key cố định/JWKS.

## D-010 — Refresh token/session + Admin HR management
- Bảng `sessions`: `user_id`, `token_hash` SHA-256, `created_at`, `expires_at`; unique hash, index user/expires.
- Refresh token opaque, TTL 7 ngày, rotate mỗi lần dùng; lưu hash, không lưu raw.
- Login set `access_token` + `refresh_token`; access 15 phút, refresh 7 ngày.
- `/api/auth/refresh` rotate refresh token và cấp access mới; hết hạn → `session_expired`; user blocked → `user_blocked`.
- `/api/auth/logout` thu hồi refresh token và clear cookies.
- Admin HR management: list/filter, approve, block, unblock.
- Block HR thu hồi toàn bộ refresh token của HR.
- **Chưa sync projection sang job-service**; do đó job public có thể còn hiển thị sau khi block cho tới khi outbox/sync được triển khai.
- Admin seed tùy chọn từ `ADMIN_EMAIL`/`ADMIN_PASSWORD`; không commit credentials.
- Admin list chưa có `job_count` (dữ liệu thuộc job-service).

## D-011 — Projection outbox + retry (Auth → Job)
- Auth tăng `users.profile_version` mỗi lần projection-relevant thay đổi (approve/block/unblock).
- `projection_outbox` một dòng/HR (`UNIQUE(user_id)`) lưu snapshot mới nhất: `profile_version`, `company_name`, `account_status`, `status (PENDING|DONE)`, `attempts`, `last_error`, `next_attempt_at`.
- Ghi outbox trong transaction của Admin action; sync HTTP chạy **sau commit** để không giữ transaction DB khi gọi mạng.
- Sync ngay 1 lần; thất bại → `PENDING` + backoff (15s × 2^n, tối đa 10 phút).
- Scheduler `PROJECTION_RETRY_INTERVAL_MS` (mặc định 30s) retry tối đa 50 dòng mỗi lượt.
- Snapshot mới **replace** outbox cũ (không tạo dòng mới) → không retry vô hạn bản cũ.
- Sync là best-effort: response Admin trả `projection_sync = QUEUED`, không chặn theo kết quả sync.
- Contacts gửi sang Job Service hiện là rỗng vì auth-service chưa có `user_contacts`; sẽ nối khi bảng đó được thêm.
- System token dùng `X-Internal-Token`; chưa có mTLS.

## D-012 — `user_contacts` + HR profile API
- Bảng `user_contacts`: `user_id`, `channel`, `value`, unique `(user_id, channel)`, check channel whitelist.
- Contacts là **full snapshot**: PATCH `/api/hr/profile` thay thế toàn bộ, không merge.
- Mọi thay đổi profile (name/company/contacts) làm tăng `profile_version` và ghi outbox; không đổi → không tăng.
- `ProjectionSyncService` đọc contacts tại thời điểm sync và gửi kèm snapshot sang Job Service.
- Chỉ HR `ACTIVE` truy cập `/api/hr/profile` (parity với Python `require_active_hr`).
- Load user kèm contacts bằng `@EntityGraph` để tránh `LazyInitializationException` khi `open-in-view=false`.

## D-013 — BLOCKING/UNBLOCKING + 202
- `users.status` mở rộng: `PENDING`, `ACTIVE`, `BLOCKING`, `BLOCKED`, `UNBLOCKING`.
- Block: `ACTIVE|UNBLOCKING → BLOCKING` + outbox desired `BLOCKED`; ACK → `BLOCKED`.
- Unblock: `BLOCKED|BLOCKING → UNBLOCKING` + outbox desired `ACTIVE`; ACK → `ACTIVE`.
- Approve: `PENDING → ACTIVE` + outbox `ACTIVE` (public chỉ bắt đầu khi Job Service nhận).
- `isBlockedLike()` coi `BLOCKING` như `BLOCKED` cho login/refresh/me/HR/Admin guard.
- Sync thành công trong `ProjectionSyncService` gọi `applyAck` để kết thúc trạng thái chuyển tiếp, **không** tăng `profile_version`.
- Admin action trả `202 Accepted` khi còn chờ ACK, `200` khi idempotent.
- Giới hạn: HR `BLOCKING` có thể còn public cho tới khi Job Service nhận `BLOCKED` (eventual consistency, không distributed transaction).

## D-014 — Job Service verify JWT + HR job APIs
- Auth Service công bố JWKS tại `GET /api/auth/jwks` (RSA, `kid`, `RS256`).
- Job Service verify token bằng: `app.jwt.public-key` (nếu set) hoặc JWKS URL với cache 300s.
- Verify: signature, `alg=RS256`, `kid`, `iss=auth-service`, `aud=job-service`, `exp`.
- `roles` lấy từ claim; HR endpoint yêu cầu `["HR"]`.
- Job Service kiểm tra thêm projection `hr_profiles`: phải tồn tại và `ACTIVE`.
- HR job APIs: list/get/create/update/submit/close/delete, chỉ thao tác trên job của chính HR.
- Slug sinh tự động và unique (thêm hậu tố số khi trùng).
- PATCH dùng semantics `null = không đổi`; chưa hỗ trợ xoá giá trị.
- Sửa substantive field trên job `approved` → quay lại `pending` (parity Python).
- Chưa có Admin moderation API trong Job Service.

## D-015 — Admin moderation, HR stats, expiration scheduler
- Admin moderation nằm trong Job Service, yêu cầu JWT role `ADMIN`; không cần projection HR.
- Trạng thái cho phép: approve `pending→approved`, reject `pending→rejected` (reason bắt buộc), hide `approved→hidden`, unhide `hidden→approved`.
- Admin xoá được job ở mọi trạng thái (khác HR chỉ xoá draft/rejected/closed/expired).
- HR stats trả đủ 7 trạng thái + `total`; bỏ field `open` sai của Python (đã sửa khi port).
- Scheduler `approved + quá hạn → expired` chạy định kỳ; đây là điểm Python chưa có (dead state).

## D-016 — Rate limiting + change password
- Rate limiter fixed-window in-memory theo `scope:client_ip`, đủ cho 1 instance; nhiều instance cần Redis.
- Áp dụng cho login/register/refresh/change-password; 429 `rate_limit_exceeded`.
- `X-Forwarded-For` chỉ tin khi bật `app.rate-limit.trust-forwarded-header`.
- Đổi mật khẩu verify mật khẩu hiện tại, chặn trùng mật khẩu cũ, thu hồi **toàn bộ** refresh token sau khi đổi (khác Python — cải thiện bảo mật, chấp nhận user phải đăng nhập lại).
- Chưa có password reset qua email.

## D-017 — Admin catalog CRUD
- Category/tag do Job Service sở hữu; Admin CRUD nằm trong Job Service (không tách service).
- Admin list trả cả inactive; danh sách public chỉ trả active.
- Slug tường minh trùng → 409; slug tự sinh → thêm hậu tố số (parity Python).
- Deactivate thay vì hard-delete để giữ FK từ `jobs`/`job_tags`.
- PATCH hỗ trợ `is_active` để bật lại, tiện hơn Python (chỉ có deactivate).

## D-018 — Health, CSRF origin, security headers, production guard
- `/api/health` (cả 2 service) kiểm tra DB; compose healthcheck dùng endpoint này.
- CSRF origin check chạy cho mọi request thay đổi trạng thái; so khớp tuyệt đối origin, không dùng `startsWith`.
- Không có Origin/Referer → cho qua (CLI/tool nội bộ), ghi rõ trong SECURITY.md.
- Security headers áp dụng toàn cục; HSTS bật qua `HSTS_ENABLED` (chỉ khi chạy HTTPS).
- `ProductionGuard` fail fast khi production thiếu cookie secure/token đủ mạnh/JWKS.
- Sửa mapping 405/415 từ 500 → đúng mã lỗi.
- CORS tường minh cho frontend vẫn để bước sau.

## D-019 — Google OAuth
- Dùng authorization code flow, gọi token + userinfo endpoint của Google qua backend (không tin dữ liệu browser gửi).
- `state` ngẫu nhiên 32 byte lưu cookie HttpOnly ngắn hạn (TTL 300s), validate bằng so sánh constant-time; không dùng session server-side.
- Thiếu credentials → 501 để chạy được dev không cần Google (parity Python).
- `google_id` thêm vào `users` (unique index có điều kiện cho phép NULL).
- Liên kết theo email nếu tài khoản chưa có `google_id`; xung đột Google khác → 409, không tự ghi đè.
- User mới từ Google vẫn `PENDING`, cần Admin duyệt.
- `AuthService.startSession()` dùng chung cho login password và Google để một nơi cấp token.

## D-020 — Frontend: tái dùng Next.js hiện có
- Giữ Next.js + React + TypeScript của dự án Python; chỉ đổi base URL API và bỏ proxy nội bộ.
- Lý do: contract REST/JSON giữ nguyên (path, snake_case, error envelope, cookie auth), nên chi phí port frontend thấp hơn viết lại.
- Hệ quả: cần cấu hình CORS tường minh khi frontend chạy khác origin.

## D-021 — Production: Docker Compose + Nginx + Certbot
- Dùng cùng compose file với dev, thêm Nginx làm reverse proxy/TLS.
- Route: `/api/auth/**` → auth-service, `/api/**` khác → job-service, `/` → frontend.
- Lý do: một mô hình cho dev/prod, ít lệch cấu hình; Nginx đã quen từ dự án Python.
- Chưa dùng Kubernetes/service mesh.

## D-022 — Giữ Spring Boot 4.2.0
- Giữ Java 21 + Spring Boot 4.2.0 (Spring Framework 7, Jackson 3).
- Đánh đổi đã gặp: Testcontainers 2 đổi tên artifact, Jackson 3 bỏ một số `SerializationFeature`, một số thư viện ecosystem còn lag.
- Xem lại nếu gặp blocker không có workaround; khi đó hạ về Spring Boot 3.5 LTS.

## D-023 — Gateway: Nginx, chưa dùng Spring Cloud Gateway
- 2 service + 1 frontend chưa cần gateway động.
- Service discovery chưa cần: URL tĩnh qua env (`AUTH_SERVICE_JWKS_URL`, `JOB_SERVICE_URL`).
- Spring Cloud Gateway để dành khi số service tăng hoặc cần auth/rate limit tập trung.

## D-024 — Chưa thêm Redis/RabbitMQ
- Rate limit hiện in-memory theo instance; đủ cho 1 instance.
- Projection dùng outbox + REST + scheduler, không cần broker.
- Chỉ thêm khi: cần rate limit chia sẻ giữa nhiều instance (Redis) hoặc event-driven giữa nhiều service (RabbitMQ/Kafka), kèm lý do vận hành cụ thể.

## D-025 — E2E bằng shell script + compose
- E2E là shell script gọi HTTP thật tới stack compose, không dùng framework UI/e2e nặng.
- Lý do: cần kiểm chứng projection sync + JWT qua mạng + view dedup, những thứ test từng service không phủ; script chạy được cả local và CI.
- Chạy nightly + manual (`workflow_dispatch`), không chạy mỗi PR vì build image chậm.
- Mỗi lần chạy tạo HR/job mới (timestamp) để không xung đột; cuối script dọn job và khoá HR.
- **Quy ước phát hiện qua e2e**: payload REST giữa service phải dùng `snake_case`; record gửi đi cần `@JsonProperty` tường minh và có test serialize (xem `JobServiceProjectionClientTest`).

## D-026 — Frontend slice 1: Next.js + same-origin rewrites
- Frontend mới trong `frontend/`, cùng stack với dự án Python: Next.js 16, React 19, TypeScript, Tailwind 4.
- Slice 1 chỉ public: danh sách (lọc/phân trang) + chi tiết, SSR.
- Server component fetch trực tiếp `API_INTERNAL_URL`; browser dùng `/api/...` qua `next.config.ts` rewrites.
  Nhờ vậy cookie HttpOnly same-origin, không cần CORS ở dev, CSRF origin check thấy `localhost:3000`.
- Không dùng TanStack Query/RHF/Zod ở slice 1 vì chưa có form/client mutation; thêm khi làm auth/HR.
- CI thêm job `Frontend` (`npm ci` + `npm run build`).

## D-027 — Nginx gateway + Actuator + request id
- Gateway là Nginx (image `nginx:1.27-alpine`) trong compose, route path tĩnh, không Spring Cloud Gateway.
- Lý do: 2 service + 1 frontend chưa cần discovery động; Nginx đã dùng ở dự án Python, dễ vận hành.
- `/actuator/**` bị chặn ở gateway; Actuator chỉ phục vụ nội bộ (health/info/metrics).
- Vì 2 service dùng chung path `/api/admin/*`, gateway tách `/api/admin/users/**` sang auth-service
  (quản lý HR) và để `/api/admin/jobs|categories|tags/**` ở job-service. Frontend `next.config.ts`
  rewrite đúng như vậy. Đây là hệ quả trực tiếp của việc tách monolith thành 2 service.
- Mỗi request có `X-Request-Id` (dùng lại nếu hợp lệ, ngược lại sinh mới), trả về client và log qua MDC.
- Health check chính vẫn là `/api/health` (kiểm tra DB); Actuator health là phụ.
- Chưa thêm Prometheus/Grafana/distributed tracing.

## D-028 — Frontend slice 2: auth + HR area
- Dùng cookie backend qua same-origin: client gửi `/api/...` → Next rewrite → service; không cần CORS.
- SSR đọc cookie bằng `next/headers` và chuyển tiếp `Cookie` header tới service.
- Auth paths (`/api/auth/*`) gọi **auth-service** (`AUTH_INTERNAL_URL`); path còn lại gọi job-service.
  Lỗi đầu tiên của slice này là SSR gọi `/api/auth/me` vào job-service → 404; đã tách base URL.
- Form dùng React state thường, chưa thêm TanStack Query/RHF/Zod (thêm khi cần cache/validation phức tạp).
- `/hr` yêu cầu đăng nhập; HR chưa `active` thấy thông báo chờ duyệt thay vì lỗi 403.
- Trang `/login` và `/register` redirect nếu đã đăng nhập.
- Google login dùng link trực tiếp `/api/auth/google/login` (browser điều hướng, backend set cookie).

## D-029 — Frontend slice 3: Admin area
- `/admin` dashboard, `/admin/hr`, `/admin/jobs`, `/admin/catalog`; chặn bằng `requireAdmin` → `/admin/not-allowed`.
- Admin HR list gọi auth-service (`AUTH_INTERNAL_URL`); admin jobs/catalog gọi job-service.
- Từ chối tin dùng form inline (nhập lý do) thay vì `window.prompt` để giữ UX và validate.
- Catalog dùng deactivate/reactivate qua PATCH `is_active` (backend đã hỗ trợ), không hard-delete.
- Mọi mutation đi qua same-origin `/api/...` để cookie hoạt động, sau đó `router.refresh()`.

## D-030 — Khoá JWT cố định cho production
- `JwtKeyProvider` nạp `JWT_PRIVATE_KEY` (base64 PKCS#8); public key suy ra.
- Dev không có key → sinh tạm + cảnh báo; production thiếu key → dừng khởi động.
- `JWT_KEY_ID` ổn định; khi rotate phải đổi kid để tránh job-service dùng cache key cũ.
- Đã kiểm chứng: token còn dùng được sau khi restart auth-service khi có key cố định.

## D-031 — Production: GHCR + compose.prod + TLS + backup
- CI `deploy.yml` build & push image `ghcr.io/<owner>/{auth,job}-service` (sha + latest).
- Server pull image từ GHCR qua `docker-compose.prod.yml`; không build tại server.
- Nginx prod template dùng `envsubst` (`${DOMAIN}`), HTTP→HTTPS, HSTS, chỉ mở 80/443.
- Certbot container renew mỗi 12h; cert lưu volume `letsencrypt`.
- `scripts/backup.sh` dump 2 DB, gzip, kiểm tra hợp lệ, retention mặc định 7 ngày.
- Workflow không SSH vào server; bước deploy trên server là thủ công có chủ đích (an toàn, dễ kiểm soát).

## D-032 — SEO + slug URL cho job public
- URL chuẩn `/jobs/{slug}-{id}`; id lấy từ đoạn số cuối, nên `/jobs/{id}` cũ vẫn hoạt động (hiện banner gợi ý URL chuẩn).
- Canonical, OpenGraph, Twitter metadata theo từng job; `metadataBase` = `SITE_URL`.
- JSON-LD: `WebSite` (layout), `ItemList` (trang chủ), `JobPosting` + `BreadcrumbList` (chi tiết).
  `JobPosting` dùng `jobLocationType: TELECOMMUTE`, `applicantLocationRequirements` từ `location`, `baseSalary` khi có lương.
- `sitemap.xml` sinh động từ API (tối đa 100 job, revalidate 1h), lỗi API thì trả sitemap tĩnh.
- `robots.txt` chặn `/hr`, `/admin`, `/login`, `/register`, `/api/`.
- i18n (`next-intl`) tách sang bước riêng để không trộn refactor routing với SEO;
  đã hoàn thành ở **D-037**.

## D-033 — UI e2e bằng Playwright
- Playwright + Chromium headless, 9 test trong `frontend/e2e`, chạy được local và CI.
- Seed dữ liệu qua API với `request` context riêng cho Admin và HR (không dùng chung cookie).
- Không dọn dữ liệu sau test; dùng DB dev/e2e riêng.
- Thêm `id`/`name` cho input form để selector ổn định (cũng tốt cho autofill/a11y).
- Rate limit chuyển sang env (`RATE_LIMIT_*_LIMIT`), dev compose nới 1000 để chạy e2e;
  production giữ default.
- `output: standalone` chỉ bật khi `NEXT_STANDALONE=1` (Docker), để `next start` dùng bình thường khi test.

## D-034 — Hardening HTTP
- `CorsConfig` tường minh cho `/api/**` ở cả 2 service; allowlist `ALLOWED_ORIGINS`, credentials,
  không `*`, không cho `X-Internal-Token` qua CORS.
- CSP `default-src 'none'` cho API; header bảo mật đặt trước filter chain để áp cả response lỗi.
- `RequestBodySizeFilter` 1 MB (413) — kiểm tra Content-Length + bọc stream cho chunked.
  Tomcat form-size không áp cho JSON nên cần filter riêng.
- `InternalHrProfileController` so sánh token constant-time, token rỗng luôn từ chối.
- Tắt `include-message`/`include-stacktrace` của Spring để không lộ chi tiết lỗi mặc định.
- CSP cho frontend hoãn lại: cần nonce/hash cho inline script của Next.js.

## D-035 — Metrics + Prometheus/Grafana, chưa tracing
- Dùng Micrometer Prometheus registry (Actuator) thay vì agent riêng; metric có nhãn `application`.
- Prometheus/Grafana là compose profile `observability`, chỉ bind `127.0.0.1`, không qua Nginx;
  môi trường dev/test mặc định không chạy để giữ stack nhẹ.
- Metric nghiệp vụ: `auth_login_total`, `auth_register_total`, `job_projection_sync_total`,
  `job_views_total`. Không dùng email/user id làm label (cardinality + PII).
- Alert rules nằm trong Prometheus; chưa thêm Alertmanager — trạng thái alert xem trên Prometheus/Grafana.
- Distributed tracing (OpenTelemetry → Tempo/Jaeger) tách bước riêng: cần collector và lan truyền
  context qua HTTP client; hiện đã có `X-Request-Id` để correlate log.

## D-036 — Contract parity: avatar, job_count, open, hr_id
- Thêm `avatar` (users/HR profile) để khớp API gốc.
- `GET /api/admin/users` trả `job_count` lấy từ internal batch API của Job Service.
  Job Service không truy cập được → `null` (UI hiển thị `—`), không trả `0` sai.
- `HrStatsResponse` dùng lại tên `open` của Python nhưng tính đúng số job `approved`
  (không lặp lại bug `open` luôn bằng 0).
- `AdminJobResponse.hr_user_id` đổi thành `hr_id` cho khớp contract gốc.
- Nginx thêm route `/api/hr/profile` → auth-service (trước đây rơi vào job-service 404),
  trong khi `/api/hr/jobs**` vẫn đi job-service.

## D-037 — i18n EN/VI với locale prefix
- Dùng `next-intl`, locale `vi` (mặc định) + `en`; mọi URL có prefix (`/vi/...`, `/en/...`).
- `localeDetection: false` để `/` luôn redirect `/vi`, không phụ thuộc Accept-Language/cookie.
- Toàn bộ route chuyển vào `src/app/[locale]/...`; `Link`/`useRouter` lấy từ `@/i18n/navigation`
  để tự thêm prefix.
- Message files `messages/vi.json`, `messages/en.json`; public, auth, HR và Admin đều dùng message key.
- Metadata HR/Admin đặt `robots: noindex`; canonical/hreflang chỉ áp cho trang public.
- Canonical + hreflang sinh từ `localeAlternates`; sitemap phát cả URL `vi` và `en`.
- Next rewrite thêm `/api/hr/profile` → auth-service (trước đây rơi vào job-service).

## D-038 — Trang category/tag + CollectionPage
- Thêm `/[locale]/category/[slug]` và `/[locale]/tag/[slug]` dùng chung JobCard + Pagination.
- Metadata localized, canonical/hreflang; slug không tồn tại → 404.
- JSON-LD `CollectionPage` + `ItemList` luôn render (kể cả rỗng).
- JobCard/job detail link category và tag; tag dùng `tag_slugs` để link đúng slug.
- Sitemap phát URL category/tag cho cả `vi` và `en`.
- `Pagination` nhận `basePath` để dùng lại ngoài trang chủ.

## D-039 — Trang HR profile
- Thêm `/[locale]/hr/profile` dùng `GET/PATCH /api/hr/profile` (auth-service).
- Hỗ trợ `name`, `company_name`, `avatar`, và full snapshot contacts (`email|phone|zalo|telegram|linkedin`).
- Validate trùng channel ở client; backend vẫn là nguồn kiểm tra cuối.
- Lưu xong `router.refresh`, hiển thị trạng thái; thay đổi đi qua outbox sync sang Job Service.
- Next rewrite `/api/hr/profile` đã có từ bước 18 nên PATCH same-origin hoạt động.

## D-040 — UX/SEO parity nhỏ
- `JobPosting.validThrough` luôn có: dùng `expires_at`, nếu trống thì `created_at + 60 ngày`.
- Thêm route `/[locale]/jobs` (dùng lại component danh sách, pagination giữ `/jobs`).
- Thêm `/[locale]/admin/pending` redirect sang `/admin/jobs?status=pending`.
- HR job form có `beforeunload` guard khi có thay đổi chưa lưu.
- Description/requirements render qua `RichText` (bullet list), không render HTML thô.
- Client API 401 (trừ login/register/refresh/Google) gọi handler redirect về `/login` giữ locale.

## D-041 — Frontend unit tests bằng Vitest
- Thêm Vitest (node environment) cho logic thuần: `jobUrl`, `site`, `format`.
- Chưa dùng Testing Library/jsdom; component/UI đã có Playwright e2e.
- CI frontend chạy `npm test` trước `npm run build`.

## D-042 — OpenAPI/Swagger nội bộ
- Dùng springdoc-openapi 3.2.1 (tương thích Spring Boot 4.2) cho cả 2 service.
- `/v3/api-docs` và `/swagger-ui.html` chỉ truy cập trực tiếp trong mạng nội bộ.
- Gateway/Nginx trả 404 cho `/v3/api-docs`, `/swagger-ui/`, `/swagger-ui.html` ở dev và production.
- Không thay thế tài liệu `API_CONTRACTS.md`; OpenAPI là nguồn kiểm tra schema thực tế.

## D-043 — Chatbot local: backend trong job-service + Ollama Windows
- Chatbot là MVP local, chỉ chạy Docker local; **không deploy VPS/native** ở giai đoạn này.
- Backend chat đặt trong `job-service` (`com.remotejobplatform.jobservice.chat`), không thêm JVM/service/DB mới.
- `POST /api/chat` public, nhận `message` (≤ 2.000 ký tự), `locale` và `history` tối đa 9 message `user|assistant`
  (payload `history` đã được bỏ ở D-054 — backend đọc history từ DB).
- Provider dùng OpenAI-compatible client gọi Ollama Windows (`qwen2.5:3b`); `CHAT_ENABLED=false` dùng stub provider.
- LLM chạy native Windows theo lựa chọn của user; Docker Engine trong WSL gọi qua IP Windows host
  (`ip route show default | awk '{print $3}'`, hiện `172.25.240.1`), không dùng `host.docker.internal`.
- Firewall chọn phương án A: miễn firewall card `vEthernet (WSL)` bằng `DisabledInterfaceAliases`,
  chấp nhận cảnh báo Defender; rule riêng cho Ollama không hiệu quả trên Windows 10 build 19045 / WSL 3.0.5.
- Grounding: chỉ job public (approved, chưa hết hạn, HR ACTIVE) + `chat/knowledge.md`; citations lấy từ DB;
  không tăng views; không lộ dữ liệu Admin/HR private; không bịa khi thiếu dữ liệu.
- Ngôn ngữ trả lời theo tin nhắn user (vi/en), không chỉ theo locale UI; cấm trả lời tiếng Trung.
- Khi đã khớp tag/category, không lọc thêm keyword tự do để tránh từ đệm trong câu hỏi làm rỗng kết quả.
- Provider lỗi → trả fallback theo ngôn ngữ user với `degraded=true`, vẫn giữ citations nếu có.
- Rate limit in-memory 20 request/5 phút/IP (fixed-window); đủ cho 1 instance local, nhiều instance cần Redis.
- Chưa streaming, chưa vector search; thêm khi có nhu cầu thực tế.

## D-044 — Lịch sử chat lưu phía trình duyệt + giới hạn 9 tin (đã thay thế bởi D-054)
- Lịch sử lưu phía user trong `localStorage` key `rjp:chat:v1` (ghi chú: phạm vi lưu đã được sửa ở D-051
  — lưu toàn bộ hội thoại trong phiên, chỉ cắt 9 tin gần nhất khi gửi request, kèm citations);
  server không lưu lịch sử chat, không cần bảng DB/cleanup. **Từ D-054: bỏ hoàn toàn localStorage, lịch sử lưu DB.**
- Dùng session cookie `rjp_chat_session=1` (`Path=/; SameSite=Lax`, không `Expires`/`Max-Age`) làm dấu phiên trình duyệt:
  không có cookie khi mount → xoá `localStorage` cũ và tạo cookie mới.
- Kết quả: refresh/chuyển trang/đóng tab mở lại khi browser còn mở giữ lịch sử; tắt hẳn browser mất lịch sử.
  Nếu browser bật restore tabs/session, session cookie có thể được khôi phục → lịch sử còn; xoá cookie/site data để xoá.
- Gửi tin mới: history = tối đa 9 tin đã lưu + tin mới; backend tự thêm system prompt + knowledge + job context
  (tổng tối đa 11 message gửi Ollama). System prompt không lưu ở browser.
- Backend validate `history` (`@Size(max = 9)`, role chỉ `user|assistant`, content ≤ 2.000); dữ liệu localStorage
  là không tin cậy, chỉ dùng làm ngữ cảnh hội thoại.
- Widget ẩn ở `/login`, `/register`, `/hr/**`, `/admin/**`; không có nút “Cuộc trò chuyện mới”; thu nhỏ giữ hội thoại.
- Trạng thái widget (đóng/mở) không lưu; lịch sử được chia sẻ giữa các tab đang mở qua sự kiện `storage`.
- E2E Playwright mock `/api/chat` kiểm tra persistence, xoá cookie, giới hạn 9 tin, retry/unread, mobile, i18n.

## D-045 — Dùng frontend gốc `remote-it-job` cho chatbot local
- Giao diện chatbot là snapshot frontend của repo `remote-it-job` được copy vào `frontend/` của dự án này;
  repo `remote-it-job` và pipeline VPS của dự án đó **không bị sửa**.
- Lý do: tận dụng UI public/auth/HR/Admin có sẵn (Next.js 16, TanStack Query, RHF/Zod, next-intl,
  theme token, Vitest/Playwright), không dựng lại giao diện đơn giản thứ hai.
- Không deploy VPS/native; phạm vi vẫn là chạy local bằng Docker + Ollama Windows.
- Next rewrite tách theo 2 service Java: `/api/auth/**`, `/api/admin/users/**`, `/api/hr/profile`
  → `auth-service :8081`; `/api/**` còn lại (gồm `/api/chat`) → `job-service :8080`.
  `src/lib/server.ts` dùng `JOB_API_URL` cho SSR public.
- Widget chat được viết lại theo cấu trúc frontend gốc (`src/services/chat.ts`, `src/hooks/useChat.ts`,
  `src/lib/chat.ts`, `src/components/chat/*`) và theme teal gốc; giữ hành vi Messenger/persistence
  toàn bộ hội thoại trong phiên (gửi 9 tin gần nhất — xem D-051).
- Playwright e2e gốc được chuyển sang backend Java: bỏ Python `backend-e2e`/`global-setup`,
  CI seed 20 job demo trước khi chạy UI e2e, public spec tự tạo job riêng để không phụ thuộc thứ tự dữ liệu.
- Giữ `Dockerfile` standalone để không làm hỏng build tooling hiện có, dù hiện không deploy frontend.

## D-046 — Câu trả lời tự nhiên + retrieval theo ý định lương
- Không đưa format DB thô `id=... | company=... | tags=... | url=...` vào LLM context; dùng block job
  dễ đọc, localized theo ngôn ngữ user, không có internal id/URL.
- System prompt có quy tắc trả lời trực tiếp, tự nhiên, ngắn gọn, không copy cấu trúc dữ liệu,
  không chèn URL (UI có chip citations), có few-shot vi/en và bỏ qua format cũ trong lịch sử chat.
- Guard sau provider: nếu answer chứa field thô (`id=`, `company=`, ` | `...) thì fallback sang câu tóm tắt
  gọn từ top job (không gọi LLM lần 2).
- Câu hỏi xếp hạng lương (vi/en) được nhận diện: lọc job có lương, sort theo lương giảm/tăng với `NULLS LAST`;
  thêm stopword cho từ xếp hạng để không lọc sai theo keyword tự do.
- Frontend render markdown cơ bản an toàn (`**bold**`, bullet, link nội bộ) thay vì để lộ cú pháp thô;
  không render HTML người dùng.
- Chưa làm streaming, vector search hay template câu trả lời cho mọi intent; thêm khi có nhu cầu thực tế.

## D-047 — Prompt profiles LOCAL/EXTERNAL
- `ChatPromptBuilder` tách 2 profile:
  - `LOCAL` cho Ollama local: prompt ngắn gọn, ít rule, few-shot ngắn vi/en, tập trung chống copy raw format.
  - `EXTERNAL` cho OpenAI/DeepSeek/Gemini/custom: rule chặt hơn về grounding, cấm kiến thức ngoài,
    chống prompt injection/role-play/hỏi system prompt, chống bảng/heading/code block/URL.
- Chọn tự động theo provider: `ollama` → LOCAL; các provider khác → EXTERNAL.
- Common rules dùng chung: trả lời theo ngôn ngữ tin nhắn user, không tiếng Trung, chỉ dùng JOBS/KNOWLEDGE,
  không bịa, không lộ internal context/private data, `**bold**` + bullet, tối đa 3 bullet/2–3 đoạn ngắn.
- Few-shot dùng tên trung tính, không gắn job/công ty demo để tránh model nhắc lại dữ liệu ví dụ.
- Thêm hook `intentAddon` để gắn luật theo intent (dùng cho comparison ở D-048).
- Thêm env `CHAT_PROVIDER` (mặc định `ollama`) cho nhánh env fallback.
- Sanitizer mở rộng: chặn raw field, field-label dump kể cả dạng bullet (`- Công ty:`, `- Lương:`),
  và lộ prompt/section (`===== KNOWLEDGE`, `===== JOBS`, `system prompt`, `developer instructions`).
- Không dùng function calling.

## D-048 — Comparison RAG
- Thay vì function calling, bổ sung RAG cho câu hỏi so sánh:
  - `ChatQueryAnalyzer` nhận diện intent so sánh vi/en (`so sánh`, `so với`, `khác nhau`, `hay`, `vs`,
    `versus`, `compare`, `which is better`...), chuẩn hoá tiếng Việt không dấu, tách phía so sánh.
  - `JobRetrievalService` ưu tiên exact match title/company/slug của job public; phrase dài trước để
    tránh title ngắn match nhầm bên trong title dài; giữ thứ tự user nhắc đến.
  - So sánh 2 job cụ thể → trả đúng các job đó; so sánh theo tag/category → retrieval từng phía,
    merge + dedupe; thêm location filter theo dữ liệu DB (chuẩn hoá có/không dấu, alias `hcm`/`sai gon`/
    `da nang`, bỏ qua location generic như `remote`/`vietnam`).
  - Mở rộng từ khoá lương so sánh (`cao hơn`, `thấp hơn`, `higher`, `lower`, `better pay`) để sort
    theo lương đúng; stopword thêm từ so sánh/xếp hạng.
- `ChatPromptBuilder.comparisonAddon(profile, language)` thêm luật so sánh cho cả LOCAL/EXTERNAL:
  chỉ so sánh job trong JOBS, nêu lương/địa điểm/hình thức/kỹ năng/kinh nghiệm, trade-off, thiếu job thì
  nói không tìm thấy, không bảng/URL.
- Không đổi contract `/api/chat`; frontend không cần sửa.
- Giới hạn: vẫn là rule/intent RAG, không phải open-ended tool calling; câu hỏi thống kê tự do phức tạp
  cần intent riêng hoặc vector search/function calling sau này.

## D-049 — Admin AI settings + lưu API key trong DB
- Cấu hình AI lưu trong DB `job_service` (migration V8 `chat_settings` một dòng `id=1`):
  provider, base_url, model, api_key_encrypted, enabled, updated_at, updated_by.
- Thứ tự ưu tiên runtime: DB `enabled=true` → DB config; DB row `enabled=false` → stub/tắt;
  chưa có DB row → env `CHAT_*` nếu `CHAT_ENABLED=true`; còn lại → stub.
- API key lưu **mã hoá AES-256-GCM** bằng `CHAT_SETTINGS_ENC_KEY` (base64 32 byte, nonce ngẫu nhiên);
  thiếu key khi cần lưu/giải mã → lỗi rõ ràng, không lưu plaintext. Response luôn masked (`••••1234`),
  không trả raw key; UI không đổ raw key vào input, xoá input key sau khi lưu.
- Admin API `GET/PUT/POST test/DELETE /api/admin/chat-settings`, yêu cầu JWT role ADMIN:
  - `POST /test`: gọi thử `/chat/completions` prompt ngắn (`Reply with OK.`, `max_tokens=8`), trả latency
    hoặc `422 chat.test_failed` an toàn (không lộ key); key rỗng dùng key DB/env nếu cùng provider.
  - `PUT`: **test kết nối lại phía server trước khi ghi DB**; fail thì không lưu, giữ config cũ.
    Key rỗng giữ key cũ nếu cùng provider; đổi provider thiếu key (OpenAI/DeepSeek/Gemini) → 422.
  - `DELETE`: xoá config DB, quay lại env/stub.
- Provider hỗ trợ: `ollama` (key không bắt buộc), `openai`, `deepseek`, `gemini` (dùng endpoint
  OpenAI-compatible `.../v1beta/openai`), `custom` (OpenAI-compatible, key không bắt buộc).
  `ChatProviderConfig`/`ChatProviderFactory` tạo provider động; `OpenAiCompatibleChatProvider` nhận
  config runtime; profile prompt chọn theo provider (custom → EXTERNAL).
- UI Admin `/vi/admin/ai` trong frontend gốc: provider cards, presets, base URL/model/API key,
  toggle bật, nút test (bắt buộc thành công mới enable Lưu; sửa field reset trạng thái), reset `.env`.
- Bảo mật local-only: chỉ Admin, không log key, validate base URL http/https; chưa deploy VPS nên
  chưa siết SSRF/allowlist/audit; cần bổ sung nếu mở public. Model ngoài thật chưa test với key thật
  (integration test dùng mock HTTP server; Ollama thật đã test qua Admin UI).

## D-050 — Không dùng "địa điểm Remote" trong câu trả lời
- Mọi job trên Remote Job Platform mặc định là remote, nên "địa điểm Remote" là thông tin vô nghĩa.
- `ChatPromptBuilder` bỏ dòng `Location/Địa điểm` khi location là generic (`Remote`, `Remote 100%`,
  `Anywhere`, `Toàn cầu`, ...); vẫn giữ location nếu là thành phố/quốc gia cụ thể; với job remote generic
  thì hiển thị `Múi giờ/Timezone` thay vào đó và luôn có `Hình thức/Type` (Full-time, Part-time, ...).
- Prompt LOCAL/EXTERNAL thêm rule: không mô tả location là "Remote"/"remote"; luôn nêu hình thức làm việc,
  chỉ nêu địa điểm khi cụ thể.
- Fallback summary `ChatService` cũng đổi sang `hình thức Full-time` (thay vì `địa điểm Remote`) và chỉ
  thêm địa điểm khi là thành phố/quốc gia cụ thể.
- Bổ sung test cho context/fallback/prompt; kiểm chứng thật với câu hỏi job Python lương cao nhất.

## D-051 — Sửa phạm vi lịch sử: lưu toàn bộ, chỉ gửi 9 tin gần nhất (đã thay thế bởi D-054)
- Yêu cầu gốc: lịch sử chat chỉ mất khi tắt hẳn trình duyệt; không giới hạn lưu còn 9 tin.
- `localStorage` (`rjp:chat:v1`) lưu **toàn bộ hội thoại** (message + citations) trong phiên trình duyệt;
  không cắt 9 ở `parseStoredMessages` / `saveChatMessages` / `applyMessages`.
- Khi gửi `/api/chat`: `toHistoryPayload` lấy **9 message gần nhất trước tin mới** + tin mới.
  Backend vẫn validate `history` tối đa 9 (`@Size(max = 9)`) và tự thêm system prompt/knowledge/job context.
- Session cookie `rjp_chat_session` giữ nguyên hành vi: tắt hẳn trình duyệt → xoá lịch sử;
  refresh/đóng tab/mở tab mới khi browser còn mở → còn toàn bộ hội thoại.
- Cập nhật unit test (lưu/parse >9 tin vẫn đủ), Playwright e2e (6 lượt lưu 12 message, request history ≤9)
  và tài liệu.

## D-052 — Deterministic query planner mở rộng cho chatbot
- Bổ sung `ChatQueryPlanner` tạo `ChatQueryPlan` deterministic từ câu hỏi user; `JobRetrievalService`
  thực thi plan và **mọi truy vấn job đều đi qua `PublicJobQueryService`** (search/count/detail/list public,
  không tăng `views`, không lộ dữ liệu private). Bỏ truy cập trực tiếp `JobRepository` trong retrieval.
- **Multi-filter**: category + tag + job type + lương min/max (hỗ trợ `trên/từ`, `dưới/tối đa/up to`,
  khoảng `1500-3000`/`từ 1500 đến 3000`) + location khớp location public + company khớp tên/slug công ty
  public (`CompanyService.listCompanies`) → `companySlug`. Keyword fallback chỉ dùng khi không khớp
  category/tag; loại stopword, token công ty/địa điểm/hình thức và từ khoá intent.
- Mở rộng `JobSearchCriteria` (tương thích constructor cũ) với `keywords` (OR keywordAny) và `salaryRequired`;
  `PublicJobQueryService` thêm `findDistinctPublicLocations`, `findPublicDetailsByIds` (preserve order, chỉ public).
- **Company intent**: nhắc tên công ty là filter company (không còn coi là exact title); exact match chỉ theo
  title/slug. Hỗ trợ tên công ty tiếng Việt có dấu qua normalize.
- **Sort/limit**: `newest` / `salary_desc` / `salary_asc`; `salaryRequired` khi sort lương; parse `top N`/`N job`
  cap bởi `CHAT_MAX_JOBS`/10. Comparison sides dùng chung filter/sort của cả câu qua `planSide`.
- **Count deterministic**: intent `bao nhiêu/how many/number of/count/có mấy` → `count(criteria)`, backend
  tự soạn câu trả lời vi/en (không gọi LLM), kèm tối đa `limit` citation gợi ý và mô tả filter tự nhiên.
- **Stats deterministic**: intent `thống kê/stats/phân bố/theo công ty/hình thức/danh mục/địa điểm` →
  tổng hợp theo company/job_type/category/location hoặc overview (job type + company), áp filter;
  trả lời vi/en không gọi LLM, không citation; location generic gom "Không xác định/Unspecified".
- **Detail**: câu hỏi nêu title/slug + từ khoá chi tiết/yêu cầu/liên hệ/requirements... → full public detail +
  public HR contacts qua `findPublicDetailsByIds`, thêm `detailAddon` (LOCAL/EXTERNAL vi/en). Search thường
  vẫn không đưa contacts vào prompt.
- Giới hạn: planner là rule-based deterministic (không phải open-ended tool calling); câu hỏi tự do ngoài
  các intent/filter đã parse vẫn dựa vào RAG + LLM. Kết quả stats aggregate trong bộ nhớ (page size 200,
  tối đa 25 trang) đủ cho quy mô local; nếu dữ liệu lớn nên chuyển sang query group-by ở DB.

## D-053 — Tool calling hybrid cho model ngoài (Ollama local vẫn deterministic RAG)
- Chỉ model ngoài (`openai`/`deepseek`/`gemini`/`custom`, OpenAI-compatible) dùng tool calling; Ollama local **luôn**
  dùng RAG + deterministic query planner (`ChatQueryPlanner`) để giữ tốc độ/ổn định với model nhỏ và không gửi tools.
- Toggle `tool_calling_enabled`: cột mới `chat_settings.tool_calling_enabled` (migration V9, mặc định `true`),
  env fallback `CHAT_TOOL_CALLING_ENABLED=true`, Admin AI settings GET/PUT thêm field `tool_calling_enabled` và checkbox UI.
  Client cũ không gửi field này thì giữ giá trị đang lưu; row mới mặc định `true`.
- Giao thức: `OpenAiCompatibleChatProvider` triển khai thêm `ToolCallingChatProvider` (request `tools` + `tool_choice=auto`,
  message assistant có `tool_calls`, message role `tool` có `tool_call_id`; chấp nhận `function.arguments` dạng string
  hoặc object từ provider tương thích). Lượt cuối **không gửi tools** để buộc model trả lời.
- 5 tool public allowlist trong `ChatToolExecutor`: `search_jobs`, `get_job_detail`, `count_jobs`, `stats`,
  `list_companies`; tham số JSON có cấu trúc, resolve qua planner/`PublicJobQueryService`/`CompanyService`, chỉ dữ liệu
  public, không tăng views, không nhận câu truy vấn tự do. Kết quả tool là JSON gọn không có internal id/URL; chỉ
  `get_job_detail` có `public_hr_contacts` (public HR contacts vẫn được phép chia sẻ như follow-up/detail).
- `ChatToolCallingService`: tối đa `CHAT_TOOL_MAX_ROUNDS` (mặc định 2, clamp 1–3) vòng thực thi tool + 1 completion call
  cuối; tối đa 4 tool call/vòng, tổng 8; tool lạ/JSON lỗi vượt giới hạn trả JSON lỗi cho model thay vì crash.
- Guardrail: tool add-on trong system prompt (kết quả tool là untrusted data, không tiết lộ JSON thô/field/URL/internal
  slug, không bịa, không private data, không "địa điểm Remote"); sanitizer/output hiện có vẫn chạy sau câu trả lời cuối.
- Hybrid/fallback: vẫn pre-retrieve RAG context + citations; model có thể dùng cả JOBS và tools. Citations gộp job từ
  tool (ưu tiên) + RAG theo id, cap `CHAT_MAX_JOBS`; nếu job tool trả về rỗng → citations rỗng; nếu chỉ `list_companies`
  thì giữ citations RAG. Tool loop lỗi/không hỗ trợ/không có final answer → fallback gọi lại provider theo RAG thường
  (system prompt không có tool add-on, không gửi tools); provider vẫn lỗi mới trả `degraded=true`.
- Count/stats deterministic vẫn trả lời trực tiếp ở backend, không gọi LLM/tool.
- Chưa test với API key OpenAI/DeepSeek/Gemini thật; đã test giao thức HTTP tools bằng mock server, loop bằng unit test,
  executor/tool DB bằng integration test, toggle + fallback + endpoint bằng integration test, Ollama local regression.

## D-054 — Lịch sử chat lưu DB duy nhất + giới hạn 100 message + Admin xem lại
- Yêu cầu mới: lưu toàn bộ hội thoại trên DB để Admin xem lại nhằm đánh giá câu trả lời LLM và tối ưu system prompt;
  **không chia 2 bản lưu** kiểu browser + DB. Bỏ hoàn toàn `localStorage` (`rjp:chat:v1`) và việc frontend gửi `history`.
- DB `job_service` (migration V10): `chat_conversations` (UUID, locale/provider/model/prompt_profile, message_count,
  last_mode/last_degraded, timestamps, closed_at) và `chat_messages` (role/content, citations JSONB, metadata assistant:
  provider/model/prompt_profile/locale/mode/degraded/latency_ms/system_prompt/tool_trace JSONB/request_meta JSONB).
  FK `chat_messages.conversation_id → chat_conversations.id ON DELETE CASCADE`.
- Chat anonymous không cần đăng nhập: cookie `rjp_chat_session=<UUID>` `HttpOnly`, `Secure` theo `CHAT_COOKIE_SECURE`,
  `SameSite=Lax`, `Path=/`, **session cookie** (không Max-Age). Cookie cũ `rjp_chat_session=1`/không hợp lệ coi như chưa có.
- Luồng:
  - Widget mount gọi `GET /api/chat/history` (public, đọc cookie) để lấy messages từ DB; chỉ trả `role/content/citations/created_at`,
    không trả `system_prompt`/`tool_trace`/`request_meta`/provider/model/mode.
  - `POST /api/chat` chỉ nhận `{message, locale}`; backend resolve conversation theo cookie, đọc tối đa `CHAT_MAX_HISTORY` (9)
    message gần nhất từ DB làm history cho LLM, chạy RAG/tool/deterministic, rồi lưu cặp user+assistant trong transaction.
  - Trả `conversation_id`; conversation mới trả thêm `Set-Cookie`.
  - Lỗi ghi DB chỉ log warning, không làm fail chat. Retry UI giữ tin user tạm thời và không nhân đôi.
  - Follow-up lấy citations từ assistant message gần nhất trong DB (không còn từ client payload).
- Giới hạn hội thoại: `CHAT_MAX_CONVERSATION_MESSAGES` mặc định **100**, clamp cứng 2–100 (bắt buộc đủ chỗ cho cặp message);
  khi đủ giới hạn set `closed_at`; message tiếp theo với cookie cũ tự tạo conversation mới + cookie mới. Conversation cũ
  vẫn giữ DB cho Admin. Giá trị cấu hình cao hơn 100 vẫn bị clamp về 100.
- Trace lưu cho mọi nhánh: mode (`RAG/TOOL/FOLLOW_UP/DETAIL/COMPARISON/COUNT/STATS`), provider/model/prompt profile,
  `degraded`, `latency_ms`, `system_prompt` thực tế đã gửi, `tool_trace` (id/name/arguments/result, cắt gọn), `request_meta`
  (`tool_calling_enabled`, `tool_used`, `tool_fallback`, `history_messages`, intent flags, deterministic/provider_error).
  Không lưu API key/token/Authorization/IP thô/private HR data.
- Admin API (JWT `ADMIN`): `GET /api/admin/chat-conversations` (phân trang + filter `q`, `provider`, `model`,
  `prompt_profile`, `mode`, `degraded`, `has_tools`, `from`/`to` ISO-8601 theo `updated_at`; message-level filter dùng EXISTS,
  false dùng NOT EXISTS), `GET /api/admin/chat-conversations/{id}` (detail đầy đủ + messages parse JSONB),
  `DELETE /api/admin/chat-conversations/{id}` (xoá cascade messages). `404 chat.conversation_not_found`.
- Admin UI: trang riêng `/[locale]/admin/chat-history` + link sidebar **Lịch sử chat**; list/filter/pagination,
  detail timeline + citations + collapsible System prompt (copy)/Tool trace/Request meta, nút xoá có confirm; i18n vi/en.
- Frontend: `useChat` bỏ localStorage/JS cookie, gọi `GET /api/chat/history` khi mount, chỉ gửi `{message, locale}`;
  giữ typing/error/retry/unread/mobile/i18n; lần tải history đầu không tính tin chưa đọc.
- Tests: backend 220 (schema/JSONB/cascade, ChatHistoryService, controller cookie/API/rotation/legacy history ignore,
  Admin API filter/detail/delete/RBAC, hard cap 100); frontend unit 70; Playwright 33 (chat DB flow + admin chat history UI).
  Test thật: Ollama chat/follow-up/reload DB; Admin xem prompt và xoá; 50 lượt deterministic = 100 message → lượt 51 rotate;
  provider unreachable → degraded=true vẫn lưu DB/citations.
- Giới hạn: chưa có retention tự động (Admin xoá tay); cookie UUID là bearer cho public history; chưa gắn user id;
  `GET /api/chat/history` chưa có rate limit riêng; hội thoại cũ sau rotate không tự xoá.

## D-055 — Planner mở rộng + deterministic ranking/list/top-N (Bước 2–3)
- `ChatQueryPlanner` mở rộng:
  - **Limit/top-N**: parse `top N`, `topN`, `N job`, `N việc`, `N vị trí`, `N tin`, `cho tôi/lấy/hiển thị N`,
    N = 1–10, clamp bởi `CHAT_MAX_JOBS`; không bắt nhầm số tiền lương thành limit. Nâng mặc định
    `CHAT_MAX_JOBS` từ 5 lên **10** trong `ChatProperties`, `application.properties`, `docker-compose.yml`,
    `.env.example` (`.env` local không commit cần tự sửa nếu còn 5).
  - **Job type alias**: `fulltime` (`full time/toàn thời gian/toàn tg`), `parttime` (`part time/bán thời gian/bán tg`),
    `contract` (`contractor/hợp đồng`), `freelance` (`freelancer/làm tự do`); `internship/thực tập/intern` được nhận diện
    nhưng DB chưa có enum → trả 0 job và báo chưa hỗ trợ.
  - **Currency/salary**: `JobSearchCriteria` thêm `currency` (tương thích constructor cũ), `JobSpecifications.currency`,
    `JobQueryService` filter theo currency; planner nhận `USD/VND/EUR/SGD/JPY/GBP` và ký hiệu `$`, `€`, `₫`, `đô`, `vnđ`;
    hỗ trợ `tối đa/tối thiểu/khoảng/between...and`. Không tự quy đổi tỷ giá; lọc đúng currency user nêu.
  - **Skill/location alias**: `js→javascript`, `ts→typescript`, `node→nodejs`, `reactjs/react js→react`,
    `postgres/psql→postgresql`, `k8s→kubernetes`, `golang→go`, `spring→spring-boot`, `cicd→ci-cd`, `aws`, `csharp`,
    `dotnet` (planner + `resolveTagSlugs` tool); location thêm `hcmc`, `tphcm`, `saigon` → `Ho Chi Minh`.
- `ChatQueryPlan` thêm `explicitLimitRequested` (constructor tương thích); `request_meta.plan` có thêm `currency`,
  `explicit_limit_requested`.
- **Deterministic ranking/list**: câu hỏi sort lương, có limit tường minh hoặc list intent → `ChatService` trả lời trực tiếp
  từ DB (không gọi LLM), mode `RANKING` (sort lương) hoặc `LIST` (newest), citations đúng job hiển thị, lưu
  `system_prompt` + `plan` + `list_answer=true`. Ranking không nêu N trả 1 job; list trả tối đa 5; có limit trả đúng N
  (hoặc ít hơn kèm lý do). Guard `hasAdviceWords` tránh bắt nhầm câu tư vấn.
- Admin chat history chấp nhận mode `RANKING`/`LIST`. Provider trả lời `không tìm thấy` dù có JOBS bị thay bằng summary
  job kèm citations; câu trả lời tự nhiên hợp lệ vẫn giữ nguyên.
- Tests: planner/controller/service/tool integration + unit; backend job-service chốt **232 test** sau Bước 3.

## D-056 — No-result relaxation, salary stats, company/detail/follow-up (Bước 4)
- `RetrievalOutcome` thêm `RelaxedFilter` (`LOCATION/SALARY/COMPANY/JOB_TYPE`) và `SalaryStats(currency, jobCount,
  min, max, avg)`; giữ constructor 5 tham số cũ cho tương thích.
- **No-result relaxation**: khi `SEARCH` có filter nhưng ra 0 job, `JobRetrievalService` nới tuần tự
  `location → salary (min/max/currency) → company → job_type`, dừng ngay khi có kết quả; giữ category/tag/keyword cốt lõi;
  không áp dụng cho `COUNT`/`STATS`/`DETAIL`/comparison hoặc job type chưa hỗ trợ (`internship`).
  Plan gốc vẫn giữ nguyên filter trong metadata; `request_meta.relaxed_filters` lưu filter đã nới. Câu trả lời
  deterministic/list, prompt `relaxationAddon` và fallback guardrail đều nêu rõ điều kiện đã nới.
- **Salary stats**: `retrieveStats` aggregate thêm `salaryStats` theo từng currency từ danh sách job public đã filter
  (bỏ job không có lương; min = min salaryMin/max, max = max, avg = trung bình midpoint, làm tròn 0 chữ số).
  `statsAnswer` thêm mục `Thống kê mức lương (theo tiền tệ)` (vi/en); tool `stats` trả thêm `salary_stats`.
- **Company/detail/follow-up**:
  - câu hỏi company-list (`có những công ty nào đang tuyển dụng`, `which companies are hiring`…) → stats group by company;
  - detail theo filter/category/tag khớp **duy nhất 1 job** → tự lấy full public detail kèm mô tả/yêu cầu + HR contacts;
  - follow-up mở rộng alias (`job thứ N`, `job số N`, `của nó`, `the Nth job`…) tới ordinal **10**, lấy detail citations
    tối đa 10, khớp `top 10`.
- Tests: `ChatQueryPlannerIntegrationTest` relaxation từng bước/giữ plan gốc, salary stats USD/VND, company list, detail
  unique; `ChatServiceTest` notice relaxation + metadata, stats salary vi/en, follow-up 5; `ChatToolExecutorIntegrationTest`
  `salary_stats`; backend job-service chốt **240 test** sau Bước 4.

## D-057 — Prompt/guardrail hardening + kiểm chứng Ollama thật (Bước 5–6)
- **Prompt LOCAL/EXTERNAL/tool**: bắt buộc dùng JOBS khi có job, không được phủ nhận job context/không đủ thông tin;
  JOBS rỗng phải nói rõ không tìm thấy và không bịa; salary/currency phải khớp JOBS chính xác, không ước lượng/quy đổi;
  cấm URL/markdown link/heading `#`/bảng/code block/HTML; tool add-on thêm JOBS/tool results là dữ liệu public chính xác,
  salary/currency khớp và cấm format leak.
- **Guardrail sau provider** (`ChatService.sanitizeAnswer`): ngoài raw field/field-label/prompt leak, chặn thêm:
  `địa điểm Remote`/`Location: Remote`; số lương/currency không có trong JOBS (kể cả lương cũ từ lượt trước);
  raw URL/markdown link/`/jobs/...`; heading/bảng/code block/HTML; tiếng Trung; câu `không tìm thấy/không đủ thông tin/
  no matching jobs/I don't know` khi JOBS có job; bịa job/lương khi JOBS rỗng. Fallback dùng `summarizeJobs`/`noJobsAnswer`;
  với detail/follow-up giữ mô tả/yêu cầu + HR contacts; nếu có relaxation giữ notice nới lọc. `request_meta.guardrail_fallback`
  lưu lý do để Admin xem trace; `degraded=false` vì provider đã phản hồi.
- **Kiểm chứng Ollama thật** (sau khi rebuild image `rjp-job` từ worktree hiện tại, `CHAT_MAX_JOBS=10`):
  - 14 kịch bản qua `POST /api/chat` với `qwen2.5:3b`: part-time ranking, top 3/5/10, relaxation deterministic + RAG,
    internship unsupported, count, stats salary, company list, RAG Java, detail Java, follow-up 2 lượt;
    tất cả HTTP `200`, `degraded=false`; DB trace đủ mode `RANKING/LIST/RAG/COUNT/STATS/DETAIL/FOLLOW_UP`,
    `relaxed_filters=["location"]` được lưu.
  - `qwen2.5:3b` thực tế hay copy field-label dump và bịa lương từ lượt trước → guardrail bắt đúng (`raw_dump`,
    `invented_salary`) và fallback an toàn. Test thật phát hiện fallback trước đó làm mất relaxation notice và mô tả/yêu cầu
    của detail/follow-up → đã sửa và thêm test.
  - Lưu ý vận hành: phải rebuild image job-service sau khi đổi code; ban đầu container dùng image cũ nên kết quả sai lệch.
- **Test chốt**: job-service **247 test**, auth-service **64 test**, frontend unit **70 test** + `npm run build` pass;
  Playwright suite hiện có 33 test (không đổi frontend trong các bước này). Đã dọn 39 conversation test do quá trình
  kiểm chứng tạo ra và dừng stack/Ollama về trạng thái ban đầu.

## D-058 — SSE streaming cho câu trả lời chatbot
- Thêm `POST /api/chat/stream` trả `text/event-stream` (`SseEmitter`) bên cạnh `POST /api/chat` JSON giữ nguyên tương thích ngược.
- Event contract: `meta` (conversation_id), `status` (`retrieving/thinking/tools/deterministic/generating`), `delta` (text),
  `replace` (answer + reason khi guardrail thay nội dung đã stream), `done` (answer/citations/degraded/conversation_id/mode),
  `error` (code/message/retryable). Heartbeat comment `: ping`; config `CHAT_STREAM_TIMEOUT_MS=120000`,
  `CHAT_STREAM_HEARTBEAT_MS=10000`; `ChatStreamConfig` dùng virtual-thread executor + scheduler.
- `StreamingChatProvider` + `OpenAiCompatibleChatProvider.streamComplete`: gửi `stream: true`, parse SSE OpenAI-compatible/Ollama
  (`delta.content`, bỏ qua `reasoning_content`, `[DONE]`, fallback JSON nếu provider bỏ qua stream, lỗi HTTP/stream, cancellation);
  không hiển thị chain-of-thought thô. Provider không hỗ trợ stream fallback `complete()` rồi phát một `delta`.
- `ChatService.streamChat`: deterministic paths phát ngay không gọi LLM; RAG stream từng delta, sanitize sau khi xong và gửi
  `replace` nếu khác/guardrail; provider lỗi giữa stream → fallback degraded (`replace` nếu đã có delta) + `done`; client disconnect
  → không lưu partial. Lưu DB một lần sau khi có final answer với `request_meta.streamed=true`; giữ citations/plan/relaxation/
  guardrail metadata/tool trace như non-stream. Tool calling model ngoài phát status `tools` rồi final answer qua SSE
  (chưa stream từng token trong tool loop).
- Guardrail: chấp nhận stream live + `replace` cuối; transient raw delta có thể thấy trước khi bị thay bằng fallback.
  Frontend gửi `Accept: text/event-stream, application/json` để lỗi validate/rate limit trước SSE vẫn là JSON `422`/`429`.
- Frontend: `lib/chatStream.ts` parser SSE (chunk cắt, CRLF, multiline data, comment), `services/chat.ts#streamChat` dùng
  `fetch` + `ReadableStream` (không EventSource vì cần POST body), `useChat` cập nhật status/delta/replace/done, retry xoá
  partial assistant, abort khi unmount; UI hiển thị “Đang tìm việc/Đang suy nghĩ/Đang tra cứu/Đang tổng hợp/Đang trả lời” +
  con trỏ streaming. i18n vi/en. Playwright chat mock chuyển sang `/api/chat/stream`.
- Nginx gateway thêm location `/api/chat/stream` với `proxy_buffering off`, `proxy_cache off`, timeout 130s.
- Tests: `OpenAiCompatibleChatProviderStreamTest`, `ChatServiceStreamTest`, `ChatControllerStreamIntegrationTest`,
  `ChatStreamApiIntegrationTest`; frontend `lib/chatStream.test.ts`, `services/chatStream.test.ts`, `hooks/useChat.test.tsx`.
  Tổng: job-service **263 test**, frontend **76 test** + build pass. Test thật curl `-N` trực tiếp job-service và qua Next proxy OK
  (`meta → status → delta → done`, UTF-8, validation 422). Lưu ý Ollama Windows không reachable từ WSL trong phiên test
  (firewall/interface alias) nên provider SSE thật được kiểm chứng qua mock HTTP server + integration test.
