# Project State

## Current Phase
Local Docker stack + Chatbot MVP (frontend gốc remote-it-job, RAG so sánh, prompt profiles, Admin AI settings,
lịch sử chat lưu DB + Admin xem lại, Ollama/Windows + model ngoài).
Deploy VPS/native tạm dừng theo phạm vi hiện tại.

## Completed
- Ubuntu 24.04 on WSL2
- Java 21
- Maven available
- Git available
- Docker Engine available
- Repository initialized with microservices monorepo structure
- Job Service scaffold: Spring Boot 4.2.0, Java 21, Maven Wrapper
- PostgreSQL + Flyway migrations V1–V10: categories, tags, hr_profiles, jobs, job_tags, job_views, hr_profile_contacts,
  chat_settings (gồm tool_calling_enabled), chat_conversations, chat_messages
- JPA entities for the job read model
- Public `GET /api/jobs` with keyword/category/tags/job type/salary/location/timezone filters and offset pagination
- Public `GET /api/jobs/{id}` with HR contacts and 24h view deduplication
- Public `GET /api/categories`, `GET /api/tags` returning active catalog data
- Internal `PUT /internal/hr-profiles/{hrUserId}` with versioned full-snapshot sync and contacts replacement
- Auth Service scaffold on port 8081 with Flyway `users` migration
- `POST /api/auth/register` for HR, Argon2id password hashing, lowercase email, `PENDING` status
- `POST /api/auth/login` issuing RS256 access JWT in HttpOnly cookie
- `GET /api/auth/me` validating access JWT and loading current user
- Opaque refresh token in `sessions` with 7-day TTL and rotation
- `POST /api/auth/refresh`, `POST /api/auth/logout`
- Admin HR management: list/filter, approve, block (revokes sessions), unblock
- Projection outbox with immediate post-commit sync and scheduled retry/backoff to Job Service
- `user_contacts` + `GET|PATCH /api/hr/profile` with full-snapshot contacts and version bumping
- BLOCKING/UNBLOCKING transitional statuses with Job Service ACK and `202 Accepted`
- Auth Service publishes `GET /api/auth/jwks`; Job Service verifies access JWT (JWKS cache or static key)
- Job Service HR job APIs: list/get/create/update/submit/close/delete with ownership checks
- Job Service Admin moderation: list/pending/approve/reject/hide/unhide/delete
- Job Service HR job stats and scheduled `approved → expired` transition
- Job Service admin catalog CRUD (category/tag create/update/deactivate with slug rules)
- `/api/health` with DB check in both services; compose healthchecks use it
- CSRF origin verification + security headers + production config guards
- Correct 405/415 error mapping
- `docs/SECURITY.md`
- Google OAuth login/callback with state cookie, link-by-email, and `501` when unconfigured
- Docs: `DATABASE_SCHEMA`, `PROJECT_MAP`, `CONTRIBUTING`; ARCHITECTURE/DEPLOYMENT/SECURITY/TESTING/API_CONTRACTS updated
- API parity with the Python project: 41/41 routes, plus 4 Java-only endpoints
- E2E smoke script covering approve → projection → job → public → view dedup → block/unblock → hide/unhide
- E2E GitHub Actions workflow (manual + nightly)
- Frontend slice 1: Next.js 16 app with public job list (filters, pagination) and detail page
- CI job for frontend (`npm ci` + `npm run build`)
- Nginx gateway in compose routing `/api/auth/**` and `/api/**`, blocking `/actuator`
- Actuator (health/info/metrics) and `X-Request-Id` correlation with MDC logging
- Frontend slice 2: login/register/logout, Google entry, HR dashboard with stats, job list actions,
  create/edit job form, pending-account notice
- Frontend slice 3: Admin dashboard, HR approval/blocking, job moderation with reject reason,
  catalog management (create/edit/deactivate/reactivate)
- Stable JWT key provider (env-based), verified token survives auth-service restart
- Production compose with GHCR images, Nginx TLS template, certbot renewal
- `deploy.yml` publishing images; `scripts/backup.sh` for both databases
- Frontend SEO: slug URLs `/jobs/{slug}-{id}`, canonical/OpenGraph, JSON-LD (WebSite, ItemList,
  JobPosting, BreadcrumbList), dynamic `sitemap.xml` and `robots.txt`
- Playwright UI e2e (18 tests) with CI job `frontend-ui`
- Vitest unit tests (14 tests) for URL, site metadata and format helpers; run in CI
- Internal OpenAPI/Swagger for both services (springdoc), blocked at the gateway
- HTTP hardening: explicit CORS, API CSP, 1 MB body limit (413), constant-time internal token,
  no default error details
- Observability: Micrometer Prometheus metrics, business counters, Prometheus + Grafana compose
  profile, provisioned dashboard and alert rules
- Contract parity: `avatar`, admin `job_count` (internal batch API), `open` HR stat, `hr_id`;
  Nginx route `/api/hr/profile` → auth-service
- i18n VI/EN: next-intl, locale prefix `/vi` `/en`, language switcher, localized
  public/auth/HR/Admin UI, canonical + hreflang, sitemap both locales
- Category/tag pages with CollectionPage JSON-LD, internal links and sitemap entries
- HR profile page with avatar and contact-channel management
- UX/SEO parity: `/jobs`, `/admin/pending`, default `validThrough`, dirty-form guard,
  RichText bullets, client session-expired redirect
- Auth Service rate limiting for login/register/refresh/change-password
- `POST /api/auth/change-password` with session revocation
- `infrastructure/docker-compose.yml`: PostgreSQL + auth-service + job-service with healthchecks
- Multi-stage Dockerfiles for both services and `infrastructure/.env.example`
- `docs/DEPLOYMENT.md` for local Docker workflow
- GitHub Actions CI: build + `./mvnw -B verify` for both services
- `docs/TESTING.md` describing test layers and CI
- Optional admin seed from `ADMIN_EMAIL`/`ADMIN_PASSWORD`
- `docs/DECISIONS.md` records the projection/versioning/internal-auth decisions
- Integration tests with Testcontainers PostgreSQL
- Chatbot local MVP:
  - `POST /api/chat` trong job-service, provider OpenAI-compatible gọi Ollama Windows
    (`qwen2.5:3b`), stub provider khi `CHAT_ENABLED=false`
  - Retrieval job public theo category/tag/loại hình/lương/keyword/location + `chat/knowledge.md`
  - **Deterministic query planner** (`ChatQueryPlanner` + `PublicJobQueryService`): multi-filter (category/tag,
    company, job type + alias, lương min/max + currency, địa điểm + alias, skill alias), exact title/slug, sort
    `newest`/`salary_desc`/`salary_asc`, limit `top N` 1–10 (mặc định `CHAT_MAX_JOBS=10`); trả lời deterministic
    không gọi LLM cho **ranking/list** (`RANKING`/`LIST`), **count** (`bao nhiêu/how many`), **stats**
    (theo công ty/hình thức/danh mục/địa điểm/overview + **salary stats theo currency**) và **company list**;
    **no-result relaxation** tuần tự location→salary→company→job_type (giữ plan gốc + `relaxed_filters`);
    **detail** lấy full public detail + HR contacts, tự fallback detail khi filter khớp duy nhất 1 job
  - **Company page + public query API**: `GET /api/companies`, `GET /api/companies/{slug}`, filter `company_slug`
    + sort trên `GET /api/jobs`, `company_slug` trong job list/detail, trang SSR `/[locale]/company/[slug]`
    (JSON-LD, pagination) và link công ty từ JobCard/job detail
  - **Follow-up RAG**: dùng `citations` của assistant message gần nhất trong conversation lưu DB; backend verify job public,
    resolve `job đó / job đầu tiên / job thứ N / job số N / của nó / the Nth job` tới N=10, trả full public detail +
    HR contacts; prompt add-on theo profile
  - **Tool calling hybrid (model ngoài)**: `ToolCallingChatProvider` + `ChatToolCallingService` + `ChatToolExecutor`
    với 5 tool public (`search_jobs`, `get_job_detail`, `count_jobs`, `stats`, `list_companies`); loop tối đa 2 vòng
    tool + 1 final call, guardrail allowlist/giới hạn call, fallback RAG khi lỗi; toggle `tool_calling_enabled`
    (DB migration V9 + env `CHAT_TOOL_CALLING_ENABLED` + Admin UI `/admin/ai`); Ollama local luôn RAG deterministic
  - **Prompt profiles + guardrails**: `LOCAL` cho Ollama, `EXTERNAL` cho OpenAI/DeepSeek/Gemini/custom
    (`ChatPromptBuilder`, chọn theo provider; few-shot trung tính; bắt buộc dùng JOBS, salary/currency khớp JOBS,
    cấm URL/markdown/bảng/HTML; sanitizer chặn raw field/field labels/prompt leak/URL/`địa điểm Remote`/tiếng Trung/
    bịa salary/không đủ thông tin sai; lưu `request_meta.guardrail_fallback`, fallback giữ relaxation notice + detail info)
  - **Comparison RAG**: `ChatQueryAnalyzer` nhận diện so sánh vi/en, chuẩn hoá không dấu, tách phía;
    exact match title/company/slug; location filter; sort lương cao/thấp hơn; comparison add-on
  - Citations, rate limit in-memory 20 req/5 phút/IP, fallback `degraded=true` khi provider lỗi
  - Trả lời theo ngôn ngữ tin nhắn user (vi/en), không lộ dữ liệu HR/Admin private; context job dạng block tự nhiên,
    hiển thị hình thức làm việc thay vì "địa điểm Remote", guard chặn output field thô
  - **Admin AI settings**: bảng `chat_settings`, AES-GCM key bằng `CHAT_SETTINGS_ENC_KEY`,
    API Admin GET/PUT/POST test/DELETE, test-before-save bắt buộc; provider Ollama/OpenAI/DeepSeek/Gemini/custom;
    ưu tiên DB → env → stub
  - Frontend `/vi/admin/ai` (provider presets, key masked, test-before-save, reset `.env`), i18n vi/en
  - Frontend gốc `remote-it-job` dùng cho dự án local: ChatWidget kiểu Messenger theo theme teal,
    ẩn ở auth/HR/Admin, thu nhỏ giữ hội thoại, không nút new chat
  - **Lịch sử chat lưu DB duy nhất**: `chat_conversations` + `chat_messages` (V10), bỏ `localStorage` và payload
    `history` từ client; cookie `rjp_chat_session=<UUID>` HttpOnly session cookie; `GET /api/chat/history` tải lịch sử
    từ DB khi widget mount; `POST /api/chat` chỉ `{message, locale}`; backend lấy tối đa 9 message gần nhất từ DB;
    giới hạn `CHAT_MAX_CONVERSATION_MESSAGES=100` (clamp 2–100), đủ giới hạn tự rotate conversation mới; lưu trace metadata
    (mode/provider/model/profile/degraded/latency/system_prompt/tool_trace/request_meta)
  - **SSE streaming**: `POST /api/chat/stream` (`SseEmitter`) phát `meta/status/delta/replace/done/error`,
    heartbeat + timeout config, `StreamingChatProvider` parse SSE OpenAI-compatible/Ollama (`stream: true`),
    RAG stream token thật + guardrail `replace` cuối, deterministic phát ngay, tool calling ngoài status rồi final answer,
    client disconnect không lưu partial, `request_meta.streamed=true`; frontend SSE parser/fetch stream/useChat/UI trạng thái
    “Đang suy nghĩ…” + con trỏ streaming, i18n vi/en; giữ `POST /api/chat` JSON tương thích ngược
  - **Admin chat history API + UI**: `/api/admin/chat-conversations` (list filter/pagination, detail, cascade delete,
    JWT ADMIN) + trang `/vi/admin/chat-history` (list/filter, detail timeline, System prompt copy, Tool trace,
    Request meta, nút xoá), i18n vi/en
  - Seed 20 job demo idempotent (`scripts/seed-demo-jobs.sh`)
  - Playwright e2e (33 test, gồm chat mock DB history + admin chat history + company page + admin-ai có toggle tool calling),
    frontend unit (76 test) + build, backend job-service (263 test) + auth-service (64 test): validation, rate limit,
    retrieval/comparison, query planner multi-filter/company/count/stats/salary stats/sort/top-N/relaxation/detail,
    deterministic ranking/list, follow-up citations tới 10, prompt profiles + guardrails, tool calling
    loop/allowlist/executor/provider HTTP protocol/toggle/fallback + mock HTTP server, DB chat history/cookie/rotation/
    SSE streaming parser/controller/provider/service + mock HTTP stream, Admin chat history API, hiển thị hình thức thay vì
    địa điểm Remote, crypto/priority/Admin AI settings API;
    kiểm chứng Ollama thật 14 kịch bản `/api/chat` (HTTP 200, `degraded=false`, guardrail bắt raw_dump/invented_salary)
  - `docs/CHATBOT.md`

## Current Architecture
Microservices, Monorepo. Auth Service owns users/sessions/contacts; Job Service owns jobs/catalog plus read-only `hr_profiles`/`hr_profile_contacts` projections. Services communicate via internal REST (projection sync) and JWT (JWKS). Frontend Next.js gốc `remote-it-job` có ChatWidget gọi `/api/chat` của Job Service qua rewrite tách
auth-service/job-service; Admin UI `/admin/ai` quản lý provider AI trong DB và `/admin/chat-history` xem lịch sử chat;
chatbot dùng deterministic query planner mở rộng (multi-filter/company/aliases/currency/top-N 10/count/stats + salary stats/
company list/detail + unique fallback/relaxation) + deterministic ranking/list + follow-up RAG theo citations lưu DB +
comparison intent; prompt LOCAL/EXTERNAL có guardrail chống bịa/raw/URL/Remote/format dump; model ngoài có tool calling hybrid
(toggle, fallback RAG), Ollama local vẫn RAG deterministic; lịch sử hội thoại lưu duy nhất trong DB
(`chat_conversations`/`chat_messages`), cookie HttpOnly anonymous, giới hạn 100 message.

## Next Step
- Roadmap chatbot local đã hoàn tất, gồm cả mở rộng planner/top-N/ranking-list/relaxation/salary stats/guardrail và kiểm chứng
  Ollama thật: prompt profiles, comparison RAG, Admin AI settings, company page + public job query API, follow-up RAG,
  deterministic query planner mở rộng, tool calling hybrid (toggle, fallback RAG), lịch sử chat DB-only + Admin API/UI,
  tests thật (Ollama 14 kịch bản, giới hạn 100, degraded) và docs.
- Tùy chọn tiếp theo: cân nhắc tắt mặc định tool calling (`tool_calling_enabled=false`) cho tới khi test API key ngoài thật;
  retention/cleanup tự động cho chat history; streaming/vector retrieval.
- Thử model ngoài thật (OpenAI/DeepSeek/Gemini) bằng API key người dùng khi có; hiện mới test logic bằng
  mock HTTP server + test Ollama thật qua Admin UI.
- Tạm dừng deploy VPS/native; tiếp tục chạy local bằng Docker trong phạm vi hiện tại.
- Optional: distributed rate limiting (Redis); OpenTelemetry tracing.
- Frontend CSP with nonce/hash for inline scripts.
- Add Admin HR listing in Job Service (needs projection data such as job_count).
- Prepare API Gateway/observability before more services.

## Pending
- Deploy VPS/native — tạm dừng theo phạm vi hiện tại
- Thử model ngoài thật với API key thật (OpenAI/DeepSeek/Gemini)
- Admin `job_count` (cross-service)
- Password reset via email (out of MVP scope)
- Distributed rate limiting (Redis) when scaling
- Distributed tracing (OpenTelemetry → Tempo/Jaeger)
- Retention/cleanup tự động cho chat history (hiện Admin xoá tay)
