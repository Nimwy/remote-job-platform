# Frontend — Remote IT Job (dùng cho chatbot local)

Frontend được lấy từ giao diện gốc của dự án `remote-it-job` (repo gốc giữ nguyên):
Next.js 16 (App Router, SSR) + React 19 + TypeScript + Tailwind CSS 4 + next-intl (vi/en)
+ TanStack Query + React Hook Form + Zod.

Trong dự án này frontend chạy **local** cùng backend Java (`auth-service` + `job-service`),
không deploy VPS.

## Chạy local

### 1. Backend Java + DB + Ollama

```bash
cd ../infrastructure
docker compose up -d db auth-service job-service
```

Seed 20 job demo (idempotent):

```bash
cd ..
./scripts/seed-demo-jobs.sh
```

Ollama chạy trên Windows theo cấu hình `CHAT_*` trong `infrastructure/.env`
(xem `docs/CHATBOT.md`).

### 2. Frontend

```bash
cd frontend
cp .env.example .env.local    # nếu cần đổi URL service
npm ci
npm run dev                   # http://localhost:3000/vi
```

Build production local:

```bash
npm run build
npm run start
```

## Cấu hình API

`next.config.ts` rewrite `/api/...` sang 2 service Java:

```text
/api/auth/**          → AUTH_API_URL (mặc định http://localhost:8081)
/api/admin/users/**   → AUTH_API_URL
/api/hr/profile       → AUTH_API_URL
/api/** còn lại       → JOB_API_URL  (mặc định http://localhost:8080, gồm /api/chat)
```

`src/lib/server.ts` dùng `JOB_API_URL` cho SSR các trang job public.
Biến môi trường: `JOB_API_URL`, `AUTH_API_URL`, `SITE_URL` (xem `.env.example`).
Giá trị rewrite bị cố định lúc `next build`; đổi URL thì build lại.

## Test

```bash
npm test              # Vitest unit/component tests
npm run build         # Next build + TypeScript

# Playwright e2e (cần backend Java + frontend đã build/start, Admin seed trong .env)
set -a && . ../infrastructure/.env && set +a
E2E_ADMIN_EMAIL="$ADMIN_EMAIL" E2E_ADMIN_PASSWORD="$ADMIN_PASSWORD" \
  npx playwright install chromium   # lần đầu
E2E_ADMIN_EMAIL="$ADMIN_EMAIL" E2E_ADMIN_PASSWORD="$ADMIN_PASSWORD" \
  npx playwright test
```

Local có thể trỏ tới Chromium có sẵn bằng `E2E_CHROMIUM_EXECUTABLE_PATH` để không tải thêm browser.
Đặt `E2E_BASE_URL` nếu test môi trường khác (khi đó Playwright không tự start `npm run start`).

## Cấu trúc chính

```text
src/
├── app/[locale]/...        # public, login/register, HR, Admin
├── components/             # NavBar, JobCard, JobForm, admin/*, hr/*, ui/*
├── hooks/                  # useAuth, useHr, useAdmin (TanStack Query)
├── services/               # jobs, auth, hr, admin, chat, chatSettings
├── hooks/                  # useAuth, useHr, useAdmin, useChat
├── components/chat/        # ChatWidget, ChatLauncher, ChatPanel, ChatMessage
├── components/admin/       # AdminAiSettings...
├── lib/                    # api client, server fetch, errors, chat/aiSettings helpers
├── i18n/                   # next-intl routing/navigation
└── types/                  # types khớp contract backend
e2e/                        # Playwright specs (public/auth/hr/admin/chat) + helpers
messages/                   # vi.json, en.json
```

## Chat widget

- Nút nổi kiểu Messenger, theme teal của `remote-it-job`; ẩn ở login/register/hr/admin.
- `src/services/chat.ts` gọi `POST /api/chat` → `job-service`; toàn bộ hội thoại trong phiên lưu
  `localStorage` (`rjp:chat:v1`) + session cookie `rjp_chat_session`; khi gửi chỉ lấy 9 tin gần nhất + tin mới.
- Citations là chip link locale-aware; assistant render `**bold**`, bullet và link nội bộ an toàn.
- E2E `e2e/chat.spec.ts` mock `/api/chat` (8 test); chạy trong full suite `npx playwright test`.

## Admin AI settings

- Trang `/vi/admin/ai` (link **Cài đặt AI** trong sidebar Admin) cho phép chọn provider
  Ollama local / OpenAI / DeepSeek / Gemini (OpenAI-compatible) / Custom.
- Form Base URL, Model, API key (`type=password`, placeholder masked key đã lưu) và toggle bật chatbot.
- **Bắt buộc Kiểm tra kết nối thành công mới enable Lưu cấu hình**; sửa field sẽ reset trạng thái test.
  Backend vẫn test lại trước khi ghi DB; API key không bao giờ được trả raw hay đổ vào DOM.
- Nút **Khôi phục cấu hình .env** xoá cấu hình DB để quay lại fallback env/stub.
- Service `src/services/chatSettings.ts`; helper preset/signature `src/lib/aiSettings.ts`;
  component `src/components/admin/AdminAiSettings.tsx`; test `e2e/admin-ai.spec.ts`,
  `src/lib/aiSettings.test.ts`.
- Lưu ý: `api_key` chỉ gửi lên server khi test/lưu và input bị xoá sau khi lưu; server lưu mã hoá
  bằng `CHAT_SETTINGS_ENC_KEY` (không nằm trong frontend).

Tài liệu chatbot local: [`../docs/CHATBOT.md`](../docs/CHATBOT.md).
