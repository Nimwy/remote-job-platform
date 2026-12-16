# Chatbot

Chatbot tư vấn việc làm remote cho Remote Job Platform, chạy **local bằng Docker**:

- Backend chat nằm trong `job-service` (không thêm service/container JVM mới).
- Frontend là bản giao diện gốc của dự án `remote-it-job` (Next.js 16 + React 19 + Tailwind 4
  + TanStack Query + next-intl), bao gồm ChatWidget nổi kiểu Messenger.
- Backend gồm `auth-service :8081` + `job-service :8080`; Next rewrite `/api/**` tới đúng service.
- LLM chạy trên **Ollama Windows** qua API OpenAI-compatible.
- Lịch sử chat lưu **phía trình duyệt người dùng**, không lưu DB server.

> Phạm vi hiện tại là MVP local. **Không deploy VPS/native** trong giai đoạn này; nhánh
> `deploy/docker` giữ trạng thái Docker gốc, công việc chatbot nằm trên nhánh `feature/chatbot`.

## 1. Kiến trúc

```text
Browser (ChatWidget trong frontend gốc remote-it-job)
   │  POST /api/chat (same-origin)
   ▼
Next.js :3000
   ├─ /api/auth/**, /api/admin/users/**, /api/hr/profile → auth-service :8081
   └─ /api/** còn lại (gồm /api/chat)                   → job-service :8080
                                          │
                                          ├─ ChatRateLimiter (in-memory, 20 req / 5 phút / IP)
                                          ├─ ChatLanguageDetector (vi/en theo tin nhắn user)
                                          ├─ JobRetrievalService (DB public jobs, sort theo intent)
                                          ├─ KnowledgeService (chat/knowledge.md)
                                          └─ ChatService → ChatProvider
                                               ├─ CHAT_ENABLED=true  → OpenAiCompatibleChatProvider
                                               │                         → Ollama Windows :11434/v1
                                               └─ CHAT_ENABLED=false → StubChatProvider
```

Thành phần backend trong
`services/job-service/src/main/java/com/remotejobplatform/jobservice/chat/`:

| Thành phần | Vai trò |
|---|---|
| `ChatController` | `POST /api/chat`, lấy client IP cho rate limiter |
| `ChatService` | Dựng system prompt + history, format job context tự nhiên, guard output thô, trả citations/fallback |
| `ChatLanguageDetector` | Nhận diện tiếng Việt/Anh theo nội dung tin nhắn; câu mơ hồ fallback `locale` |
| `JobRetrievalService` | Truy vấn job công khai theo category/tag/loại hình/lương/keyword |
| `KnowledgeService` | Nạp `src/main/resources/chat/knowledge.md` |
| `ChatRateLimiter` | Fixed-window in-memory theo IP; vượt ngưỡng trả `429 rate_limit_exceeded` |
| `OpenAiCompatibleChatProvider` | Gọi `/chat/completions` của Ollama, bật khi `CHAT_ENABLED=true` |
| `StubChatProvider` | Trả lời cố định khi `CHAT_ENABLED=false` |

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
| `history` | tùy chọn, tối đa **9** message; mỗi message có `role` là `user` hoặc `assistant` (không nhận `system`) và `content` tối đa 2.000 ký tự |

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
- Lỗi validate (ví dụ 10 history hoặc role `system`): `422` với envelope lỗi chuẩn.
- Vượt rate limit: `429` `rate_limit_exceeded`.

## 3. Grounding, ngôn ngữ và bảo mật

- Chỉ dùng dữ liệu public: job thỏa `approved`, chưa hết hạn, HR `ACTIVE`; category/tag active.
- Không lộ dữ liệu admin/HR private, không trả lời từ bảng `users`/`sessions` hay job nháp/chờ duyệt/bị ẩn.
- Retrieval **không tăng `views`**.
- System prompt luôn được dựng ở backend, gồm:
  - quy tắc trả lời đúng ngôn ngữ của tin nhắn user (không chỉ theo locale UI), cấm trả lời tiếng Trung;
  - nội dung `knowledge.md`;
  - tối đa `CHAT_MAX_JOBS` (mặc định 5) job public liên quan, trình bày dạng block dễ đọc
    (tên job, công ty, lương, địa điểm, hình thức, kỹ năng, mô tả/yêu cầu rút gọn);
    **không** đưa internal id hay URL thô vào context;
  - ví dụ few-shot (vi/en) về câu trả lời tự nhiên, ngắn gọn.
- Nếu không đủ dữ liệu, bot phải nói không đủ thông tin và không bịa.
- Nếu model vẫn trả dạng field thô (`id=`, `company=`, ` | `...), backend thay bằng câu tóm tắt
  gọn từ top job (không gọi lại LLM); `degraded` vẫn `false` vì provider đã trả lời.
- Bot không nhận câu hỏi riêng tư của Admin/HR; widget cũng bị ẩn ở các khu vực đó.
- `history` từ browser là dữ liệu không tin cậy: backend validate role/nội dung/độ dài và luôn tự thêm system prompt, không nhận system prompt từ client.

### Retrieval

1. Luôn lọc job public (`JobSpecifications.publiclyVisible`).
2. Khớp category active và/hoặc tag active theo tên/slug.
3. Nếu **không** khớp category/tag: tìm thêm bằng keyword tự do trong title/description (bỏ stopword).
   Nếu đã khớp tag/category thì không lọc thêm keyword tự do để tránh từ đệm trong câu hỏi làm rỗng kết quả.
4. Áp filter loại hình (`fulltime`/`parttime`/`freelance`/`contract`) và lương tối thiểu nếu câu hỏi có số tiền.
5. Nhận diện ý định xếp hạng lương:
   - “lương cao nhất / highest / top paying” → chỉ lấy job có lương, sort `salary_max` giảm dần (null cuối);
   - “lương thấp nhất / lowest / minimum” → sort lương tăng dần (null cuối).
   Job phù hợp nhất vì thế luôn đứng đầu context.
6. Các câu hỏi khác sắp theo `created_at` giảm dần; giới hạn `CHAT_MAX_JOBS`.
7. Bỏ stopword cho cả từ xếp hạng (`cao`, `nhất`, `nào`, `vậy`, `highest`, `top`, ...) để câu hỏi
   không bị lọc sai bởi keyword tự do.

Knowledge bổ sung: `services/job-service/src/main/resources/chat/knowledge.md`
(quy trình đăng tin, trạng thái HR, tìm kiếm, liên hệ HR, giới hạn trả lời). Sửa file này rồi rebuild `job-service`.

## 4. Cấu hình

Biến môi trường trong `infrastructure/.env` (local, không commit) và `.env.example`:

| Biến | Mặc định trong code | Local Docker | Ý nghĩa |
|---|---|---|---|
| `CHAT_ENABLED` | `false` | `true` | Bật provider gọi Ollama; `false` dùng stub |
| `CHAT_BASE_URL` | `http://localhost:11434/v1` | `http://172.25.240.1:11434/v1` | Base URL OpenAI-compatible của Ollama Windows |
| `CHAT_API_KEY` | rỗng | `ollama` | Ollama bỏ qua giá trị, cần có để client gửi Bearer |
| `CHAT_MODEL` | `qwen2.5:3b` | `qwen2.5:3b` | Model Ollama |
| `CHAT_TIMEOUT_MS` | `60000` | `60000` | Timeout gọi LLM |
| `CHAT_MAX_HISTORY` | `9` | `9` | Số history message tối đa backend nhận |
| `CHAT_MAX_JOBS` | `5` | `5` | Số job public đưa vào context |
| `CHAT_RATE_LIMIT` | `20` | `20` | Số request tối đa / cửa sổ / IP |
| `CHAT_RATE_WINDOW_SECONDS` | `300` | `300` | Độ dài cửa sổ rate limit (giây) |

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
| Số message lưu | tối đa **9** message gần nhất (`user` + `assistant`, kèm citations) |
| Nơi lưu | Trình duyệt người dùng (theo origin), **không** lưu DB server |

### Cơ chế

1. Khi widget mount: nếu **không** có cookie `rjp_chat_session` → xoá `localStorage` key `rjp:chat:v1`,
   sau đó set session cookie mới.
2. Nếu có cookie → đọc và chuẩn hoá lịch sử từ `localStorage` (bỏ entry hỏng, chỉ nhận `user`/`assistant`, cắt còn 9 tin cuối).
3. Khi gửi câu mới:
   - `history` = tối đa 9 tin đã lưu (chỉ gồm `role` + `content`),
   - `message` = tin mới,
   - backend tự thêm system prompt + knowledge + job context.
   - Tổng gửi cho Ollama tối đa: 1 system + 9 history + 1 tin mới = 11 message.
4. Sau khi có trả lời: thêm câu trả lời vào danh sách, lưu và cắt còn 9 message cuối.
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

## 9. Chạy local và kiểm tra

### Backend + Ollama

1. Bật Ollama Windows với `OLLAMA_HOST=0.0.0.0:11434`, kiểm tra listener/firewall ở mục 5–6.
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
# Backend: validation, rate limit, fallback, retrieval, salary ranking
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
unread badge, persistence qua refresh/tab mới, xoá cookie, giới hạn 9 history, mobile, tiếng Anh.

### Kiểm tra tay với Ollama thật

- Hỏi tiếng Việt (`Tìm việc Java remote lương trên 1500 USD`) → trả tiếng Việt, `degraded=false`, có citations.
- Hỏi tiếng Anh (`Find remote React jobs and their salary`) → trả tiếng Anh, có citations React.
- Hỏi thông tin ngoài phạm vi (ví dụ `What is the capital of Mars?`) → không bịa dữ liệu nền tảng.
- Gửi nhiều hơn 2 lượt → kiểm tra request `/api/chat` chỉ gửi history ≤ 9.
- Refresh, mở tab mới, đóng tab/mở lại khi browser còn mở → còn lịch sử; tắt hẳn browser → mất lịch sử.
- Hỏi `vậy job java nào lương cao nhất` → câu trả lời tự nhiên, có tên job/công ty/lương;
  không xuất hiện `id=`, `company=`, `category=`, `tags=`, `|` hay URL thô.

## 10. Giới hạn và xử lý sự cố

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

### Khác

- Chưa có streaming response; request chờ đủ câu trả lời từ Ollama.
- Retrieval dựa trên DB + keyword/tag/category/salary, chưa dùng embedding/vector search.
- Rate limit/retrieval đủ cho 1 instance local; chưa tối ưu cho multi-instance.
- Sắp hạng lương dùng `salary_max`/`salary_min` với `NULLS LAST`; job có lương "từ X" (max null)
  có thể xếp sau job có max thấp hơn. Chưa dùng biểu thức `COALESCE` trong DB.
- E2E tạo HR/job test trong DB local; dọn các job `e2e-%` nếu muốn giữ lại đúng 22 job demo.
- Câu trả lời do LLM sinh có thể không ổn định giữa các lần; citations lấy trực tiếp từ DB nên vẫn đáng tin để mở job.
- Chưa deploy VPS/native; chỉ chạy local bằng Docker theo phạm vi MVP.
