# Frontend

Next.js 16 (App Router) + React 19 + TypeScript + Tailwind CSS 4.

Slice hiện tại: **public** — danh sách việc làm có bộ lọc/phân trang và trang chi tiết.

## Chạy local

```bash
cd frontend
cp .env.example .env.local     # nếu cần đổi URL service
npm install
npm run dev                    # http://localhost:3000
```

Cần `job-service` chạy ở `http://localhost:8080` (và `auth-service` ở `:8081` cho các slice sau).

```bash
cd ../infrastructure && docker compose up -d
```

## Kiến trúc gọi API

```text
Browser ──► Next server (SSR fetch: API_INTERNAL_URL) ──► job-service
Browser ──► /api/... (rewrite) ────────────────────────► job-service
Browser ──► /api/auth/... (rewrite) ───────────────────► auth-service
```

- Server components fetch trực tiếp qua `API_INTERNAL_URL`.
- Trình duyệt dùng đường dẫn tương đối `/api/...`; `next.config.ts` rewrite sang service.
  Nhờ vậy cookie HttpOnly hoạt động same-origin, không cần CORS, và CSRF origin check của backend
  thấy `http://localhost:3000` (nằm trong `ALLOWED_ORIGINS`).
- Đổi backend URL: sửa `.env.local`.

## Cấu trúc

```text
src/
├── app/
│   ├── layout.tsx           # shell + metadata
│   ├── page.tsx             # danh sách + filter + phân trang
│   ├── jobs/[id]/page.tsx   # chi tiết + metadata SEO
│   └── globals.css
├── components/              # JobCard, FilterBar, Pagination
├── lib/                     # api client, format
└── types/                   # type khớp contract backend
```

## Scripts

| Lệnh | Việc |
|---|---|
| `npm run dev` | dev server (Turbopack) |
| `npm run build` | build production + type check |
| `npm run start` | chạy bản build |
| `npm run lint` | ESLint (chưa cấu hình — thêm khi port đủ screen) |

## Slice tiếp theo

- Auth: login/register/Google, trang `/hr`, `/admin`.
- TanStack Query + React Hook Form + Zod (đã có trong dự án Python, thêm khi cần form).
- i18n `next-intl`, SEO JSON-LD, slug URL (`/jobs/{slug}-{id}`).
