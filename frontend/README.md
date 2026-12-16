# Frontend

Next.js 16 (App Router) + React 19 + TypeScript + Tailwind CSS 4.

Slice hiện tại:
- **Public** — danh sách việc làm (bộ lọc, phân trang) + chi tiết.
- **Auth** — đăng nhập, đăng ký HR, đăng xuất, Google entry.
- **HR** — dashboard + thống kê, danh sách tin và thao tác, tạo/sửa tin.
- **Admin** — duyệt/khoá HR, kiểm duyệt tin (duyệt/từ chối/ẩn/hiện/xoá), quản lý category/tag.
- **Chatbot** — widget nổi kiểu Messenger (ẩn ở auth/HR/Admin), gọi `/api/chat`, lưu tối đa 9 tin phía browser.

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
├── components/              # JobCard, FilterBar, Pagination, chat/ChatWidget...
├── lib/                     # api client, format, chat persistence
└── types/                   # type khớp contract backend
```

## Scripts

| Lệnh | Việc |
|---|---|
| `npm run dev` | dev server (Turbopack) |
| `npm run build` | build production + type check |
| `npm run start` | chạy bản build |
| `npm run lint` | ESLint (chưa cấu hình — thêm khi port đủ screen) |
| `npm test` | Vitest unit tests (logic thuần) |
| `npm run test:e2e` | Playwright UI e2e (cần stack + `E2E_ADMIN_*`) |

## Routes

Tất cả route có prefix locale: `/vi/...` (mặc định) và `/en/...`; `/` redirect 307 → `/vi`.

| Route | Mô tả |
|---|---|
| `/` | danh sách job public |
| `/[locale]/jobs` | danh sách/tìm kiếm việc làm |
| `/[locale]/jobs/[slug]-[id]` | chi tiết job (URL cũ `/jobs/[id]` vẫn chạy) |
| `/[locale]/category/[slug]` | danh sách job theo category (CollectionPage JSON-LD) |
| `/[locale]/tag/[slug]` | danh sách job theo tag (CollectionPage JSON-LD) |
| `/[locale]/login`, `/[locale]/register` | đăng nhập / đăng ký HR |
| `/[locale]/hr` | dashboard HR: thống kê + danh sách tin |
| `/[locale]/hr/jobs/new` | tạo tin (nháp) |
| `/[locale]/hr/jobs/[id]/edit` | sửa tin |
| `/[locale]/hr/profile` | hồ sơ HR + kênh liên hệ |
| `/[locale]/admin` | dashboard quản trị |
| `/[locale]/admin/hr` | duyệt/khoá HR |
| `/[locale]/admin/jobs` | kiểm duyệt tin |
| `/[locale]/admin/pending` | redirect hàng đợi duyệt |
| `/[locale]/admin/catalog` | quản lý category/tag |

## Ghi chú SSR

- Server component gọi trực tiếp service bằng `API_INTERNAL_URL` (job) và `AUTH_INTERNAL_URL` (auth),
  chuyển tiếp cookie đọc từ `next/headers`.
- Trình duyệt dùng `/api/...` qua rewrite; `next.config.ts` route `/api/auth/**` và
  `/api/admin/users/**` và `/api/hr/profile` sang auth-service, còn lại sang job-service.

## SEO

- URL chuẩn `/jobs/{slug}-{id}`; `/jobs/{id}` vẫn resolve và hiện gợi ý URL chuẩn.
- `metadataBase`, canonical, OpenGraph, Twitter lấy từ `SITE_URL`.
- JSON-LD: `WebSite` (layout), `ItemList` (trang chủ), `JobPosting` + `BreadcrumbList` (chi tiết).
- `/sitemap.xml` sinh từ API (revalidate 1h); `/robots.txt` chặn khu vực HR/Admin/API.

## UI e2e

```bash
cd frontend
set -a && . ../infrastructure/.env && set +a
E2E_ADMIN_EMAIL="$ADMIN_EMAIL" E2E_ADMIN_PASSWORD="$ADMIN_PASSWORD" npm run test:e2e
```

Chi tiết: `docs/TESTING.md` mục 12.

## Slice tiếp theo

- OpenAPI/Swagger nội bộ.
- TanStack Query + React Hook Form + Zod khi form/cache phức tạp hơn.

## Docker (production)

`Dockerfile` dùng Next standalone output (2 stage, image ~333 MB):

```bash
docker build -t rjp-frontend .
docker run --rm -p 3100:3000 \
  -e API_INTERNAL_URL=http://job-service:8080 \
  -e AUTH_INTERNAL_URL=http://auth-service:8081 rjp-frontend
```

Trong `docker-compose.prod.yml`, frontend chạy sau Nginx tại `/` và gọi 2 service qua mạng nội bộ.
