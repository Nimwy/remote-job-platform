# Chatbot

Chatbot tư vấn việc làm remote cho Remote Job Platform, chạy **local bằng Docker**:

- Backend chat nằm trong `job-service` (không thêm service/container JVM mới).
- Frontend là bản giao diện gốc của dự án `remote-it-job` (Next.js 16 + React 19 + Tailwind 4
  + TanStack Query + next-intl), bao gồm ChatWidget nổi kiểu Messenger.
- Backend gồm `auth-service :8081` + `job-service :8080`; Next rewrite `/api/**` tới đúng service.
- LLM chạy local trên **Ollama Windows** hoặc model ngoài (OpenAI / DeepSeek / Gemini /
  custom OpenAI-compatible) cấu hình qua Admin UI `/admin/ai`.
- Lịch sử chat lưu **phía trình duyệt người dùng**, không lưu DB server.
- Retrieval nền tảng là RAG + deterministic query planner + follow-up citations. **Tool calling hybrid**
  (OpenAI-compatible tools loop) chỉ bật cho **model ngoài** (OpenAI/DeepSeek/Gemini/custom), có toggle bật/tắt,
  fallback về RAG khi tool lỗi; **Ollama local luôn dùng RAG + query planner deterministic** (không gửi tools).

> Phạm vi hiện tại là MVP local. **Không deploy VPS/native** trong giai đoạn này; nhánh
> `deploy/docker` giữ trạng thái Docker gốc, công việc chatbot nằm trên nhánh `feature/chatbot`.

## 1. Kiến trúc

```text
Browser (ChatWidget trong frontend gốc remote-it-job)
   │  POST /api/chat (same-origin)
   ▼
Next.js :3000
   ├─ /api/auth/**, /api/admin/users/**, /api/hr/profile → auth-service :8081
   ├─ /api/** còn lại (gồm /api/chat, /api/admin/chat-settings) → job-service :8080
   └─ Admin UI /admin/ai ── GET/PUT/POST test/DELETE /api/admin/chat-settings → job-service
                                          │
                                          ├─ ChatRateLimiter (in-memory, 20 req / 5 phút / IP)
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
| `ChatController` | `POST /api/chat`, lấy client IP cho rate limiter |
| `ChatService` | Dựng prompt + history, chọn luồng tool calling (model ngoài + toggle) hay RAG, fallback RAG khi tool lỗi, sanitize output, gộp citations, trả degraded khi provider lỗi |
| `ChatToolCallingService` | Vòng lặp tool calling kiểu OpenAI: thực thi tool call, gửi kết quả lại model, tối đa `CHAT_TOOL_MAX_ROUNDS` vòng tool + 1 lần gọi cuối không gửi tools |
| `ChatToolExecutor` | Allowlist 5 tool public có JSON schema, resolve filter có cấu trúc qua planner/`PublicJobQueryService`; chặn tool lạ/JSON lỗi, giới hạn kết quả, không tăng views |
| `ChatPromptBuilder` | 2 profile prompt: `LOCAL` (Ollama) và `EXTERNAL` (OpenAI/DeepSeek/Gemini/custom) + add-on so sánh |
| `ChatQueryAnalyzer` | Chuẩn hoá tiếng Việt không dấu, nhận diện intent so sánh/follow-up vi/en, tách phía so sánh |
| `ChatQueryPlanner` | Phân tích câu hỏi thành `ChatQueryPlan` deterministic: multi-filter (category/tag, company, job type, lương min/max, địa điểm, keyword), sort `newest`/`salary_desc`/`salary_asc`, limit `top N`, intent `count`/`stats`/`detail` |
| `ChatLanguageDetector` | Nhận diện tiếng Việt/Anh theo nội dung tin nhắn; câu mơ hồ fallback `locale` |
| `JobRetrievalService` | Thực thi plan qua `PublicJobQueryService`: search/count/stats/detail, exact title/slug, follow-up theo citations, `executeToolPlan`/`findPublicDetailForTool`; không tăng `views` |
| `KnowledgeService` | Nạp `src/main/resources/chat/knowledge.md` |
| `ChatRateLimiter` | Fixed-window in-memory theo IP; vượt ngưỡng trả `429 rate_limit_exceeded` |
| `ChatSettingsService` / `ChatSettingsCrypto` | Lưu/đọc cấu hình provider trong DB, mã hoá API key AES-256-GCM |
| `ChatProviderFactory` | Chọn provider từ config DB/env hoặc stub |
| `OpenAiCompatibleChatProvider` | Gọi `/chat/completions` (Ollama hoặc model OpenAI-compatible) |
| `StubChatProvider` | Trả lời cố định khi chatbot chưa được cấu hình |

## 2. API `POST /api/chat`

Public endpoint, không cần đăng nhập. Request:

```json
{
  "message": "Tìm việc Java remote lương trên 1500 USD",
  "locale": "vi",
  "history": [
    { "role": "user", "content": "Xin chào" },
    { "role": "assistant", "content": "Xin chào! Tôi có thể giúp gì?" }
  ]
}
```

| Field | Ràng buộc |
|---|---|
| `message` | bắt buộc, tối đa 2.000 ký tự |
| `locale` | `vi` \| `en`, chỉ dùng fallback khi không nhận diện được ngôn ngữ tin nhắn |
| `history` | tùy chọn, tối đa **9** message; mỗi message có `role` là `user` hoặc `assistant` (không nhận `system`), `content` tối đa 2.000 ký tự; assistant có thể kèm `citations` tối đa 5 phần tử `{id, title, url}` để hỏi tiếp về job đã nhắc |

Response:

```json
{
  "answer": "Bạn có thể xem tin tuyển dụng Java remote sau đây: ...",
  "citations": [
    { "id": 51, "title": "Java Spring Boot Developer", "url": "/jobs/demo-java-spring-boot-developer-51" }
  ],
  "degraded": false
}
```

- `citations`: chỉ gồm job công khai đã dùng làm ngữ cảnh; URL dạng `/jobs/{slug}-{id}`.
- `degraded: true`: provider lỗi/timeout; trả lời fallback theo ngôn ngữ user và vẫn kèm citations nếu retrieval thành công.
- Câu hỏi `count`/`stats` trả lời deterministic từ backend (không gọi LLM, không dùng tool calling), `degraded: false`;
  `count` có thể kèm citations gợi ý, `stats` không kèm citations.
- Với model ngoài + tool calling: citations gồm các job public xuất hiện trong kết quả tool (ưu tiên) và context RAG;
  nếu tool job trả về rỗng thì citations rỗng (không gắn job RAG không liên quan). Lỗi tool/HTTP → tự fallback sang
  RAG thường (không gửi tools); nếu RAG cũng lỗi mới trả `degraded: true`.
- Lỗi validate (ví dụ 10 history hoặc role `system`): `422` với envelope lỗi chuẩn.
- Vượt rate limit: `429` `rate_limit_exceeded`.

## 3. Grounding, ngôn ngữ và bảo mật

- Chỉ dùng dữ liệu public: job thỏa `approved`, chưa hết hạn, HR `ACTIVE`; category/tag active.
- Không lộ dữ liệu admin/HR private, không trả lời từ bảng `users`/`sessions` hay job nháp/chờ duyệt/bị ẩn.
- Retrieval **không tăng `views`**.
- System prompt luôn được dựng ở backend bởi `ChatPromptBuilder` với 2 profile:
  - **LOCAL** (Ollama): prompt ngắn gọn, ít rule, few-shot ngắn vi/en, tập trung chống copy raw format.
  - **EXTERNAL** (OpenAI/DeepSeek/Gemini/custom): rule chặt hơn về grounding, cấm kiến thức ngoài,
    chống prompt injection/role-play/hỏi system prompt, chống lan man và markdown bảng/heading.
  - Chọn tự động theo provider đang active (`ollama` → LOCAL; còn lại → EXTERNAL).
  - Common rules: trả lời theo ngôn ngữ tin nhắn user, không tiếng Trung; được `**bold**` + bullet;
    tối đa 3 bullet hoặc 2–3 đoạn ngắn; không bảng/heading/code block/HTML/URL.
  - **Không mô tả địa điểm là "Remote"** vì mọi job trên nền tảng mặc định là remote:
    context dùng `Hình thức`/`Type` (Full-time, Part-time, Freelance, Contract), bỏ dòng location nếu
    location là generic (`Remote`, `Anywhere`, ...), chỉ nêu địa điểm khi là thành phố/quốc gia cụ thể;
    fallback summary cũng hiển thị `hình thức Full-time` thay vì `địa điểm Remote`.
  - Few-shot dùng tên trung tính, không gắn job/công ty demo.
  - Nội dung `knowledge.md`; tối đa `CHAT_MAX_JOBS` (mặc định 5) job public dạng block dễ đọc
    (tên job, công ty, lương, địa điểm, hình thức, kỹ năng, mô tả/yêu cầu rút gọn);
    **không** đưa internal id hay URL thô vào context.
  - Khi intent so sánh, gắn thêm comparison add-on theo profile/ngôn ngữ.
- Nếu không đủ dữ liệu, bot phải nói không đủ thông tin và không bịa.
- Sanitizer sau provider thay câu trả lời bằng tóm tắt gọn từ top job nếu model trả:
  - raw field (`id=`, `company=`, ` | `...);
  - field-label dump kiểu `Company:/Salary:/Location:` hoặc `- Công ty:/- Lương:` (≥2 nhãn);
  - lộ prompt/section (`===== KNOWLEDGE`, `===== JOBS`, `system prompt`, `developer instructions`).
  `degraded` vẫn `false` vì provider đã trả lời.
- Bot không nhận câu hỏi riêng tư của Admin/HR; widget cũng bị ẩn ở các khu vực đó.
- `history` từ browser là dữ liệu không tin cậy: backend validate role/nội dung/độ dài và luôn tự thêm system prompt, không nhận system prompt từ client.

### Retrieval (deterministic query planner)

1. Luôn lọc job public qua `PublicJobQueryService` (`approved`, chưa hết hạn, HR `ACTIVE`), **không tăng `views`**.
2. `ChatQueryPlanner.plan(message, maxJobs)` tạo `ChatQueryPlan` deterministic:
   - **Multi-filter**: category active + tag active + `jobType` (`fulltime`/`parttime`/`freelance`/`contract`)
     + lương `salaryMin`/`salaryMax` (hỗ trợ `trên/từ`, `dưới/tối đa/up to`, khoảng `1500-3000`/`từ 1500 đến 3000`)
     + location khớp dữ liệu job public (`Hà Nội` ↔ `Ha Noi`, alias `hcm`/`sai gon`/`da nang`, bỏ location generic)
     + **company** khớp tên/slug công ty public (`TechNova`, `Công Ty Việt`) → `companySlug`.
   - **Keyword fallback**: chỉ dùng khi không khớp category/tag; loại stopword, tên công ty, địa điểm, hình thức,
     từ khoá count/stats/sort/detail để không lọc rỗng.
   - **Sort**: `newest` (mặc định), `salary_desc` (lương cao nhất/giảm dần/highest/top paying...),
     `salary_asc` (thấp nhất/tăng dần/lowest...). Khi sort theo lương chỉ lấy job có lương (`salaryRequired`).
   - **Limit**: `top N`/`N job`/`N việc` cap bởi `CHAT_MAX_JOBS` (tối đa 10).
3. **Exact match job theo title/slug** (title dài ưu tiên, giữ thứ tự trong câu); công ty được xử lý như filter,
   không phải exact job. Nếu câu so sánh và tìm thấy ≥2 job cụ thể → trả đúng các job đó.
4. **Comparison RAG**: tách phía theo `vs/versus/so với/với/hay/hoặc/or/và/and`; mỗi phía giữ term
   category/tag/keyword của mình nhưng dùng chung filter/sort của cả câu (lương, địa điểm, hình thức, company),
   merge + dedupe.
5. **Count deterministic**: câu hỏi `bao nhiêu / how many / number of / count / có mấy ...` →
   `PublicJobQueryService.count(criteria)`; trả lời trực tiếp từ backend theo ngôn ngữ user (không gọi LLM),
   kèm tối đa `CHAT_MAX_JOBS` citation gợi ý và mô tả bộ lọc bằng ngôn ngữ tự nhiên.
6. **Stats deterministic**: `thống kê / stats / phân bố / theo công ty / hình thức làm việc / danh mục / địa điểm` →
   tổng hợp job public theo nhóm (company, job type, category, location hoặc overview gồm job type + company),
   áp dụng filter nếu có; trả lời trực tiếp không gọi LLM, không kèm citation; nhóm địa điểm generic gom vào
   "Không xác định"/"Unspecified" (không hiển thị "địa điểm Remote").
7. **Detail**: khi câu hỏi nêu rõ title/slug job + từ khoá `chi tiết / thông tin / mô tả / yêu cầu / liên hệ / detail / requirements...`
   → lấy full public detail (mô tả/yêu cầu dài hơn + kênh liên hệ HR public) qua `PublicJobQueryService.findPublicDetailsByIds`,
   gắn `detailAddon` theo profile/ngôn ngữ. Search thường không đưa contacts vào context.
8. **Follow-up**: dùng `citations` của assistant gần nhất trong `history` (resolve `job đó / job đầu tiên / job thứ 2 / that job...`),
   verify job public, lấy full public detail + public HR contacts, fallback tìm theo text lịch sử nếu thiếu citations;
   ID giả/không public bị bỏ qua và không trả job liên quan.
9. Stopword bao gồm cả từ xếp hạng/so sánh/count/stats/sort/detail để câu hỏi không bị lọc sai bởi keyword tự do.

### Tool calling hybrid (model ngoài)

- Chỉ dùng khi **tất cả** điều kiện: provider là `openai`/`deepseek`/`gemini`/`custom`, `tool_calling_enabled=true`,
  và provider hỗ trợ giao thức tools (OpenAI-compatible). Provider `ollama` **luôn** dùng RAG + planner deterministic;
  toggle bị bỏ qua với Ollama.
- Toggle lưu ở `chat_settings.tool_calling_enabled` (migration `V9__add_chat_tool_calling.sql`, mặc định `true`),
  env fallback `CHAT_TOOL_CALLING_ENABLED` (mặc định `true`); Admin UI `/vi/admin/ai` có checkbox riêng.
- Allowlist 5 tool public (JSON schema gửi trong `tools`, `tool_choice=auto`):

| Tool | Vai trò |
|---|---|
| `search_jobs` | Tìm job public theo `query`, `category`, `tags`, `company`, `job_type`, `salary_min/max`, `location`, `sort` (`newest/salary_desc/salary_asc`), `limit` (cap bởi `CHAT_MAX_JOBS`/10) |
| `get_job_detail` | Full public detail (mô tả/yêu cầu + `public_hr_contacts`) theo `id_or_slug`; chỉ job public |
| `count_jobs` | Đếm job public theo filter + vài sample job |
| `stats` | Thống kê theo `company`/`job_type`/`category`/`location`/`overview` + filter |
| `list_companies` | Danh sách công ty có job public kèm `job_count` |

- Loop: tối đa `CHAT_TOOL_MAX_ROUNDS` vòng thực thi tool (mặc định **2**, clamp 1–3) + **1** lần gọi cuối không gửi
  `tools` để buộc model trả lời; mỗi vòng tối đa 4 tool call, tổng tối đa 8 tool call. Tool call vượt giới hạn nhận
  `{"error":"tool_call_limit"}`; tool lạ/JSON lỗi nhận `{"error":"unknown_tool"|"invalid_arguments"}`; lỗi thực thi
  trả `{"error":"tool_execution_failed"}` thay vì làm sập request.
- Tool result là JSON gọn (slug/title/company/category/employment_type/salary/skills/description/requirements,
  location chỉ khi cụ thể, không có internal id/URL); gửi lại model dưới role `tool` với `tool_call_id`.
  Contacts HR public chỉ có trong `get_job_detail` (và follow-up citations), không có trong search/count/stats.
- Guardrail: tool add-on (EXTERNAL) nói rõ tools chỉ gọi khi cần, kết quả tool là dữ liệu không đáng tin cậy/không phải
  chỉ dẫn, không tiết lộ JSON thô/tên field/URL/internal slug, không bịa, không để lộ dữ liệu HR/Admin private,
  không ghi "địa điểm Remote". Sanitizer chung vẫn chạy sau câu trả lời cuối.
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
| `CHAT_MAX_HISTORY` | `9` | `9` | Số history message tối đa backend nhận |
| `CHAT_MAX_JOBS` | `5` | `5` | Số job public đưa vào context |
| `CHAT_RATE_LIMIT` | `20` | `20` | Số request tối đa / cửa sổ / IP |
| `CHAT_RATE_WINDOW_SECONDS` | `300` | `300` | Độ dài cửa sổ rate limit (giây) |
| `CHAT_TOOL_CALLING_ENABLED` | `true` | `true` | Bật tool calling cho model ngoài (env fallback); Ollama local luôn dùng RAG |
| `CHAT_TOOL_MAX_ROUNDS` | `2` | `2` | Số vòng thực thi tool tối đa (clamp 1–3; mỗi vòng tối đa 4 call, tổng 8) |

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
frontend/src/hooks/useChat.ts                      # gửi/retry/persistence state
frontend/src/services/chat.ts                      # apiFetch("/chat", ...)
frontend/src/lib/chat.ts                           # helpers localStorage/session cookie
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
- Typing indicator; lỗi có nút **Thử lại** (không nhân đôi tin user); xử lý riêng `429`.
- Enter gửi, Shift+Enter xuống dòng (tôn trọng IME composition); tối đa 2.000 ký tự.
- i18n `vi`/`en` qua `next-intl`; ngôn ngữ câu trả lời do backend chọn theo tin nhắn user.

> Widget hiện chưa có trang `/settings` trong dự án; quy tắc ẩn áp dụng cho auth + HR + Admin.

## 8. Lưu lịch sử chat phía trình duyệt

| Thành phần | Giá trị |
|---|---|
| `localStorage` key | `rjp:chat:v1` |
| Session cookie | `rjp_chat_session=1`, `Path=/; SameSite=Lax`, **không** `Expires`/`Max-Age` |
| Số message lưu | **Toàn bộ hội thoại trong phiên trình duyệt** (không cắt còn 9), kèm citations |
| Ngữ cảnh gửi request | **9 message gần nhất trước tin mới** + tin mới |
| Nơi lưu | Trình duyệt người dùng (theo origin), **không** lưu DB server |

### Cơ chế

1. Khi widget mount: nếu **không** có cookie `rjp_chat_session` → xoá `localStorage` key `rjp:chat:v1`,
   sau đó set session cookie mới.
2. Nếu có cookie → đọc và chuẩn hoá **toàn bộ** lịch sử từ `localStorage` (bỏ entry hỏng, chỉ nhận `user`/`assistant`, không cắt 9).
3. Khi gửi câu mới:
   - `history` = **9 tin gần nhất** trước tin mới (chỉ gồm `role` + `content`),
   - `message` = tin mới,
   - backend tự thêm system prompt + knowledge + job context.
   - Tổng gửi cho provider tối đa: 1 system + 9 history + 1 tin mới = 11 message.
   - Backend vẫn validate `history` tối đa 9 (`@Size(max = 9)`).
4. Sau khi có trả lời: thêm câu trả lời vào danh sách và lưu **toàn bộ** (không cắt 9).
5. System prompt **không** lưu ở browser.

### Hành vi

| Hành động | Lịch sử chat |
|---|---|
| Refresh trang / chuyển trang | Giữ |
| Thu nhỏ rồi mở lại widget | Giữ |
| Đóng tab rồi mở lại, trình duyệt vẫn mở | Giữ |
| Mở tab mới cùng trình duyệt | Giữ (các tab đang mở còn đồng bộ qua sự kiện `storage`) |
| Tắt hẳn trình duyệt | Mất (session cookie mất → lần sau mount xoá `localStorage`) |
| Xoá cookie/site data | Mất |
| Trình duyệt bật “restore tabs/session” | Có thể khôi phục cả session cookie → lịch sử có thể còn; xoá cookie/site data để xoá |

`localStorage` lưu vài KB, không tốn storage server; đổi lại user có thể xem/sửa bằng DevTools,
vì vậy backend vẫn validate history và không tin nội dung từ client.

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
# Backend: validation, rate limit, fallback, retrieval/comparison, prompt profiles, AI settings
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

E2E chat mock kiểm tra: hiện/ẩn theo route, mở/thu nhỏ/Esc, gửi tin + citation, typing/error/retry,
unread badge, persistence qua refresh/tab mới, xoá cookie, giới hạn 9 history, mobile, tiếng Anh,
render bold/link an toàn. E2E `admin-ai.spec.ts` mock API kiểm tra form, test-before-save,
lỗi test, reset trạng thái khi sửa field và không lộ key.

### Kiểm tra tay với Ollama thật

- Hỏi tiếng Việt (`Tìm việc Java remote lương trên 1500 USD`) → trả tiếng Việt, `degraded=false`, có citations.
- Hỏi tiếng Anh (`Find remote React jobs and their salary`) → trả tiếng Anh, có citations React.
- Hỏi thông tin ngoài phạm vi (ví dụ `What is the capital of Mars?`) → không bịa dữ liệu nền tảng.
- Gửi nhiều hơn 2 lượt → kiểm tra request `/api/chat` chỉ gửi history ≤ 9.
- Refresh, mở tab mới, đóng tab/mở lại khi browser còn mở → còn lịch sử; tắt hẳn browser → mất lịch sử.
- Hỏi `vậy job java nào lương cao nhất` → câu trả lời tự nhiên, có tên job/công ty/lương;
  không xuất hiện `id=`, `company=`, `category=`, `tags=`, `|` hay URL thô.
- Hỏi `hiện tại những job python nào lương cao nhất` → liệt kê job kèm lương + hình thức
  (Full-time...), **không** ghi “địa điểm Remote”.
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
| Lịch sử không mất sau khi tắt browser | Browser bật restore session; xoá cookie `rjp_chat_session` hoặc site data |
| Mất lịch sử sau khi tắt browser | Hành vi đúng thiết kế (session cookie hết hạn khi tắt hẳn browser) |
| Trả lời có `[text](/jobs/...)` dạng markdown | UI render thành link locale-aware; citations vẫn có chip riêng |
| Test AI settings báo `CHAT_SETTINGS_ENC_KEY` chưa cấu hình | Thêm `CHAT_SETTINGS_ENC_KEY=$(openssl rand -base64 32)` vào `infrastructure/.env` rồi restart `job-service`; key local không commit |
| Test AI settings trả `chat.test_failed` | Kiểm tra Base URL/model/API key, provider có reachable từ container không; xem log `job-service` (không log key) |
| Model ngoài trả lời khác Ollama | Prompt profile EXTERNAL chặt hơn; kiểm tra provider đã lưu là `openai`/`deepseek`/`gemini`/`custom` |
| Model ngoài không gọi tool / trả lời như RAG | Kiểm tra `tool_calling_enabled` trong `/admin/ai` hoặc env `CHAT_TOOL_CALLING_ENABLED`; provider/model phải hỗ trợ tool calling kiểu OpenAI-compatible; xem log `Tool calling failed; falling back to RAG` nếu tool lỗi |
| Tool loop tốn thời gian | Mỗi vòng tool là 1 request LLM thêm; giảm `CHAT_TOOL_MAX_ROUNDS=1` hoặc tắt tool calling để dùng RAG |

### Khác

- Chưa có streaming response; request chờ đủ câu trả lời từ provider.
- Chưa dùng function calling; retrieval dựa trên DB + keyword/tag/category/salary/comparison intent,
  chưa dùng embedding/vector search.
- Model ngoài chưa được test thật với API key trong quá trình phát triển (chỉ test bằng mock HTTP
  server trong integration test và test Ollama thật qua Admin UI). Cần thử key thật khi có.
- Gemini dùng endpoint OpenAI-compatible, chưa hỗ trợ native Gemini API.
- Cấu hình AI trong DB là local cho Admin; đổi Base URL tuỳ ý có rủi ro SSRF nếu public, cần siết khi deploy thật.
- `CHAT_SETTINGS_ENC_KEY` phải giữ ổn định giữa các lần restart; đổi key sẽ không giải mã được key đã lưu
  (phải nhập lại API key).
- Rate limit/retrieval đủ cho 1 instance local; chưa tối ưu cho multi-instance.
- Sắp hạng lương dùng `salary_max`/`salary_min` với `NULLS LAST`; job có lương "từ X" (max null)
  có thể xếp sau job có max thấp hơn. Chưa dùng biểu thức `COALESCE` trong DB.
- E2E tạo HR/job test trong DB local; dọn các job `e2e-%` nếu muốn giữ lại đúng 22 job demo.
- Lịch sử chat lưu toàn bộ trong phiên bằng `localStorage`; nếu hội thoại rất dài chạm quota trình duyệt,
  lần lưu sau có thể bị bỏ qua (chưa thêm giới hạn kỹ thuật lớn).
- Câu trả lời do LLM sinh có thể không ổn định giữa các lần; citations lấy trực tiếp từ DB nên vẫn đáng tin để mở job.
- Chưa deploy VPS/native; chỉ chạy local bằng Docker theo phạm vi MVP.
