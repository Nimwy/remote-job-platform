# Frontend

Next.js 16 (App Router) + React 19 + TypeScript + Tailwind CSS 4.

Slice hiện tại:
- **Public** — danh sách việc làm (bộ lọc, phân trang) + chi tiết.
- **Auth** — đăng nhập, đăng ký HR, đăng xuất, Google entry.
- **HR** — dashboard + thống kê, danh sách tin và thao tác, tạo/sửa tin.
- **Admin** — duyệt/khoá HR, kiểm duyệt tin (duyệt/từ chối/ẩn/hiện/xoá), quản lý category/tag.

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
| `npm run test:e2e` | Playwright UI e2e (cần stack + `E2E_ADMIN_*`) |

## Routes

| Route | Mô tả |
|---|---|
| `/` | danh sách job public |
| `/jobs/[slug]-[id]` | chi tiết job (URL cũ `/jobs/[id]` vẫn chạy) |
| `/login`, `/register` | đăng nhập / đăng ký HR |
| `/hr` | dashboard HR: thống kê + danh sách tin |
| `/hr/jobs/new` | tạo tin (nháp) |
| `/hr/jobs/[id]/edit` | sửa tin |
| `/admin` | dashboard quản trị |
| `/admin/hr` | duyệt/khoá HR |
| `/admin/jobs` | kiểm duyệt tin |
| `/admin/catalog` | quản lý category/tag |

## Ghi chú SSR

- Server component gọi trực tiếp service bằng `API_INTERNAL_URL` (job) và `AUTH_INTERNAL_URL` (auth),
  chuyển tiếp cookie đọc từ `next/headers`.
- Trình duyệt dùng `/api/...` qua rewrite; `next.config.ts` route `/api/auth/**` và
  `/api/admin/users/**` sang auth-service, còn lại sang job-service.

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

- Playwright e2e cho luồng chính (login → tạo tin → duyệt → public → khoá HR).
- i18n `next-intl` (cần locale routing `/[locale]`).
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
