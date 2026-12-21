# Chatbot

Chatbot tư vấn việc làm remote cho Remote Job Platform, chạy **local bằng Docker**:

- Backend chat nằm trong `job-service` (không thêm service/container JVM mới).
- Frontend là bản giao diện gốc của dự án `remote-it-job` (Next.js 16 + React 19 + Tailwind 4
  + TanStack Query + next-intl), bao gồm ChatWidget nổi kiểu Messenger.
- Backend gồm `auth-service :8081` + `job-service :8080`; Next rewrite `/api/**` tới đúng service.
- LLM chạy local trên **Ollama Windows** hoặc model ngoài (OpenAI / DeepSeek / Gemini /
  custom OpenAI-compatible) cấu hình qua Admin UI `/admin/ai`.
- Lịch sử chat lưu **duy nhất trong DB PostgreSQL** (`job_service`), không dùng `localStorage`; chat anonymous dùng cookie HttpOnly, giới hạn 100 message/conversation và Admin xem lại tại `/admin/chat-history`.
- Retrieval nền tảng là RAG + deterministic query planner + follow-up citations. Planner hỗ trợ **top N 1–10**
  (`CHAT_MAX_JOBS` mặc định **10**), alias job type/currency/skill/location, **no-result relaxation**, trả lời
  deterministic cho **ranking/list/count/stats/company**, **salary stats** và guardrail sau provider.
  **Tool calling hybrid** (OpenAI-compatible tools loop) chỉ bật cho **model ngoài** (OpenAI/DeepSeek/Gemini/custom),
  có toggle bật/tắt, fallback về RAG khi tool lỗi; **Ollama local luôn dùng RAG + query planner deterministic** (không gửi tools).

> Phạm vi hiện tại là MVP local. **Không deploy VPS/native** trong giai đoạn này; nhánh
> `deploy/docker` giữ trạng thái Docker gốc, công việc chatbot nằm trên nhánh `feature/chatbot`.

## 1. Kiến trúc

```text
Browser (ChatWidget trong frontend gốc remote-it-job)
   │  GET /api/chat/history + POST /api/chat (cookie rjp_chat_session HttpOnly, same-origin)
   ▼
Next.js :3000
   ├─ /api/auth/**, /api/admin/users/**, /api/hr/profile → auth-service :8081
   ├─ /api/** còn lại (gồm /api/chat, /api/chat/history, /api/admin/chat-settings, /api/admin/chat-conversations) → job-service :8080
   ├─ Admin UI /admin/ai ── GET/PUT/POST test/DELETE /api/admin/chat-settings → job-service
   └─ Admin UI /admin/chat-history ── GET/DELETE /api/admin/chat-conversations** → job-service
                                          │
                                          ├─ ChatRateLimiter (in-memory, 20 req / 5 phút / IP)
                                          ├─ ChatSessionCookieService (cookie rjp_chat_session=<UUID>, HttpOnly, session cookie)
                                          ├─ ChatHistoryService (load history từ DB + save user/assistant + metadata; giới hạn 100 message, tự rotate)
                                          ├─ ChatSseStream + ChatStreamSink (SSE /api/chat/stream: meta/status/delta/replace/done/error + heartbeat)
                                          ├─ ChatStreamConfig (virtual-thread executor + heartbeat scheduler)
                                          ├─ ChatLanguageDetector (vi/en theo tin nhắn user)
                                          ├─ ChatQueryAnalyzer (so sánh, follow-up, chuẩn hoá không dấu)
                                          ├─ ChatQueryPlanner (plan deterministic: multi-filter, company, count/stats, sort, detail)
                                          ├─ JobRetrievalService + PublicJobQueryService (job public, không tăng views)
                                          ├─ ChatToolExecutor (5 tool public: search_jobs/get_job_detail/count_jobs/stats/list_companies)
                                          ├─ ChatToolCallingService (loop tối đa CHAT_TOOL_MAX_ROUNDS vòng + 1 final call, fallback RAG)
                                          ├─ KnowledgeService (chat/knowledge.md)
                                          ├─ ChatPromptBuilder (LOCAL cho Ollama / EXTERNAL cho model ngoài + tool add-on)
                                          ├─ ChatSettingsService + chat_settings DB (enabled, tool_calling_enabled) + AES-GCM key
                                          └─ ChatProviderFactory → OpenAiCompatibleChatProvider (ChatProvider + ToolCallingChatProvider)
                                               ├─ DB enabled=true → config DB (Ollama/OpenAI/DeepSeek/Gemini/custom)
                                               ├─ DB absent + CHAT_ENABLED=true → config .env
                                               └─ còn lại → StubChatProvider
                                                    │ model ngoài + tool_calling_enabled=true
                                                    └─ tools loop (tối đa 3 completion calls) → tool results JSON → final answer/citations
                                                       lỗi tool/không hỗ trợ → fallback RAG (không gửi tools)
```

Thành phần backend trong
`services/job-service/src/main/java/com/remotejobplatform/jobservice/chat/`:

| Thành phần | Vai trò |
|---|---|
| `ChatController` | `POST /api/chat` (resolve cookie, set cookie khi conversation mới), `GET /api/chat/history`; lấy client IP cho rate limiter |
| `ChatService` | Dựng prompt/history từ DB, trả lời deterministic cho ranking/list/count/stats, hỗ trợ SSE `streamChat` (meta/status/delta/replace/done), chọn luồng tool calling (model ngoài + toggle) hay RAG, fallback RAG khi tool lỗi, sanitize/guardrail output, gộp citations, trả degraded khi provider lỗi, ghi trace metadata để lưu DB |
| `ChatHistoryService` | Nguồn lưu lịch sử duy nhất: resolve session theo cookie, lưu cặp user+assistant kèm citations/provider/model/prompt/mode/system prompt/tool trace/latency, đọc history cho LLM/public, giới hạn message + rotate hội thoại |
| `ChatSessionCookieService` | Đọc/ghi cookie phiên `rjp_chat_session=<UUID>` (HttpOnly, SameSite=Lax, session cookie, không JS access) |
| `AdminChatHistoryService` | Query/delete lịch sử chat cho Admin: filter/pagination, detail parse JSONB, cascade delete |
| `ChatToolCallingService` | Vòng lặp tool calling kiểu OpenAI: thực thi tool call, gửi kết quả lại model, tối đa `CHAT_TOOL_MAX_ROUNDS` vòng tool + 1 lần gọi cuối không gửi tools |
| `ChatToolExecutor` | Allowlist 5 tool public có JSON schema, resolve filter có cấu trúc qua planner/`PublicJobQueryService`; chặn tool lạ/JSON lỗi, giới hạn kết quả, không tăng views |
| `ChatPromptBuilder` | 2 profile prompt: `LOCAL` (Ollama) và `EXTERNAL` (OpenAI/DeepSeek/Gemini/custom) + add-on so sánh/follow-up/detail/relaxation/tool calling; rule bắt buộc dùng JOBS, salary/currency chính xác, cấm URL/markdown/HTML |
| `ChatQueryAnalyzer` | Chuẩn hoá tiếng Việt không dấu, nhận diện intent so sánh/follow-up vi/en, ordinal 1–10 (`job thứ N`, `job số N`, `the Nth job`) |
| `ChatQueryPlanner` | Phân tích câu hỏi thành `ChatQueryPlan` deterministic: multi-filter (category/tag, company, job type + alias, lương min/max + currency, địa điểm + alias, keyword), sort `newest`/`salary_desc`/`salary_asc`, limit `top N` 1–10, intent `count`/`stats`/`detail`/company list |
| `ChatLanguageDetector` | Nhận diện tiếng Việt/Anh theo nội dung tin nhắn; câu mơ hồ fallback `locale` |
| `JobRetrievalService` | Thực thi plan qua `PublicJobQueryService`: search/count/stats + salary stats, no-result relaxation, exact title/slug, detail unique fallback, follow-up citations tới 10, `executeToolPlan`/`findPublicDetailForTool`; không tăng `views` |
| `KnowledgeService` | Nạp `src/main/resources/chat/knowledge.md` |
| `ChatRateLimiter` | Fixed-window in-memory theo IP; vượt ngưỡng trả `429 rate_limit_exceeded` |
| `ChatSettingsService` / `ChatSettingsCrypto` | Lưu/đọc cấu hình provider trong DB, mã hoá API key AES-256-GCM |
| `ChatProviderFactory` | Chọn provider từ config DB/env hoặc stub |
| `OpenAiCompatibleChatProvider` | Gọi `/chat/completions` (Ollama hoặc model OpenAI-compatible); implement thêm `StreamingChatProvider` parse SSE `stream: true` (`delta.content`, bỏ qua reasoning_content, hỗ trợ `[DONE]`/fallback JSON) |
| `StubChatProvider` | Trả lời cố định khi chatbot chưa được cấu hình |

## 2. API chat

### `POST /api/chat`

Public endpoint, không cần đăng nhập. Request:

```json
{
  "message": "Tìm việc Java remote lương trên 1500 USD",
  "locale": "vi"
}
```

| Field | Ràng buộc |
|---|---|
| `message` | bắt buộc, tối đa 2.000 ký tự |
| `locale` | `vi` \| `en`, chỉ dùng fallback khi không nhận diện được ngôn ngữ tin nhắn |

- Không nhận/không tin `history` hay `citations` từ client. Client cũ còn gửi field `history` thì bị bỏ qua an toàn.
- Backend xác định hội thoại từ cookie `rjp_chat_session` (UUID, `HttpOnly`, session cookie); chưa có/cookie cũ `1`/không hợp lệ → tạo conversation mới và trả `Set-Cookie` mới.
- History đưa cho LLM = tối đa `CHAT_MAX_HISTORY` (mặc định 9) message gần nhất **đọc từ DB** + tin mới.

Response:

```json
{
  "answer": "Bạn có thể xem tin tuyển dụng Java remote sau đây: ...",
  "citations": [
    { "id": 51, "title": "Java Spring Boot Developer", "url": "/jobs/demo-java-spring-boot-developer-51" }
  ],
  "degraded": false,
  "conversation_id": "0c8b1f6e-6e3f-4f4f-9a6c-2d3f7b6a9c11"
}
```

- `citations`: chỉ gồm job công khai đã dùng làm ngữ cảnh; URL dạng `/jobs/{slug}-{id}`.
- `degraded: true`: provider lỗi/timeout; trả lời fallback theo ngôn ngữ user và vẫn kèm citations nếu retrieval thành công.
- `conversation_id`: UUID hội thoại hiện tại (trùng cookie; conversation mới cũng trả `Set-Cookie: rjp_chat_session=<UUID>; HttpOnly; SameSite=Lax; Path=/`).
- Câu hỏi `count`/`stats` trả lời deterministic từ backend (không gọi LLM, không dùng tool calling), `degraded: false`;
  `count` có thể kèm citations gợi ý, `stats` không kèm citations.
- Với model ngoài + tool calling: citations gồm các job public xuất hiện trong kết quả tool (ưu tiên) và context RAG;
  nếu tool job trả về rỗng thì citations rỗng (không gắn job RAG không liên quan). Lỗi tool/HTTP → tự fallback sang
  RAG thường (không gửi tools); nếu RAG cũng lỗi mới trả `degraded: true`.
- Lỗi validate (message rỗng/quá 2.000 ký tự): `422` với envelope lỗi chuẩn.
- Vượt rate limit: `429` `rate_limit_exceeded`.

### `POST /api/chat/stream` (SSE)

Request giống `POST /api/chat`. Trả `Content-Type: text/event-stream` với các event:

| Event | Data | Ý nghĩa |
|---|---|---|
| `meta` | `{ "conversation_id": "uuid" }` | Bắt đầu stream, conversation hiện tại |
| `status` | `{ "stage": "retrieving" \| "thinking" \| "tools" \| "deterministic" \| "generating" }` | Trạng thái UI (“Đang tìm việc…”, “Đang suy nghĩ…”, …) |
| `delta` | `{ "text": "..." }` | Chunk câu trả lời |
| `replace` | `{ "answer": "...", "reason": "raw_dump" }` | Guardrail thay toàn bộ nội dung đã stream bằng fallback an toàn |
| `done` | `{ "answer": "...", "citations": [...], "degraded": false, "conversation_id": "...", "mode": "RAG" }` | Kết thúc thành công; `answer` là nội dung authoritative cuối |
| `error` | `{ "code": "...", "message": "...", "retryable": true }` | Lỗi stream không thể fallback |

- Deterministic ranking/list/count/stats phát `status:deterministic` + `delta` + `done` ngay, không gọi LLM.
- RAG/Ollama/model ngoài (khi tắt tool calling) stream token thật qua `StreamingChatProvider`; tool calling ngoài phát `status:tools` rồi final answer.
- Guardrail chạy sau khi stream xong; nếu raw field/URL/lương bịa/`địa điểm Remote`/format dump/tiếng Trung… phát `replace` bằng fallback an toàn (`degraded=false`, lưu `guardrail_fallback`).
- Provider lỗi giữa stream: có `delta` rồi → `replace` fallback degraded + `done`; chưa có `delta` → `delta` fallback degraded + `done`; lưu DB như non-stream.
- Client disconnect → huỷ stream, không lưu partial turn. Heartbeat comment `: ping` định kỳ (`CHAT_STREAM_HEARTBEAT_MS`); timeout SSE `CHAT_STREAM_TIMEOUT_MS` mặc định 120s.
- Validate/rate limit trước khi mở SSE trả JSON `422`/`429`; frontend gửi `Accept: text/event-stream, application/json`.
- Không stream raw `reasoning_content`/chain-of-thought; chỉ status “thinking” + nội dung câu trả lời cuối.
- `POST /api/chat` JSON vẫn giữ nguyên để tương thích ngược.

### `GET /api/chat/history`

Public endpoint đọc cookie `rjp_chat_session` và trả lịch sử conversation hiện tại từ DB:

```json
{
  "messages": [
    {
      "role": "user",
      "content": "Tìm Java",
      "citations": [],
      "created_at": "2026-12-18T03:00:00Z"
    },
    {
      "role": "assistant",
      "content": "Có job Java phù hợp...",
      "citations": [{ "id": 51, "title": "Java Job", "url": "/jobs/java-job-51" }],
      "created_at": "2026-12-18T03:00:01Z"
    }
  ]
}
```

- Không cookie / cookie không hợp lệ / conversation không tồn tại → `{"messages": []}` (GET không tạo cookie mới).
- Chỉ trả `role`, `content`, `citations`, `created_at`; **không** trả `system_prompt`, `tool_trace`, `request_meta`, provider/model/mode hay metadata nội bộ.
- Tối đa 100 message do giới hạn conversation; conversation đã đóng vẫn đọc được theo cookie cũ tới khi POST tiếp theo tạo conversation mới.

## 3. Grounding, ngôn ngữ và bảo mật

- Chỉ dùng dữ liệu public: job thỏa `approved`, chưa hết hạn, HR `ACTIVE`; category/tag active.
- Không lộ dữ liệu admin/HR private, không trả lời từ bảng `users`/`sessions` hay job nháp/chờ duyệt/bị ẩn.
- Retrieval **không tăng `views`**.
- Hội thoại/ngữ cảnh lấy từ DB theo cookie phiên; `history` từ client không còn được nhận. Cookie là UUID ngẫu nhiên 128-bit (bearer cho public history), `HttpOnly`, `SameSite=Lax`, session cookie.
- `system_prompt`, `tool_trace`, `request_meta`, provider/model/mode chỉ trả qua **Admin API** có JWT `ADMIN`; `GET /api/chat/history` public không trả các field này.
- Không lưu API key/token/Authorization/IP thô vào lịch sử chat; lỗi ghi DB chỉ log warning và không làm fail câu trả lời chat.
- System prompt luôn được dựng ở backend bởi `ChatPromptBuilder` với 2 profile:
  - **LOCAL** (Ollama): prompt ngắn gọn, ít rule, few-shot ngắn vi/en, tập trung chống copy raw format.
  - **EXTERNAL** (OpenAI/DeepSeek/Gemini/custom): rule chặt hơn về grounding, cấm kiến thức ngoài,
    chống prompt injection/role-play/hỏi system prompt, chống lan man và markdown bảng/heading.
  - Chọn tự động theo provider đang active (`ollama` → LOCAL; còn lại → EXTERNAL).
  - Common rules: trả lời theo ngôn ngữ tin nhắn user, không tiếng Trung; được `**bold**` + bullet;
    tối đa 3 bullet hoặc 2–3 đoạn ngắn; không bảng/heading/code block/HTML/URL/markdown link.
  - Grounding: khi JOBS có job **bắt buộc** trả lời từ JOBS, không được nói không tìm thấy/không đủ thông tin;
    khi JOBS rỗng phải nói rõ không có job phù hợp, không bịa job/công ty/lương/liên hệ; số lương và currency
    phải khớp JOBS chính xác, không ước lượng/tự quy đổi. Có add-on riêng cho comparison/follow-up/detail/relaxation/tool.
  - **Không mô tả địa điểm là "Remote"** vì mọi job trên nền tảng mặc định là remote:
    context dùng `Hình thức`/`Type` (Full-time, Part-time, Freelance, Contract), bỏ dòng location nếu
    location là generic (`Remote`, `Anywhere`, ...), chỉ nêu địa điểm khi là thành phố/quốc gia cụ thể;
    fallback summary cũng hiển thị `hình thức Full-time` thay vì `địa điểm Remote`.
  - Few-shot dùng tên trung tính, không gắn job/công ty demo.
  - Nội dung `knowledge.md`; tối đa `CHAT_MAX_JOBS` (mặc định **10**) job public dạng block dễ đọc
    (tên job, công ty, lương, địa điểm, hình thức, kỹ năng, mô tả/yêu cầu rút gọn);
    **không** đưa internal id hay URL thô vào context.
  - Khi intent so sánh/follow-up/detail, gắn add-on tương ứng theo profile/ngôn ngữ; khi retrieval phải nới filter,
    gắn add-on relaxation nêu rõ điều kiện đã nới; tool calling có add-on riêng.
- Nếu không đủ dữ liệu, bot phải nói không đủ thông tin và không bịa.
- Sanitizer sau provider thay câu trả lời bằng fallback gọn nếu model trả:
  - raw field (`id=`, `company=`, ` | `...);
  - field-label dump kiểu `Company:/Salary:/Location:` hoặc `- Công ty:/- Lương:` (≥2 nhãn);
  - lộ prompt/section (`===== KNOWLEDGE`, `===== JOBS`, `system prompt`, `developer instructions`);
  - raw URL/markdown link, `/jobs/...`, heading `#`, bảng markdown, code block, HTML;
  - câu trả lời tiếng Trung;
  - mô tả địa điểm là `Remote` / `địa điểm Remote` / `Location: Remote`;
  - bịa số lương/currency không có trong JOBS (kể cả lương cũ từ lượt trước);
  - nói `không tìm thấy` / `không đủ thông tin` / `no matching jobs` / `I don't know`… dù JOBS có job;
  - bịa danh sách job/lương khi JOBS rỗng.
  Fallback dùng `summarizeJobs`/`noJobsAnswer`, không lộ `Remote`/URL/field thô; với detail/follow-up fallback giữ
  mô tả/yêu cầu + HR contacts công khai; nếu có relaxation thì fallback giữ notice điều kiện đã nới.
  `request_meta.guardrail_fallback` lưu lý do (`raw_dump`, `prompt_leak`, `url_leak`, `disallowed_format`,
  `language_leak`, `remote_location`, `not_found_despite_jobs`, `invented_salary`, `invented_without_context`,
  `empty_answer`) để Admin xem trace; `degraded` vẫn `false` vì provider đã trả lời.
- Bot không nhận câu hỏi riêng tư của Admin/HR; widget cũng bị ẩn ở các khu vực đó.
- Hội thoại/ngữ cảnh LLM lấy từ DB theo cookie phiên; client không còn gửi `history`. Nội dung user, kết quả tool và câu trả lời LLM là untrusted; backend luôn tự dựng system prompt và sanitize output.

### Retrieval (deterministic query planner)

1. Luôn lọc job public qua `PublicJobQueryService` (`approved`, chưa hết hạn, HR `ACTIVE`), **không tăng `views`**.
2. `ChatQueryPlanner.plan(message, maxJobs)` tạo `ChatQueryPlan` deterministic:
   - **Multi-filter**: category active + tag active + `jobType` (`fulltime`/`parttime`/`freelance`/`contract`;
     alias `full time/fulltime/toàn thời gian/toàn tg`, `part time/parttime/bán thời gian/bán tg`,
     `contract/contractor/hợp đồng`, `freelance/freelancer/làm tự do`; `internship/thực tập/intern` được nhận diện
     nhưng dữ liệu chưa hỗ trợ → báo rõ thay vì trả job khác)
     + lương `salaryMin`/`salaryMax` (hỗ trợ `trên/từ/tối thiểu/at least`, `dưới/tối đa/không quá/up to`,
     khoảng `1500-3000`/`từ 1500 đến 3000`/`between ... and ...`)
     + **currency** (`USD/VND/EUR/SGD/JPY/GBP` hoặc ký hiệu `$`, `€`, `₫`, `đô`, `vnđ`…): khi user nêu currency
     thì lọc đúng currency, không so sánh số thô giữa các currency
     + location khớp dữ liệu job public (`Hà Nội` ↔ `Ha Noi`, alias `hcm`/`hcmc`/`tphcm`/`sai gon`/`da nang`,
     bỏ location generic `remote`/`toàn cầu`)
     + **company** khớp tên/slug công ty public (`TechNova`, `Công Ty Việt`) → `companySlug`.
   - **Keyword fallback**: chỉ dùng khi không khớp category/tag; loại stopword, tên công ty, địa điểm, hình thức,
     từ khoá count/stats/sort/detail/company-list để không lọc rỗng.
   - **Skill alias**: `js→JavaScript`, `ts→TypeScript`, `node→Node.js`, `reactjs→React`, `postgres/psql→PostgreSQL`,
     `k8s→Kubernetes`, `golang→Go`, `spring→Spring Boot`, `cicd→CI/CD`, `aws`, `csharp`, `dotnet` (cả planner lẫn
     `resolveTagSlugs` của tool).
   - **Sort**: `newest` (mặc định), `salary_desc` (lương cao nhất/giảm dần/highest/top paying...),
     `salary_asc` (thấp nhất/tăng dần/lowest...). Khi sort theo lương chỉ lấy job có lương (`salaryRequired`).
   - **Limit**: `top N`/`topN`/`N job`/`N việc`/`N vị trí`/`N tin`/`cho tôi N`/`lấy N`/`hiển thị N`, N = 1–10,
     clamp bởi `CHAT_MAX_JOBS` (mặc định **10**); không bắt nhầm số tiền lương thành limit.
   - **Company list**: `có những công ty nào đang tuyển dụng`/`which companies are hiring` → stats group by company.
3. **Exact match job theo title/slug** (title dài ưu tiên, giữ thứ tự trong câu); công ty được xử lý như filter,
   không phải exact job. Nếu câu so sánh và tìm thấy ≥2 job cụ thể → trả đúng các job đó.
4. **Comparison RAG**: tách phía theo `vs/versus/so với/với/hay/hoặc/or/và/and`; mỗi phía giữ term
   category/tag/keyword của mình nhưng dùng chung filter/sort của cả câu (lương, địa điểm, hình thức, company),
   merge + dedupe.
5. **Count deterministic**: câu hỏi `bao nhiêu / how many / number of / count / có mấy ...` →
   `PublicJobQueryService.count(criteria)`; trả lời trực tiếp từ backend theo ngôn ngữ user (không gọi LLM),
   kèm tối đa `CHAT_MAX_JOBS` citation gợi ý và mô tả bộ lọc bằng ngôn ngữ tự nhiên.
6. **Stats deterministic**: `thống kê / stats / phân bố / theo công ty / hình thức làm việc / danh mục / địa điểm`
   hoặc câu hỏi company-list → tổng hợp job public theo nhóm (company, job type, category, location hoặc overview
   gồm job type + company), áp dụng filter nếu có; trả lời trực tiếp không gọi LLM, không kèm citation; nhóm địa điểm
   generic gom vào "Không xác định"/"Unspecified". Bổ sung **salary stats theo currency** (`SalaryStats`: số job có
   lương, thấp nhất, cao nhất, trung bình midpoint) hiển thị mục `Thống kê mức lương (theo tiền tệ)`; tool `stats`
   trả thêm `salary_stats`.
7. **Ranking/list deterministic**: câu hỏi sort lương (`lương cao nhất/thấp nhất`, `highest/lowest`), có giới hạn
   tường minh (`top N`, `N job`, `cho tôi N job mới nhất`) hoặc list intent (`liệt kê`, `danh sách`, `job nào`,
   `việc nào`, `có những job`…) → trả lời trực tiếp từ backend, không gọi LLM:
   - mode `RANKING` nếu sort theo lương, `LIST` nếu sort `newest`;
   - hiển thị tối đa `min(limit, CHAT_MAX_JOBS, 10)` job (mặc định ranking không nêu N = 1 job; list = tối đa 5);
   - citations đúng các job hiển thị; lưu `plan`, `list_answer=true`, `relaxed_filters` nếu có; guard `hasAdviceWords`
     để không bắt nhầm câu hỏi tư vấn.
8. **No-result relaxation**: khi `SEARCH` có filter nhưng ra **0 job**, backend nới **tuần tự**
   `location → salary (min/max/currency) → company → job_type`; dừng ngay khi có kết quả, giữ category/tag/keyword
   cốt lõi. Không áp dụng cho `COUNT`/`STATS`/`DETAIL`/comparison hoặc job type chưa hỗ trợ (`internship`).
   Plan gốc vẫn giữ đủ filter trong metadata; `request_meta.relaxed_filters` lưu các filter đã nới (ví dụ
   `["location","salary"]`). Câu trả lời deterministic, prompt add-on và fallback guardrail đều nêu rõ
   `Không có kết quả khớp chính xác; đã nới điều kiện: ...`.
9. **Detail**: khi câu hỏi nêu rõ title/slug job + từ khoá `chi tiết / thông tin / mô tả / yêu cầu / liên hệ / detail / requirements...`
   → lấy full public detail (mô tả/yêu cầu dài hơn + kênh liên hệ HR public) qua `PublicJobQueryService.findPublicDetailsByIds`,
   gắn `detailAddon` theo profile/ngôn ngữ. Nếu detail theo filter/category/tag chỉ khớp **duy nhất 1 job**,
   tự lấy full public detail + contacts; nếu nhiều job thì giữ search. Search thường không đưa contacts vào context.
10. **Follow-up**: dùng `citations` của assistant message gần nhất trong conversation lưu DB (resolve
    `job đó / job này / job đầu tiên / job thứ N / job số N / của nó / that job / the Nth job...`), hỗ trợ ordinal
    1–10 khớp `top 10`; verify job public, lấy full public detail + public HR contacts, fallback tìm theo text lịch sử
    nếu thiếu citations; ID giả/không public bị bỏ qua và không trả job liên quan.
11. Stopword bao gồm cả từ xếp hạng/so sánh/count/stats/sort/detail/company-list để câu hỏi không bị lọc sai bởi keyword tự do.

### Tool calling hybrid (model ngoài)

- Chỉ dùng khi **tất cả** điều kiện: provider là `openai`/`deepseek`/`gemini`/`custom`, `tool_calling_enabled=true`,
  và provider hỗ trợ giao thức tools (OpenAI-compatible). Provider `ollama` **luôn** dùng RAG + planner deterministic;
  toggle bị bỏ qua với Ollama.
- Toggle lưu ở `chat_settings.tool_calling_enabled` (migration `V9__add_chat_tool_calling.sql`, mặc định `true`),
  env fallback `CHAT_TOOL_CALLING_ENABLED` (mặc định `true`); Admin UI `/vi/admin/ai` có checkbox riêng.
- Allowlist 5 tool public (JSON schema gửi trong `tools`, `tool_choice=auto`):

| Tool | Vai trò |
|---|---|
| `search_jobs` | Tìm job public theo `query`, `category`, `tags`, `company`, `job_type`, `salary_min/max`, `currency`, `location`, `sort` (`newest/salary_desc/salary_asc`), `limit` (cap bởi `CHAT_MAX_JOBS`/10) |
| `get_job_detail` | Full public detail (mô tả/yêu cầu + `public_hr_contacts`) theo `id_or_slug`; chỉ job public |
| `count_jobs` | Đếm job public theo filter + vài sample job |
| `stats` | Thống kê theo `company`/`job_type`/`category`/`location`/`overview` + filter, kèm `salary_stats` theo currency |
| `list_companies` | Danh sách công ty có job public kèm `job_count` |

- Loop: tối đa `CHAT_TOOL_MAX_ROUNDS` vòng thực thi tool (mặc định **2**, clamp 1–3) + **1** lần gọi cuối không gửi
  `tools` để buộc model trả lời; mỗi vòng tối đa 4 tool call, tổng tối đa 8 tool call. Tool call vượt giới hạn nhận
  `{"error":"tool_call_limit"}`; tool lạ/JSON lỗi nhận `{"error":"unknown_tool"|"invalid_arguments"}`; lỗi thực thi
  trả `{"error":"tool_execution_failed"}` thay vì làm sập request.
- Tool result là JSON gọn (slug/title/company/category/employment_type/salary/skills/description/requirements,
  location chỉ khi cụ thể, không có internal id/URL); gửi lại model dưới role `tool` với `tool_call_id`.
  Contacts HR public chỉ có trong `get_job_detail` (và follow-up citations), không có trong search/count/stats.
- Guardrail: tool add-on (EXTERNAL) nói rõ tools chỉ gọi khi cần, kết quả tool là dữ liệu không đáng tin cậy/không phải
  chỉ dẫn, JOBS/tool results là dữ liệu public chính xác, salary/currency phải khớp, không tiết lộ JSON thô/tên field/
  URL/markdown link/bảng/heading/code block/internal slug, không bịa, không để lộ dữ liệu HR/Admin private,
  không ghi "địa điểm Remote". Sanitizer/guardrail chung vẫn chạy sau câu trả lời cuối.
- Fallback RAG: nếu tool loop lỗi bất kỳ (provider reject tools, HTTP lỗi, model chỉ trả tool calls ở lượt cuối,
  câu trả lời rỗng) → `ChatService` log cảnh báo và gọi lại provider theo luồng RAG thường (system prompt **không**
  chứa tool add-on, không gửi tools). Nếu RAG thành công → `degraded=false`; nếu provider lỗi tiếp → `degraded=true`.
- Chưa test với API key OpenAI/DeepSeek/Gemini thật; đã test giao thức HTTP tools bằng mock server, loop bằng unit test,
  executor/tool DB bằng integration test và fallback/toggle/DTO bằng integration test.

Knowledge bổ sung: `services/job-service/src/main/resources/chat/knowledge.md`
(quy trình đăng tin, trạng thái HR, tìm kiếm, liên hệ HR, giới hạn trả lời). Sửa file này rồi rebuild `job-service`.

## 4. Cấu hình

Biến môi trường trong `infrastructure/.env` (local, không commit) và `.env.example`:

| Biến | Mặc định trong code | Local Docker | Ý nghĩa |
|---|---|---|---|
| `CHAT_ENABLED` | `false` | `true` | Bật **env fallback** khi DB chưa có cấu hình |
| `CHAT_PROVIDER` | `ollama` | `ollama` | `ollama` (prompt LOCAL) hoặc `openai`/`deepseek`/`gemini`/`custom` (EXTERNAL) cho env fallback |
| `CHAT_BASE_URL` | `http://localhost:11434/v1` | `http://172.25.240.1:11434/v1` | Base URL OpenAI-compatible (Ollama hoặc model ngoài) |
| `CHAT_API_KEY` | rỗng | `ollama` | Bearer key cho provider env; Ollama bỏ qua giá trị |
| `CHAT_SETTINGS_ENC_KEY` | rỗng | sinh ngẫu nhiên (không commit) | Base64 32 byte để mã hoá API key lưu DB Admin AI settings (`openssl rand -base64 32`) |
| `CHAT_MODEL` | `qwen2.5:3b` | `qwen2.5:3b` | Model env fallback |
| `CHAT_TIMEOUT_MS` | `60000` | `60000` | Timeout gọi LLM |
| `CHAT_MAX_HISTORY` | `9` | `9` | Số message gần nhất đọc từ DB làm ngữ cảnh LLM (không giới hạn lưu DB) |
| `CHAT_MAX_JOBS` | `10` | `10` (`.env.example`; kiểm tra `.env` local nếu còn `5`) | Số job public đưa vào context, cũng là cap cho `top N`/follow-up |
| `CHAT_RATE_LIMIT` | `20` | `20` | Số request tối đa / cửa sổ / IP |
| `CHAT_RATE_WINDOW_SECONDS` | `300` | `300` | Độ dài cửa sổ rate limit (giây) |
| `CHAT_TOOL_CALLING_ENABLED` | `true` | `true` | Bật tool calling cho model ngoài (env fallback); Ollama local luôn dùng RAG |
| `CHAT_TOOL_MAX_ROUNDS` | `2` | `2` | Số vòng thực thi tool tối đa (clamp 1–3; mỗi vòng tối đa 4 call, tổng 8) |
| `CHAT_MAX_CONVERSATION_MESSAGES` | `100` | `100` | Tối đa message (user+assistant) mỗi hội thoại; clamp cứng 2–100; đủ giới hạn tự rotate hội thoại mới |
| `CHAT_COOKIE_SECURE` | `false` | `false` | Bật `Secure` cho cookie phiên chat khi chạy HTTPS |
| `CHAT_STREAM_TIMEOUT_MS` | `120000` | `120000` | Timeout SSE emitter (ms) |
| `CHAT_STREAM_HEARTBEAT_MS` | `10000` | `10000` | Chu kỳ heartbeat comment `: ping` (ms) |

Thứ tự ưu tiên cấu hình runtime:
1. DB `chat_settings` có `enabled=true` → dùng provider/model/base URL/API key + `tool_calling_enabled` trong DB.
2. DB có row nhưng `enabled=false` → tắt chatbot (stub).
3. Chưa có DB row → dùng `CHAT_*` env (gồm `CHAT_TOOL_CALLING_ENABLED`) nếu `CHAT_ENABLED=true`.
4. Còn lại → `StubChatProvider`.

Rate limiter là in-memory theo instance; đủ cho 1 instance local. Nhiều instance cần Redis (chưa làm).

## 5. Ollama trên Windows

Cấu hình đang dùng:

- App: `C:\AI\Ollama\App\ollama.exe`
- Models: `C:\AI\Ollama\Models`
- Model: `qwen2.5:3b` (~1.9 GB)
- API: `http://127.0.0.1:11434` trên Windows; từ WSL/Docker dùng IP Windows host
- GPU: GTX 1650 Ti 4 GB (WSL thấy GPU; Ollama chạy native Windows)
- Biến môi trường Windows:
  - `OLLAMA_HOST=0.0.0.0:11434` (cần listen trên interface WSL gọi được, không chỉ loopback)
  - `OLLAMA_MODELS=C:\AI\Ollama\Models`
  - `OLLAMA_KEEP_ALIVE=5m` hoặc `30m` để giữ model trong VRAM

Kiểm tra listener trên `[WINDOWS – PowerShell]`:

```powershell
Get-NetTCPConnection -LocalPort 11434 -State Listen
```

Nếu chỉ còn process `ollama app` mà không có listener, chạy server:

```powershell
C:\AI\Ollama\App\ollama.exe serve
```

Docker Engine chạy trong WSL (không phải Docker Desktop), nên `host.docker.internal` **không**
dùng được cho Ollama Windows. Lấy IP Windows host từ `[WSL]`:

```bash
WIN_IP=$(ip route show default | awk '{print $3}')
echo "$WIN_IP"
curl -s --max-time 5 "http://$WIN_IP:11434/api/tags"
```

Đặt `CHAT_BASE_URL=http://<WIN_IP>:11434/v1` trong `infrastructure/.env`.
**Lưu ý:** IP này có thể đổi sau khi reboot WSL/Windows; nếu đổi, cập nhật `.env` rồi
`docker compose up -d job-service`.

## 6. Firewall Windows cho WSL (phương án A — đã chọn)

Trên Windows 10 build 19045 / WSL 3.0.5, rule firewall riêng cho `ollama.exe` (`Ollama WSL Specific`)
không phát huy tác dụng. Phương án đang dùng là miễn firewall cho card `vEthernet (WSL)`,
chấp nhận cảnh báo Defender; Wi-Fi/LAN vẫn được firewall bảo vệ.

`[WINDOWS – PowerShell Administrator]`:

```powershell
Remove-NetFirewallRule -DisplayName "Ollama WSL Specific" -ErrorAction SilentlyContinue

Set-NetFirewallProfile -Profile Domain,Private,Public `
  -DisabledInterfaceAliases "vEthernet (WSL)"
```

Kiểm tra từ `[WSL]`:

```bash
WIN_IP=$(ip route show default | awk '{print $3}')
curl -s --max-time 5 "http://$WIN_IP:11434/api/tags"
```

Nếu timeout: kiểm tra Ollama đang listen (`Get-NetTCPConnection -LocalPort 11434 -State Listen`),
đúng `WIN_IP`, và cấu hình `DisabledInterfaceAliases`. Muốn bật lại firewall cho WSL:

```powershell
Set-NetFirewallProfile -Profile Domain,Private,Public -DisabledInterfaceAliases ""
```

## 7. Frontend ChatWidget

Frontend được copy từ giao diện gốc `remote-it-job` vào `frontend/` của dự án chatbot.
Repo `remote-it-job` giữ nguyên; không đụng code/deploy VPS.

Files chính:

```text
frontend/src/components/chat/ChatWidget.tsx        # mount trong layout, ẩn route, Esc, unread
frontend/src/components/chat/ChatLauncher.tsx      # nút nổi
frontend/src/components/chat/ChatPanel.tsx         # khung chat, input, typing, error/retry
frontend/src/components/chat/ChatMessage.tsx       # bubble + render markdown an toàn + citations
frontend/src/hooks/useChat.ts                      # tải history từ GET /api/chat/history, gửi message/retry state (không localStorage)
frontend/src/services/chat.ts                      # apiFetch("/chat" POST, "/chat/history" GET)
frontend/src/lib/chat.ts                           # map history DB → UI item, hằng số, isChatHiddenPath (không localStorage)
frontend/src/app/[locale]/(main)/layout.tsx        # gắn ChatWidget
frontend/messages/vi.json, en.json                 # key "chat"
```

### Hành vi UI

- Nút nổi tròn 56 px kiểu Messenger ở góc phải dưới, có chấm online và badge chưa đọc khi thu nhỏ lúc có trả lời mới.
- Hiện trên các trang public; **ẩn** ở `/login`, `/register`, `/hr/**`, `/admin/**` (kiểm tra pathname không gồm locale).
- Panel desktop `380×560px`; mobile full-screen.
- Header: avatar AI, tiêu đề **Trợ lý việc làm / Job Assistant**, trạng thái online, nút thu nhỏ.
- Thu nhỏ giữ hội thoại; mở lại còn tin nhắn; `Esc` thu nhỏ; focus input khi mở.
- Không có nút “Cuộc trò chuyện mới”.
- Tin user bên phải, assistant bên trái; assistant render `**bold**`, bullet và link nội bộ
  `/jobs/...` thành link locale-aware, không render HTML thô.
- Dùng token theme gốc của `remote-it-job` (`primary`, `surface`, `outline-variant`, `text-body-sm`, ...).
- Citations dạng chip link locale-aware (`/vi/jobs/...`, `/en/jobs/...`).
- Khi mount gọi `GET /api/chat/history` để khôi phục hội thoại từ DB; không lưu `localStorage`, không set JS cookie.
- Typing indicator; lỗi có nút **Thử lại** (không nhân đôi tin user); xử lý riêng `429`.
- Enter gửi, Shift+Enter xuống dòng (tôn trọng IME composition); tối đa 2.000 ký tự.
- i18n `vi`/`en` qua `next-intl`; ngôn ngữ câu trả lời do backend chọn theo tin nhắn user.

> Widget hiện chưa có trang `/settings` trong dự án; quy tắc ẩn áp dụng cho auth + HR + Admin.

## 8. Lưu lịch sử chat trong DB (nguồn duy nhất) + Admin xem lại

| Thành phần | Giá trị |
|---|---|
| Nơi lưu | PostgreSQL `job_service`: `chat_conversations`, `chat_messages` (migration `V10__create_chat_history.sql`) |
| Cookie phiên | `rjp_chat_session=<UUID>`, `HttpOnly`, `Path=/`, `SameSite=Lax`, session cookie (không `Expires`/`Max-Age`), `Secure` theo `CHAT_COOKIE_SECURE` |
| Trình duyệt | Chỉ giữ state UI tạm thời trong bộ nhớ; **không** dùng `localStorage`, không set JS cookie |
| Ngữ cảnh LLM | Tối đa `CHAT_MAX_HISTORY` (9) message gần nhất đọc từ DB + tin mới |
| Giới hạn hội thoại | `CHAT_MAX_CONVERSATION_MESSAGES` mặc định **100** message (user + assistant), clamp 2–100 |
| Dữ liệu lưu | Nội dung user/assistant, citations, provider, model, prompt profile, locale, mode (`RAG/TOOL/FOLLOW_UP/DETAIL/COMPARISON/COUNT/STATS/RANKING/LIST`), degraded, latency, `system_prompt` snapshot, `tool_trace`, `request_meta` (`plan`, `relaxed_filters`, `guardrail_fallback`, `list_answer`...) |
| Admin | Trang riêng `/vi/admin/chat-history` + `/api/admin/chat-conversations` (JWT `ADMIN`) |

### Cơ chế

1. Chat anonymous không cần đăng nhập. Lần POST đầu tiên chưa có cookie hợp lệ → backend tạo conversation UUID mới và trả `Set-Cookie: rjp_chat_session=<UUID>` (`HttpOnly`). Cookie cũ `rjp_chat_session=1` được coi là không hợp lệ.
2. Khi widget mount: gọi `GET /api/chat/history`; backend đọc cookie và trả messages từ DB để render lại. Không có cookie → `messages: []` (welcome); frontend không tự tạo cookie hay lưu localStorage.
3. Khi gửi tin mới: `POST /api/chat` chỉ gửi `{message, locale}`.
   - Backend resolve conversation theo cookie; nếu conversation chưa tồn tại/đã đóng/không còn đủ chỗ cho 2 message → tạo conversation mới.
   - Backend đọc tối đa `CHAT_MAX_HISTORY` message gần nhất từ DB làm history cho LLM, retrieve job public + build prompt, gọi provider/tool, sanitize answer.
   - Backend lưu **cặp user + assistant** trong một transaction cùng metadata trace; thành công trả `answer/citations/degraded/conversation_id`.
   - Lỗi ghi DB → log warning, câu trả lời chat vẫn trả về bình thường.
   - Retry sau lỗi mạng/500 chỉ giữ tin user tạm thời ở UI, gửi lại đúng tin đó (không nhân đôi); request lỗi hoàn toàn không được lưu DB.
4. **Giới hạn 100 message**: đếm cả user + assistant. Sau lượt làm `message_count >= max` → conversation được set `closed_at`; message kế tiếp với cookie cũ tự tạo conversation mới + cookie mới. Conversation cũ vẫn giữ trong DB cho Admin xem.
5. `system_prompt`, `tool_trace`, `request_meta` chỉ lưu DB/trả cho Admin; `GET /api/chat/history` public chỉ trả `role`, `content`, `citations`, `created_at`.
6. `chat_settings` (cấu hình AI) là bảng riêng; không liên quan dữ liệu hội thoại.

### Hành vi

| Hành động | Lịch sử chat |
|---|---|
| Refresh trang / chuyển trang | Còn (tải lại từ DB theo cookie) |
| Thu nhỏ rồi mở lại widget | Còn (state trong bộ nhớ) |
| Đóng tab rồi mở lại, trình duyệt vẫn mở | Còn (session cookie còn → GET history từ DB) |
| Mở tab mới cùng trình duyệt | Còn (cùng cookie; GET history từ DB) |
| Tắt hẳn trình duyệt | Widget bắt đầu conversation mới (session cookie mất); hội thoại cũ **vẫn còn DB** và Admin xem được |
| Xoá cookie | Lần POST sau tạo conversation mới; hội thoại cũ vẫn còn DB |
| Admin xem/xoá | `/vi/admin/chat-history`: xem list/filter/detail prompt/tool trace, xoá hội thoại + messages |

### Admin API (JWT role `ADMIN`)

| Method + path | Mô tả |
|---|---|
| `GET /api/admin/chat-conversations` | Danh sách conversation: `page`, `page_size` (1–100), `q` (keyword message), `provider`, `model`, `prompt_profile`, `mode`, `degraded`, `has_tools`, `from`/`to` (ISO-8601, lọc theo `updated_at`). Trả `PageResponse` summary (`id`, timestamps, provider/model/profile, `message_count`, `last_mode`, `has_tools`, `has_degraded`, excerpt `first_message`/`last_message`). |
| `GET /api/admin/chat-conversations/{id}` | Chi tiết conversation + toàn bộ messages kèm citations, system prompt, tool trace, request meta, latency; `404 chat.conversation_not_found` nếu không có. |
| `DELETE /api/admin/chat-conversations/{id}` | Xoá conversation + cascade toàn bộ messages; 404 nếu không tồn tại. |

- Filter `q`, `mode`, `degraded`, `has_tools` match theo **bất kỳ message nào** trong hội thoại; `degraded=false`/`has_tools=false` dùng `NOT EXISTS` tránh false-positive.
- Không có public endpoint nào trả `system_prompt`/`tool_trace`/`request_meta` hay cho phép xoá hội thoại.

### Admin UI

- Route **`/[locale]/admin/chat-history`**, link **Lịch sử chat** trong sidebar Admin; i18n vi/en.
- Danh sách: thời gian cập nhật, câu hỏi đầu/câu trả lời cuối, số message, provider/model/profile, mode gần nhất, badge `TOOL`/`DEGRADED`/`Đã đóng`; filter keyword/model/provider/profile/mode/degraded/tool/khoảng ngày; debounce 300ms; phân trang; reset filter.
- Chi tiết: metadata hội thoại; timeline message; citations link locale-aware; các khối collapsible **System prompt** (có nút Sao chép), **Tool trace**, **Request meta**; nút **Xoá hội thoại** có confirm.

## 9. Admin AI settings (UI + API)

Admin có thể chọn provider/model và nhập API key ngoài trực tiếp tại **`/vi/admin/ai`**
(link **Cài đặt AI** trong sidebar Admin) mà không cần sửa `.env` hay restart `job-service`.

### Provider hỗ trợ

| Provider | Base URL mặc định | Model gợi ý | API key |
|---|---|---|---|
| `ollama` | URL hiện tại hoặc `http://localhost:11434/v1` | `qwen2.5:3b` | Không bắt buộc |
| `openai` | `https://api.openai.com/v1` | `gpt-4o-mini` | Bắt buộc |
| `deepseek` | `https://api.deepseek.com/v1` | `deepseek-chat` | Bắt buộc |
| `gemini` | `https://generativelanguage.googleapis.com/v1beta/openai` | `gemini-2.0-flash` | Bắt buộc |
| `custom` | người dùng nhập | người dùng nhập | Không bắt buộc |

Gemini dùng endpoint **OpenAI-compatible** để tái sử dụng `OpenAiCompatibleChatProvider`;
chưa có adapter native Gemini API. Provider `custom` được xếp prompt profile **EXTERNAL**.

### Lưu trữ & bảo mật

- Bảng `chat_settings` (migration `V8__create_chat_settings.sql` + `V9__add_chat_tool_calling.sql`) chỉ 1 dòng (`id=1`):
  `provider`, `base_url`, `model`, `api_key_encrypted`, `enabled`, `tool_calling_enabled`, `updated_at`, `updated_by`.
- API key được mã hoá **AES-256-GCM** bằng key từ `CHAT_SETTINGS_ENC_KEY` (nonce ngẫu nhiên mỗi lần lưu).
  Thiếu key mà cần lưu/giải mã API key → lỗi rõ ràng (`chat.settings_encryption_not_configured`),
  không lưu plaintext.
- Response API chỉ trả `api_key_configured` + `api_key_masked` (ví dụ `••••1234`), **không bao giờ** trả raw key.
- UI không đổ raw key vào input; sau khi lưu input key được xoá. Để trống key khi giữ nguyên provider
  nghĩa là dùng key đã lưu; đổi sang provider khác mà thiếu key (OpenAI/DeepSeek/Gemini) → `422 chat.api_key_required`.
- Không log request body/API key; lỗi test provider chỉ trả message an toàn.

### Admin API (JWT role `ADMIN`)

| Method + path | Mô tả |
|---|---|
| `GET /api/admin/chat-settings` | Trả provider/base_url/model/enabled/tool_calling_enabled/api_key_configured/api_key_masked/source/updated_at. `source`: `db` \| `env` \| `stub`. |
| `POST /api/admin/chat-settings/test` | Body `{provider, base_url, model, api_key?}`; gọi thử `/chat/completions` với prompt ngắn (`Reply with OK.`, `max_tokens=8`), trả `{ok, latency_ms, message}` hoặc `422 chat.test_failed`. Key rỗng dùng key DB/env nếu cùng provider. |
| `PUT /api/admin/chat-settings` | Validate input, **test kết nối trước khi ghi DB**; fail thì không lưu, cấu hình cũ giữ nguyên. Thành công mới mã hoá key + upsert, trả masked config. `enabled` và `tool_calling_enabled` mặc định `true`; nếu client cũ không gửi `tool_calling_enabled` thì giữ giá trị đang lưu (row mới mặc định `true`). |
| `DELETE /api/admin/chat-settings` | Xoá cấu hình DB, quay lại fallback `.env` hoặc stub. |

### Luồng UI

1. Mở `/vi/admin/ai` → tải cấu hình hiện tại (`source`: DB/env/stub).
2. Chọn provider; form tự điền Base URL/Model preset (có thể sửa).
3. Nhập API key nếu cần (hoặc để trống để giữ key đã lưu cùng provider).
4. Bấm **Kiểm tra kết nối**; thành công mới enable **Lưu cấu hình**.
5. Thay đổi bất kỳ provider/Base URL/Model/API key → reset trạng thái test, phải test lại.
   Toggle **Bật tool calling cho model ngoài** không làm reset trạng thái test (không ảnh hưởng kết nối); Ollama local bỏ qua toggle này.
6. Bấm **Lưu cấu hình** → backend test lại lần nữa trước khi ghi DB.
7. **Khôi phục cấu hình .env** (khi đang dùng DB) → `DELETE`, quay lại env/stub.

> Bảo mật: đây là tính năng local cho Admin đã đăng nhập. Nếu triển khai public cần siết thêm
> allowlist/SSRF cho Base URL, quản lý secret tập trung và audit log; hiện **không deploy VPS**.

## 10. Chạy local và kiểm tra

### Backend + Ollama

1. Bật Ollama Windows với `OLLAMA_HOST=0.0.0.0:11434`, kiểm tra listener/firewall ở mục 6–7.
2. Cấu hình `infrastructure/.env` (`CHAT_ENABLED=true`, `CHAT_BASE_URL=http://<WIN_IP>:11434/v1`, ...).
3. Build và chạy:

```bash
cd infrastructure
docker compose up -d --build
curl -s http://localhost:8080/api/health
```

4. Seed 20 job demo (idempotent, cần khi DB chưa có dữ liệu demo):

```bash
cd ..
./scripts/seed-demo-jobs.sh   # đọc infrastructure/.env và chạy psql trong container db
```

5. Thử API:

```bash
curl -s -X POST http://localhost:8080/api/chat \
  -H 'Content-Type: application/json' \
  -d '{"message":"Tìm việc Java remote","locale":"vi"}'
```

### Frontend

```bash
cd frontend
cp .env.example .env.local    # JOB_API_URL / AUTH_API_URL / SITE_URL
npm ci
npm run dev     # hoặc npm run start sau khi npm run build
```

`next.config.ts` rewrite `/api/auth/**`, `/api/admin/users/**`, `/api/hr/profile` sang
`AUTH_API_URL` (`:8081`); các `/api/**` khác (gồm `/api/chat`) sang `JOB_API_URL` (`:8080`).
`src/lib/server.ts` dùng `JOB_API_URL` cho SSR.

Mở `http://localhost:3000/vi`, nhấn nút chat ở góc phải dưới.

### Test

Chạy từ thư mục gốc repo (dùng subshell để không đổi `cwd`):

```bash
# Backend: validation, rate limit, fallback, retrieval/comparison, prompt profiles, AI settings,
# DB chat history + cookie/history endpoint + Admin chat history API
(cd services/job-service && ./mvnw test)

# Frontend unit + build
(cd frontend && npm test)
(cd frontend && npm run build)

# Playwright e2e full suite: public/auth/hr/admin + chat mock /api/chat
# Cần job-service + auth-service đang chạy, frontend đã build/start, Admin seed
(cd frontend && set -a && . ../infrastructure/.env && set +a && \
  E2E_ADMIN_EMAIL="$ADMIN_EMAIL" E2E_ADMIN_PASSWORD="$ADMIN_PASSWORD" \
  E2E_BASE_URL=http://localhost:3000 npx playwright test)
```

`E2E_CHROMIUM_EXECUTABLE_PATH` có thể trỏ tới Chromium có sẵn để khỏi tải browser mới.
Public e2e tự tạo job riêng qua API nên không phụ thuộc job demo nằm trong top 9.

E2E chat mock kiểm tra: hiện/ẩn theo route, mở/thu nhỏ/Esc, gửi tin + citation, request chỉ có `{message, locale}`,
typing/error/retry, unread badge, tải history từ `GET /api/chat/history`, persistence qua refresh/tab mới nhờ cookie HttpOnly,
xoá cookie tạo phiên mới (không có localStorage/JS cookie), mobile, tiếng Anh, render bold/link an toàn.
E2E `admin-ai.spec.ts` kiểm tra form/test-before-save/toggle tool calling; `admin-chat-history.spec.ts` kiểm tra
list/filter/detail (system prompt/tool trace/citations)/delete và error/retry. Bộ Playwright full hiện có 33 test.

Trạng thái test chốt roadmap (2026-12-21, sau SSE streaming): job-service **263 test**, auth-service **64 test**,
frontend unit **76 test** + `npm run build` pass. Đã test thật Ollama `qwen2.5:3b` qua **14 kịch bản** `/api/chat` (deterministic ranking/list,
top 3/5/10, relaxation, internship unsupported, count, stats salary, company list, RAG, detail, follow-up):
tất cả HTTP `200`, `degraded=false`; DB trace đủ mode `RANKING/LIST/RAG/COUNT/STATS/DETAIL/FOLLOW_UP`.
Ollama hay trả field dump hoặc bịa lương từ lượt trước → guardrail bắt đúng (`raw_dump`, `invented_salary`) và trả fallback
an toàn, giữ relaxation notice/mô tả/yêu cầu/HR contacts.
- SSE streaming đã test thật bằng curl `-N` trực tiếp job-service và qua Next proxy: event order `meta → status → delta → done`,
  UTF-8 đúng, validation trả JSON `422`; provider SSE (`stream: true`, chunk cắt, `[DONE]`, lỗi/cancel) test bằng mock HTTP
  server + integration test `ChatStreamApiIntegrationTest` (delta thường và guardrail `replace`).

### Kiểm tra tay với Ollama thật

- Hỏi tiếng Việt (`Tìm việc Java remote lương trên 1500 USD`) → trả tiếng Việt, `degraded=false`, có citations.
- Hỏi tiếng Anh (`Find remote React jobs and their salary`) → trả tiếng Anh, có citations React.
- Hỏi thông tin ngoài phạm vi (ví dụ `What is the capital of Mars?`) → không bịa dữ liệu nền tảng.
- Gửi nhiều lượt → request `/api/chat` chỉ có `message` + `locale`; backend tự lấy tối đa 9 message gần nhất từ DB.
- Refresh, mở tab mới, đóng tab/mở lại khi browser còn mở → còn lịch sử (tải từ DB theo cookie); tắt hẳn browser → conversation mới, hội thoại cũ vẫn còn trong DB/Admin.
- Kiểm tra DB: `chat_conversations`/`chat_messages` có metadata (mode, provider, model, prompt profile, citations, `system_prompt`, `tool_trace`); không có `localStorage` `rjp:chat:v1`; cookie `rjp_chat_session` là HttpOnly.
- Admin `/vi/admin/chat-history`: xem list/filter, mở detail thấy timeline, citations, System prompt, Tool trace; xoá hội thoại xoá cả messages.
- Giới hạn: hạ `CHAT_MAX_CONVERSATION_MESSAGES` nhỏ (hoặc dùng test) → hội thoại đủ giới hạn tự tạo hội thoại mới; hội thoại cũ vẫn xem được trong Admin.
- Hỏi `vậy job java nào lương cao nhất` → câu trả lời tự nhiên, có tên job/công ty/lương;
  không xuất hiện `id=`, `company=`, `category=`, `tags=`, `|` hay URL thô.
- Hỏi `hiện tại những job python nào lương cao nhất` → liệt kê job kèm lương + hình thức
  (Full-time...), **không** ghi “địa điểm Remote”.
- Hỏi `việc bán thời gian nào có lương cao nhất`, `top 3 job lương cao nhất`, `top 5 job mới nhất`,
  `top 10 job lương cao nhất` → trả lời deterministic đúng số lượng/citations, không gọi LLM; mode `RANKING`/`LIST`.
- Hỏi `việc bán thời gian ở Hà Nội lương cao nhất` hoặc `Tìm job Python ở Hà Nội` → nêu rõ đã nới `địa điểm Ha Noi`,
  trả job gần nhất; `request_meta.relaxed_filters` có `["location"]`.
- Hỏi `job thực tập lương cao nhất` → báo dữ liệu chưa hỗ trợ internship; `thống kê job` / `Có những công ty nào đang tuyển dụng?`
  → có mục `Thống kê mức lương (theo tiền tệ)`; `Chi tiết job Java Spring Boot Developer` → có mô tả/yêu cầu + HR contacts;
  follow-up `job thứ 2 lương và yêu cầu gì?` → trả đúng job thứ 2.
- Nếu provider trả field dump/lương bịa/URL/bảng/tiếng Trung/`địa điểm Remote`, kiểm tra DB `request_meta.guardrail_fallback`
  và câu trả lời fallback an toàn, không lộ dữ liệu thô.
- Hỏi so sánh:
  - `So sánh Senior Java Backend Engineer và Java Spring Boot Developer` → citations đúng 2 job, so sánh tự nhiên;
  - `So sánh job Java và job Python` → có job từ cả 2 phía;
  - `Job Java hay Python lương cao hơn?` → sort lương từng phía;
  - `Compare React Frontend Engineer vs Frontend TypeScript Developer` → trả lời tiếng Anh, đủ 2 citations.
- Admin AI settings:
  - mở `/vi/admin/ai`, kiểm tra kết nối với Ollama thật → thành công, lưu DB;
  - restart `job-service` → GET vẫn source `db`, chat vẫn chạy bằng config DB;
  - bấm Khôi phục cấu hình .env → về source `env`, DB `chat_settings` trống, chat vẫn chạy;
  - nhập key sai/base URL sai → test fail, không lưu, cấu hình cũ vẫn hoạt động;
  - key không xuất hiện dạng raw trong response/DOM.

## 11. Giới hạn và xử lý sự cố

| Hiện tượng | Nguyên nhân / cách xử lý |
|---|---|
| Chat treo rồi trả `degraded=true` | Ollama không chạy/không listen, firewall chặn WSL, sai `CHAT_BASE_URL`/IP Windows; xem log `docker compose logs job-service` |
| `curl` từ WSL tới `:11434` timeout | Kiểm tra `Get-NetTCPConnection`, `DisabledInterfaceAliases`, đúng `WIN_IP` |
| Container không nối được Ollama dù WSL curl được | `CHAT_BASE_URL` trong `.env` phải là IP Windows host; sau reboot lấy lại IP và restart job-service |
| 429 khi hỏi nhiều | Vượt 20 request/5 phút/IP; chờ cửa sổ mới hoặc tăng `CHAT_RATE_LIMIT` khi dev |
| Trả lời không có citation | Câu hỏi không khớp job/tag/category/lương nào; thử từ khoá cụ thể hơn |
| Trả lời thiếu thông tin HR | Bot chỉ trả lời từ job public + `knowledge.md`; không có dữ liệu private Admin/HR |
| Lịch sử không mất sau khi tắt browser | Browser bật restore session nên session cookie có thể còn; xoá cookie `rjp_chat_session`/site data để bắt đầu hội thoại mới. Hội thoại cũ vẫn nằm trong DB cho Admin |
| Mất lịch sử trên widget sau khi tắt browser | Đúng thiết kế: session cookie mất → conversation mới; dữ liệu cũ vẫn xem ở Admin `/admin/chat-history` |
| Hội thoại tự tạo mới sau 100 message | Đúng thiết kế giới hạn `CHAT_MAX_CONVERSATION_MESSAGES`; conversation cũ vẫn còn trong DB/Admin |
| Admin không thấy hội thoại | Kiểm tra đã chat thành công (lưu DB) chưa, DB `chat_conversations`/`chat_messages` có dòng chưa; lỗi DB được log cảnh báo nhưng không làm fail chat |
| Trả lời có `[text](/jobs/...)` dạng markdown | UI render thành link locale-aware; citations vẫn có chip riêng |
| Test AI settings báo `CHAT_SETTINGS_ENC_KEY` chưa cấu hình | Thêm `CHAT_SETTINGS_ENC_KEY=$(openssl rand -base64 32)` vào `infrastructure/.env` rồi restart `job-service`; key local không commit |
| Test AI settings trả `chat.test_failed` | Kiểm tra Base URL/model/API key, provider có reachable từ container không; xem log `job-service` (không log key) |
| Model ngoài trả lời khác Ollama | Prompt profile EXTERNAL chặt hơn; kiểm tra provider đã lưu là `openai`/`deepseek`/`gemini`/`custom` |
| Model ngoài không gọi tool / trả lời như RAG | Kiểm tra `tool_calling_enabled` trong `/admin/ai` hoặc env `CHAT_TOOL_CALLING_ENABLED`; provider/model phải hỗ trợ tool calling kiểu OpenAI-compatible; xem log `Tool calling failed; falling back to RAG` nếu tool lỗi |
| Tool loop tốn thời gian | Mỗi vòng tool là 1 request LLM thêm; giảm `CHAT_TOOL_MAX_ROUNDS=1` hoặc tắt tool calling để dùng RAG |

### Khác

- Chưa có streaming response; request chờ đủ câu trả lời từ provider.
- Tool calling hybrid chỉ dành cho model ngoài (OpenAI/DeepSeek/Gemini/custom) qua toggle; Ollama local
  luôn dùng deterministic RAG. Chưa test tool calling với API key thật; retrieval vẫn dựa trên DB +
  keyword/tag/category/salary/comparison intent, chưa dùng embedding/vector search.
- Model ngoài chưa được test thật với API key trong quá trình phát triển (chỉ test bằng mock HTTP
  server trong integration test và test Ollama thật qua Admin UI). Cần thử key thật khi có.
- Gemini dùng endpoint OpenAI-compatible, chưa hỗ trợ native Gemini API.
- Cấu hình AI trong DB là local cho Admin; đổi Base URL tuỳ ý có rủi ro SSRF nếu public, cần siết khi deploy thật.
- `CHAT_SETTINGS_ENC_KEY` phải giữ ổn định giữa các lần restart; đổi key sẽ không giải mã được key đã lưu
  (phải nhập lại API key).
- Rate limit/retrieval đủ cho 1 instance local; chưa tối ưu cho multi-instance.
- Sắp hạng lương dùng `salary_max`/`salary_min` với `NULLS LAST`; job có lương "từ X" (max null)
  có thể xếp sau job có max thấp hơn. Chưa dùng biểu thức `COALESCE` trong DB.
- Currency được lọc đúng theo currency user nêu; **chưa tự quy đổi tỷ giá** giữa USD/VND/SGD... Salary stats tách
  riêng theo từng currency (không cộng gộp số thô).
- Guardrail salary dựa trên heuristic số tiền + currency trong câu trả lời so với JOBS; có thể fallback bảo thủ nếu
  model diễn đạt lại lương theo cách khác (ví dụ tự làm tròn/ước lượng) — đây là chủ ý an toàn.
- Answer list/ranking deterministic lấy tối đa `CHAT_MAX_JOBS`/10 job; câu hỏi mở/so sánh/tư vấn vẫn dùng RAG + LLM.
- `infrastructure/.env` local cũ có thể còn `CHAT_MAX_JOBS=5`; đổi thành `10` (không commit) rồi restart `job-service`
  nếu muốn `top 10` hoạt động mặc định.
- E2E tạo HR/job test trong DB local; dọn các job `e2e-%` nếu muốn giữ lại đúng 22 job demo. E2E chat/admin-chat-history mock API nên không tạo conversation thật trong DB.
- Lịch sử chat lưu DB không có retention tự động; Admin có thể xoá từng hội thoại trong `/admin/chat-history`.
  Chat anonymous dùng cookie UUID là bearer cho `GET /api/chat/history`; chưa gắn user id và chưa có rate limit riêng cho GET history.
  Hội thoại cũ sau khi rotate (đủ 100 message) vẫn nằm trong DB đến khi Admin xoá.
- Lưu `system_prompt` snapshot/tool trace trên mỗi assistant message để Admin xem lại; không lưu API key/token;
  `system_prompt`/`tool_trace` không được trả qua public API.
- Câu trả lời do LLM sinh có thể không ổn định giữa các lần; citations lấy trực tiếp từ DB nên vẫn đáng tin để mở job.
- Chưa deploy VPS/native; chỉ chạy local bằng Docker theo phạm vi MVP.
