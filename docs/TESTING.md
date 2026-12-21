# Testing

Tài liệu này mô tả cách chạy test, những gì CI chạy và cách đọc kết quả.

## 1. Nguyên tắc

- **Không nói "BUILD SUCCESS" là nghiệp vụ đúng.** Kết quả test mới là bằng chứng.
- Mỗi service có test riêng; chạy độc lập, không cần chạy compose.
- Test tích hợp dùng **Testcontainers PostgreSQL** → Docker phải đang chạy.
- Không dùng H2 thay PostgreSQL: `ILIKE`, enum/check constraint, JSONB và Flyway khác nhau giữa H2 và Postgres.
- Test dùng database riêng do Testcontainers tạo; Flyway chạy migration ngay trong test.
- Mỗi test nên dọn dữ liệu ở `@BeforeEach` (`JobTestData.clean()` hoặc tương đương) để không phụ thuộc thứ tự chạy.

## 2. Các loại test

| Loại | Công cụ | Ví dụ trong repo |
|---|---|---|
| Unit | JUnit 5 | `RateLimiterTest` (fixed-window) |
| Integration API | `@SpringBootTest` + `@AutoConfigureMockMvc` + Testcontainers | `AuthLoginIntegrationTest`, `JobQueryIntegrationTest` |
| Service/DB | Cùng context integration, gọi JdbcTemplate để assert | `ProjectionOutboxIntegrationTest`, `AdminJobApiIntegrationTest` |
| Security | Mint JWT trong test, kiểm tra 401/403/signature/expiry | `HrJobApiIntegrationTest` |

Test files là một phần của repository và **được CI chạy**. Không có test nào bị loại khỏi Git.

## 3. Chạy local

Yêu cầu: Docker Engine đang chạy (`docker ps` phải trả về không lỗi).

```bash
# Auth Service
cd ~/projects/remote-job-platform/services/auth-service
./mvnw test

# Job Service
cd ~/projects/remote-job-platform/services/job-service
./mvnw test
```

Chạy một test cụ thể:

```bash
./mvnw -Dtest=AuthLoginIntegrationTest test
./mvnw -Dtest=HrJobApiIntegrationTest test
```

Xem báo cáo:

```bash
ls target/surefire-reports/
grep -h "Tests run" target/surefire-reports/*.txt
```

## 4. CI

File: `.github/workflows/ci.yml`

- Trigger: push / pull_request vào `main`.
- 2 job song song: `auth-service`, `job-service`.
- Môi trường: `ubuntu-latest`, Java 21 Temurin, cache Maven.
- Lệnh: `./mvnw -B verify` trong từng thư mục service.
- Docker có sẵn trên runner GitHub → Testcontainers chạy được.
- Job nào fail thì PR fail; không tự động merge.
- Toàn bộ test files nằm trong repo nên CI phủ đúng những gì chạy local.

Số lượng test không ghi cố định trong docs để tránh lỗi thời; luôn đọc kết quả CI/surefire reports.

## 5. Những gì test đang phủ

**auth-service**
- Đăng ký: email lowercase, duplicate 409, validation 422, Argon2id hash.
- Login/refresh/logout: cookie HttpOnly, rotate refresh, revoke, session hết hạn.
- `me`: token sai/hết hạn, user blocked.
- Admin: list/filter HR, approve/block/unblock, 202/200, thu hồi session.
- HR profile: full-snapshot contacts, replace thay vì append, no-op không tăng version.
- Projection outbox: ghi sau commit, backoff, snapshot thay thế.
- Rate limit: giới hạn, key độc lập, reset theo window.
- Change password: verify mật khẩu cũ, chặn trùng, thu hồi session.

**job-service**
- Public jobs: visibility (approved/chưa hết hạn/HR ACTIVE), filter, sort, pagination.
- Job detail: contacts, view dedup 24h, visitor cookie, 404.
- Internal sync: idempotency, version conflict, stale version, replace outbox.
- HR job API: JWT verify, ownership, create/update/submit/close/delete, substantive edit → pending.
- Admin job API: approve/reject/hide/unhide/delete, filter, 405/404/422.
- Stats & expiration: đếm 7 trạng thái, scheduler `approved → expired`.

## 6. Chưa có test

- E2E xuyên 2 service có script/CI riêng ở mục 11 (không chạy trong `./mvnw test`); chưa test tải/cross-service latency.
- Chưa test Google OAuth (chưa triển khai).
- Chưa test tải/cross-service latency.
- Chưa test trên production config (cookie secure, stable key/JWKS).

## 7. Quy ước báo cáo

Khi báo cáo kết quả, ghi rõ:

```text
Lệnh: ./mvnw test
Thư mục: services/auth-service
EXIT: 0
Kết quả: X tests, 0 failures, 0 errors
Nguồn: target/surefire-reports/*.txt
```

Không viết "đã test" nếu chưa chạy lệnh.

## 8. Danh mục test hiện có

**auth-service**
| Test | Nội dung |
|---|---|
| `AuthRegistrationIntegrationTest` | đăng ký, duplicate, validation, Argon2 |
| `AuthLoginIntegrationTest` | login/me, sai mật khẩu, token lỗi/hết hạn, blocked |
| `AuthRefreshLogoutIntegrationTest` | rotate refresh, hết hạn, logout thu hồi |
| `AuthPasswordIntegrationTest` | đổi mật khẩu, chặn trùng, thu hồi session |
| `AdminUserIntegrationTest` | list/filter HR, approve/block/unblock, 202 |
| `HrProfileIntegrationTest` | contacts full snapshot, no-op không tăng version |
| `ProjectionOutboxIntegrationTest` | outbox sau commit, snapshot thay thế, retry |
| `GoogleOAuthIntegrationTest` | login redirect, callback, link email, state sai, blocked |
| `GoogleOAuthDisabledTest` | 501 khi chưa cấu hình (unit) |
| `AuthHealthAndSecurityIntegrationTest` | health, headers, CSRF, 405/415 |
| `RateLimiterTest` | fixed-window (unit) |

**job-service**
| Test | Nội dung |
|---|---|
| `JobQueryIntegrationTest` | visibility, filter, sort, pagination, 422 |
| `JobDetailIntegrationTest` | contacts, view dedup 24h, 404 |
| `CatalogQueryIntegrationTest` | category/tag active |
| `HrProfileSyncIntegrationTest` | idempotency, version conflict, stale, replace |
| `HrJobApiIntegrationTest` | JWT, ownership, CRUD, submit/close, substantive → pending |
| `AdminJobApiIntegrationTest` | moderation, filter, delete, stats, expiration |
| `AdminCatalogApiIntegrationTest` | CRUD catalog, slug rules, deactivate/reactivate |
| `HealthAndSecurityIntegrationTest` | health, headers, CSRF, 405/415 |
| `JobServiceApplicationTests` | context load |

## 9. Google OAuth trong test

Test dùng một HTTP stub in-process (`com.sun.net.httpserver`) thay Google:
`/token` trả access token giả, `/userinfo` trả `sub/email/name` cố định.
Không cần credential Google thật, không gọi mạng ngoài.

## 10. Chạy nhanh

```bash
# toàn bộ
cd services/auth-service && ./mvnw test
cd services/job-service  && ./mvnw test

# một class
./mvnw -Dtest=GoogleOAuthIntegrationTest test
```

## 11. E2E cross-service

Mục tiêu: kiểm chứng những gì test từng service không bắt được — projection sync, JWT verify qua mạng, view dedup, ẩn/hiện job.

**Cách chạy**

```bash
cd ~/projects/remote-job-platform/infrastructure
cp .env.example .env          # nếu chưa có
# đảm bảo .env có ADMIN_EMAIL và ADMIN_PASSWORD
docker compose up -d --build

cd ..
set -a && . infrastructure/.env && set +a
./scripts/e2e-smoke.sh
```

Script tự tạo HR + job mới mỗi lần (email có timestamp), nên chạy lại nhiều lần không xung đột.

**Kịch bản**

1. Health cả 2 service.
2. Admin đăng nhập.
3. HR đăng ký (PENDING) → Admin approve (202).
4. HR đăng nhập → tạo job (retry tới khi projection ACTIVE).
5. HR submit → Admin approve → job xuất hiện ở `GET /api/jobs`.
6. `GET /api/jobs/{id}` lần 1: `views = 1`; lần 2 cùng visitor: vẫn `1`.
7. Admin block HR (202) → job biến mất khỏi public.
8. Admin unblock (202) → job hiện lại.
9. Admin hide → job ẩn; unhide → hiện lại.
10. Dọn: xoá job, khoá HR.

**CI**

`.github/workflows/e2e.yml` chạy `workflow_dispatch` và nightly (01:00 VN).
Tạo `.env` với secret ngẫu nhiên trong runner, build stack, chạy script, dump log nếu fail, luôn `down -v`.
Không chạy trên mỗi PR để tránh tăng thời gian CI (build image ~4–6 phút).

**Giới hạn**

- Phụ thuộc Docker + build image; chậm hơn unit test.
- Không kiểm tra UI (chưa có frontend).
- Không kiểm tra Google OAuth thật (đã có integration test với stub).

## 12. UI e2e (Playwright)

Frontend có bộ test UI thật trong `frontend/e2e`, chạy trên Chromium headless.

**Yêu cầu**

- Stack backend đang chạy: `cd infrastructure && docker compose up -d`
- Frontend đã build: `cd frontend && npm run build`
- Đã cài browser: `npx playwright install chromium`
- Biến môi trường: `E2E_ADMIN_EMAIL`, `E2E_ADMIN_PASSWORD` (Admin đã seed)

**Chạy**

```bash
cd frontend
set -a && . ../infrastructure/.env && set +a
E2E_ADMIN_EMAIL="$ADMIN_EMAIL" E2E_ADMIN_PASSWORD="$ADMIN_PASSWORD" npx playwright test
```

`playwright.config.ts` tự start `npm run start` nếu cổng 3000 chưa có server
(`reuseExistingServer: true`). Đặt `E2E_BASE_URL` để test một môi trường khác;
`E2E_CHROMIUM_EXECUTABLE_PATH` dùng Chromium có sẵn thay vì tải browser mới.

**Bộ test**

| Spec | Nội dung |
|---|---|
| `auth.spec.ts` | Admin/HR login UI, sai mật khẩu, route protected redirect |
| `public.spec.ts` | trang chủ/search/chi tiết/category/tag, i18n, JSON-LD; tự seed job riêng qua API |
| `hr.spec.ts` | HR dashboard, tạo job qua form → gửi duyệt → Admin duyệt |
| `admin.spec.ts` | Admin login, các màn quản trị, duyệt pending job |
| `chat.spec.ts` | ChatWidget ẩn/hiện theo route, gửi tin + citation, request chỉ gồm `{message, locale}`, tải history từ `GET /api/chat/history` khi mount, persistence qua refresh/tab mới bằng cookie HttpOnly, xoá cookie tạo phiên mới (không localStorage/JS cookie), retry/unread, mobile, English, render bold/link an toàn (mock API) |
| `admin-ai.spec.ts` | Admin `/vi/admin/ai`: test-before-save, lưu cấu hình OpenAI, toggle tool calling, key masked/không lộ raw key, test fail giữ Lưu disabled, sửa field reset trạng thái test (mock `/api/admin/chat-settings**`) |
| `admin-chat-history.spec.ts` | Admin `/vi/admin/chat-history`: list, filter provider, mở detail thấy citations/system prompt/tool trace/request meta, xoá hội thoại; lỗi list → retry → empty (mock `/api/admin/chat-conversations**`) |

**Seed dữ liệu**

Test tự tạo dữ liệu qua API bằng `request` context riêng cho từng vai trò
(`e2e/helpers.ts`). Email/title có timestamp nên chạy lặp không xung đột.
Public spec seed job đã duyệt riêng để không phụ thuộc thứ tự job demo trên trang chủ.
Không xoá dữ liệu sau test — dùng DB e2e/dev riêng (local có thể dọn job `e2e-%` sau khi test).

**CI**

`.github/workflows/e2e.yml` có 2 job: `e2e` (API smoke) và `frontend-ui` (Playwright).
Job UI build stack + frontend, seed 20 job demo (`scripts/seed-demo-jobs.sh`), cài Chromium, chạy test, upload trace khi fail.

**Lưu ý rate limit**

Dev compose nới rate limit (`RATE_LIMIT_*_LIMIT=1000`) để chạy nhiều lần đăng nhập.
Production không set các biến này → dùng default trong code (10/60s login, ...).

## 13. Frontend unit tests (Vitest)

```bash
cd frontend
npm test
```

- Chạy `vitest run`, environment `node`, alias `@` → `src` (component test dùng Testing Library/jsdom).
- Phạm vi: component (`CompanyLogo`, `JobForm.dirty`), hooks (`useAdmin`), services (`admin`, `auth`, `hr`, `jobs`,
  `chatHistory`: query params boolean/filter, detail, DELETE), lib (`api`, `date`, `structured-data`, `url`,
  `chat`: map history từ DB, lọc entry/citation lỗi, ẩn route — không còn localStorage;
  `aiSettings`: presets/required key/signature test-before-save).
- CI frontend chạy `npm test` trước `npm run build`.
- Dùng Testing Library/jsdom cho component test; UI luồng đầy đủ dùng Playwright ở mục 12.

## 14. Chatbot backend tests

```bash
cd services/job-service && ./mvnw test
```

- `ChatPromptBuilderTest`: mapping provider → LOCAL/EXTERNAL, common safety rules, external guardrails,
  rule bắt buộc dùng JOBS/salary-currency chính xác/cấm URL-markdown, comparison/follow-up/detail/relaxation/tool add-on,
  format public HR contacts, localized job context, bỏ địa điểm generic `Remote` + giữ địa điểm cụ thể.
- `ChatQueryAnalyzerTest`: normalize tiếng Việt không dấu, intent so sánh/follow-up vi/en, ordinal 1–10
  (`job thứ N`, `job số N`, `của nó`, `the Nth job`), tách phía, phrase boundary.
- `ChatServiceTest`: chọn prompt profile theo provider, add-on theo intent, count/stats deterministic không gọi provider
  (vi/en, filter labels, nhóm job type/company, salary stats), deterministic ranking/list/top-N + `list_answer`/mode,
  relaxation notice + `relaxed_filters` metadata, sanitizer raw field/bullet field-label/prompt leak/URL/bảng/heading/
  code block/tiếng Trung/`địa điểm Remote`/lương bịa/lương đúng có dấu phân cách nghìn/không đủ thông tin khi có job/
  bịa job khi JOBS rỗng, `guardrail_fallback` reason, fallback giữ relaxation notice + detail description/requirements,
  follow-up citations tới ordinal 5 trong service test (analyzer kiểm tra tới ordinal 10),
  không fail chat khi ghi DB lỗi, không dùng tool cho Ollama.
- `ChatRetrievalIntegrationTest`: job public, loại pending/expired/blocked, category/salary/tag/keyword,
  sort lương cao/thấp, exact job comparison, tách phía Java/Python, location có dấu, không tăng views.
- `ChatQueryPlannerIntegrationTest`: multi-filter (category + job type + salary range + location), salary max/min/khoảng,
  currency USD/VND/ký hiệu, job type alias + internship unsupported, skill alias (node/postgres/k8s/reactjs/ts),
  location HCM, count multi-filter/English/zero, stats theo company/job type/overview/có filter + salary stats theo currency,
  company list vi/en, sort newest/salary desc + `salaryRequired`, limit `top N` 1–10 + clamp + không bắt nhầm số lương,
  relaxation từng bước location→salary→company→job_type (giữ plan gốc + core terms), detail exact/unique match trả full
  detail + contacts còn search thường không có contacts.
- `ChatControllerIntegrationTest`: chat lưu conversation/message DB + cookie HttpOnly/session; `GET /api/chat/history`
  trả lời từ DB và không lộ prompt/tool trace/request meta; cookie cũ `1` tạo conversation mới; follow-up dùng citations
  lưu DB; count/stats deterministic được lưu mode COUNT/STATS + system_prompt null; part-time ranking lưu mode RANKING +
  `list_answer` + plan filters; rotation khi đủ giới hạn (cookie mới); client cũ gửi `history` bị bỏ qua; message quá dài 422.
- `ChatHistorySchemaIntegrationTest`: Flyway V10 + Hibernate validate, lưu/đọc JSONB citations/tool trace/request meta,
  cascade delete conversation → messages.
- `ChatHistoryServiceIntegrationTest`: resolve/save turn + trace metadata, resume history, public history (không metadata),
  rotate ở giới hạn 4 message, hard cap 100 (message_count 99 rotate, 98 còn nhận), chỉ đọc `maxHistory` gần nhất.
- `AdminChatHistoryApiIntegrationTest`: 401/403, list + filter keyword/provider/model/profile/mode/degraded/has_tools/from/to,
  pagination, detail đầy đủ system prompt/tool trace/citations/request meta, xoá cascade, validation filter/pagination → 422.
- `ChatToolExecutorIntegrationTest`: JSON schema 5 tool (gồm `currency`), search/count/stats/company/detail public,
  stats có `salary_stats`, lọc company/type/sort/limit, contacts HR chỉ ở `get_job_detail`, chặn tool lạ/JSON lỗi,
  không tăng `views`, loại job hidden.
- `ChatToolCallingServiceTest`: loop tool → gửi assistant `tool_calls` + tool result → final answer, nhiều vòng,
  lượt cuối không gửi tools, dừng khi final chỉ có tool call, lỗi executor trả JSON lỗi và tiếp tục.
- `OpenAiCompatibleChatProviderToolTest`: mock HTTP server kiểm tra serialize `tools`/`tool_choice`, parse `tool_calls`
  (arguments string và object), lượt cuối bỏ `tools`, gửi `tool_call_id`/assistant tool call, response rỗng báo lỗi.
- `ChatToolCallingApiIntegrationTest`: `/api/chat` với DB settings + mock HTTP provider gọi tool `search_jobs`,
  citations từ tool, không tăng views; toggle off dùng RAG không gửi tools; count vẫn deterministic không gọi provider.
- `CompanyApiIntegrationTest`: `/api/companies`, filter `company_slug` + sort `newest/salary_desc/salary_asc`,
  reject sort lạ, `PublicJobQueryService` không tăng views, loại job không public.
- `ChatSettingsCryptoTest`: AES-GCM encrypt/decrypt nonce ngẫu nhiên, thiếu/sai key, tampered ciphertext.
- `ChatSettingsServiceTest`: priority DB/env/stub, DB disabled, masking key, resolve tool flag.
- `AdminChatSettingsApiIntegrationTest`: 401/403, GET stub/db, test connection qua mock `HttpServer`,
  PUT test-before-save, lưu key mã hoá + mask, giữ key cũ cùng provider, đổi provider thiếu key bị chặn,
  Ollama lưu không cần key, toggle tool calling, DELETE reset.
- Test key `CHAT_SETTINGS_ENC_KEY` cho integration test được inject trong `AbstractIntegrationTest`.
- `ChatControllerStreamIntegrationTest`: `POST /api/chat/stream` header/event order SSE, cookie/persistence,
  deterministic count + RAG non-stream fallback provider, validation 422 JSON, metadata `streamed=true`, history sau stream.
- `ChatStreamApiIntegrationTest`: mock HTTP server SSE thật qua `OpenAiCompatibleChatProvider.streamComplete`,
  stream delta tiến trình, guardrail `replace` raw_dump ở cuối stream, persist final answer + `guardrail_fallback`.
- `ChatServiceStreamTest`: deterministic stream không gọi provider, RAG delta chunks, guardrail replace, provider lỗi
  trước/sau delta (fallback degraded), client cancel không persist, tool calling status + final answer.
- `OpenAiCompatibleChatProviderStreamTest`: parse `data:`/`[DONE]`, bỏ qua `reasoning_content`, fallback JSON,
  HTTP error/empty stream, cancellation.
- Frontend: `lib/chatStream.test.ts` (SSE parser chunk/CRLF/multiline), `services/chatStream.test.ts` (streamChat handlers +
  ApiError/error event), `hooks/useChat.test.tsx` (status/delta/replace/done + retry không nhân đôi user), Playwright
  `chat.spec.ts` mock `/api/chat/stream` + test replace fallback.
- Tổng backend job-service hiện tại: **263 tests**; auth-service: **64 tests**; frontend unit: **76 tests** + `npm run build`.

### Kiểm chứng Ollama thật (chốt mở rộng planner — 2026-12-18)

- Rebuild image `job-service` từ worktree hiện tại (lưu ý: phải rebuild sau khi đổi code; image cũ cho kết quả sai),
  chạy stack với `CHAT_MAX_JOBS=10`, Ollama Windows `qwen2.5:3b`.
- 14 kịch bản qua `POST /api/chat`: part-time ranking, `top 3`, `top 5`, `top 10`, relaxation part-time ở Hà Nội
  (deterministic), relaxation Python ở Hà Nội (RAG), internship, count Java, stats tổng quan, company list,
  RAG Java, detail Java Spring Boot, follow-up 2 lượt (`top 3` → `job thứ 2 lương và yêu cầu gì?`).
- Kết quả: tất cả HTTP `200`, `degraded=false`; deterministic trả đúng job/citations (top 10 = 10 citations);
  DB trace đủ mode `RANKING/LIST/RAG/COUNT/STATS/DETAIL/FOLLOW_UP`, `relaxed_filters=["location"]` cho câu relaxation.
- `qwen2.5:3b` thực tế hay copy field-label format hoặc lấy lương từ lượt trước → guardrail trả fallback an toàn,
  lưu `guardrail_fallback=raw_dump|invented_salary`; fallback giữ relaxation notice, mô tả/yêu cầu và HR contacts.
- Đã xoá 39 conversation test do quá trình kiểm chứng tạo và dừng stack/Ollama sau khi test.
- SSE streaming (2026-12-21): đã test `curl -N` trực tiếp job-service và qua Next proxy, event order/UTF-8/validation 422 OK;
  provider SSE thật test bằng mock HTTP server `ChatStreamApiIntegrationTest`; Ollama Windows không reachable từ WSL trong phiên
  test này nên chưa chạy RAG stream với Ollama thật.
- Giới hạn: chưa test tool calling bằng API key OpenAI/DeepSeek/Gemini thật; mới test mock HTTP server + unit/integration.
