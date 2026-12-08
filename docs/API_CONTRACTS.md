# API Contracts

## 1. Phạm vi

Đã triển khai:

- `GET /api/jobs` — danh sách job public, filter + phân trang.
- `GET /api/jobs/{id}` — chi tiết job public, contacts HR, view counting.
- `GET /api/categories` — danh mục active.
- `GET /api/tags` — tag active.

Chưa triển khai:

- Auth Service
- HR/Admin APIs
- `hr_profiles` sync/outbox

## 2. Quy ước chung

- Base path: `/api`
- JSON UTF-8.
- Field name dùng `snake_case` (cấu hình `spring.jackson.property-naming-strategy=SNAKE_CASE`).
- Thời gian dạng ISO-8601 (ví dụ `2026-12-02T10:00:00Z`).
- Envelope lỗi:

```json
{
  "error": {
    "code": "validation_error",
    "message": "Dữ liệu không hợp lệ",
    "details": [
      { "field": "page", "reason": "must be greater than or equal to 1" }
    ]
  }
}
```

- Envelope phân trang:

```json
{
  "items": [],
  "page": 1,
  "page_size": 20,
  "total": 0,
  "total_pages": 0
}
```

## 3. GET /api/jobs

Danh sách job public.

### Query params

| Param | Kiểu | Mặc định | Ghi chú |
|---|---|---|---|
| `q` | string | null | Tìm trong `title`/`description`, case-insensitive |
| `category` | string | null | Slug category, khớp chính xác |
| `tags` | string | null | Danh sách slug tag, phân tách bằng dấu phẩy; nhiều tag là OR |
| `job_type` | string | null | `fulltime`, `parttime`, `freelance`, `contract`; giá trị lạ trả danh sách rỗng |
| `salary_min` | decimal | null | Logic Python: `salary_max >= X` hoặc (`salary_max IS NULL` và `salary_min >= X`) |
| `salary_max` | decimal | null | `salary_min <= X` |
| `location` | string | null | Khớp một phần, case-insensitive |
| `timezone` | string | null | Khớp chính xác |
| `page` | int | 1 | Phải `>= 1` |
| `page_size` | int | 20 | Phải trong `1..100` |

### Điều kiện public

Chỉ trả job thỏa **tất cả**:

1. `jobs.status = 'approved'`
2. `jobs.expires_at IS NULL OR jobs.expires_at > now()`
3. `hr_profiles.account_status = 'ACTIVE'`

Ghi chú: điều kiện `ACTIVE` strict hơn Python (`!= blocked`). Quyết định này cần được ghi vào `docs/DECISIONS.md` trước khi triển khai sync/outbox.

### Sort

Cố định:

```text
created_at DESC, id DESC
```

### Response 200

```json
{
  "items": [
    {
      "id": 1,
      "title": "React Developer",
      "slug": "react-developer",
      "company_name": "Corp",
      "category": { "id": 1, "name": "Frontend", "slug": "frontend" },
      "job_type": "fulltime",
      "location": "Vietnam",
      "timezone": "UTC+7",
      "salary_min": 1000.00,
      "salary_max": 2000.00,
      "currency": "USD",
      "tags": ["React"],
      "tag_slugs": ["react"],
      "created_at": "2026-12-02T10:00:00Z"
    }
  ],
  "page": 1,
  "page_size": 20,
  "total": 1,
  "total_pages": 1
}
```

### Lỗi

| Status | Code | Khi nào |
|---|---|---|
| 422 | `validation_error` | `page < 1`, `page_size` ngoài `1..100`, hoặc param số không parse được |
| 404 | `http_404` | Không có route |
| 500 | `internal_error` | Lỗi không xử lý |

## 4. GET /api/categories

Danh sách category đang active, dùng cho filter và trang danh mục.

- Chỉ trả `is_active = true`.
- Sort: `sort_order ASC, id ASC`.

**Response 200:**

```json
[
  {
    "id": 1,
    "name": "Frontend",
    "slug": "frontend",
    "sort_order": 1,
    "is_active": true
  }
]
```

## 5. GET /api/tags

Danh sách tag đang active, dùng cho filter và chọn tag.

- Chỉ trả `is_active = true`.
- Sort: `name ASC, id ASC`.

**Response 200:**

```json
[
  {
    "id": 1,
    "name": "React",
    "slug": "react",
    "is_active": true
  }
]
```

## 6. GET /api/jobs/{job_id}

Chi tiết job public + contacts HR + view counting.

### Điều kiện public

Giống `GET /api/jobs`: `approved`, chưa hết hạn, HR `ACTIVE`.
Job không thỏa → `404 job.not_found`.

### View counting

- Cookie `visitor_id` (HttpOnly, SameSite=Lax, 365 ngày).
- Một visitor chỉ tăng view cho cùng một job tối đa một lần trong 24 giờ.
- Lần đầu: insert `job_views` + tăng `jobs.views`.
- Sau 24 giờ: update `viewed_at` + tăng `jobs.views`.
- Trong 24 giờ: không tăng.

### Response 200

```json
{
  "id": 1,
  "title": "React Developer",
  "slug": "react-developer",
  "company_name": "Corp",
  "category": { "id": 1, "name": "Frontend", "slug": "frontend" },
  "job_type": "fulltime",
  "location": "Vietnam",
  "timezone": "UTC+7",
  "salary_min": 1000.00,
  "salary_max": 2000.00,
  "currency": "USD",
  "tags": ["React"],
  "tag_slugs": ["react"],
  "created_at": "2026-12-02T10:00:00Z",
  "description": "Build web apps",
  "requirements": "2+ years React",
  "views": 1,
  "expires_at": null,
  "contacts": [
    { "channel": "email", "value": "hr@example.com" }
  ]
}
```

### Lỗi

| Status | Code | Khi nào |
|---|---|---|
| 404 | `job.not_found` | Job không tồn tại hoặc không public |
| 422 | `validation_error` | `job_id` không phải số |

## 7. Ghi chú triển khai

- `hr_profiles` là projection read-only nội bộ của Job Service; chưa có endpoint sync từ Auth Service.
- `hr_profile_contacts` là projection contacts của HR; chưa có sync từ Auth Service.
- Test seed trực tiếp `hr_profiles`/`hr_profile_contacts` để kiểm chứng detail.
- `tags`/`tag_slugs` được sort theo `tag.id` để ổn định response.
- Chưa có Auth Service, HR/Admin.

## 8. Internal API — PUT /internal/hr-profiles/{hr_user_id}

Đồng bộ projection HR từ Auth Service sang Job Service.

### Auth

- Header `X-Internal-Token`.
- Giá trị lấy từ env `INTERNAL_TOKEN` (property `app.internal-token`).
- Thiếu/sai → `401 internal.unauthorized`.

### Body — full snapshot

```json
{
  "profile_version": 2,
  "company_name": "New Corp",
  "account_status": "BLOCKED",
  "contacts": [
    { "channel": "email", "value": "hr@example.com" },
    { "channel": "phone", "value": "0901234567" }
  ]
}
```

- `profile_version`: bắt buộc, `>= 1`.
- `company_name`: bắt buộc.
- `account_status`: `ACTIVE` | `BLOCKED` | `PENDING`.
- `contacts`: full snapshot; `null` tương đương rỗng; channel không trùng, value không rỗng.

### Idempotency

| Trường hợp | Kết quả |
|---|---|
| Cùng version + cùng payload | `200`, `result = NO_OP` |
| Cùng version + payload khác | `409 projection.version_conflict` |
| Version cũ hơn | `409 projection.stale_version` |
| Version mới hơn | `200`, `result = APPLIED` |

### Response 200

```json
{
  "hr_user_id": 2001,
  "profile_version": 2,
  "result": "APPLIED"
}
```

### Lỗi

| Status | Code | Khi nào |
|---|---|---|
| 401 | `internal.unauthorized` | Thiếu/sai internal token |
| 409 | `projection.version_conflict` | Cùng version, payload khác |
| 409 | `projection.stale_version` | Version cũ hơn |
| 409 | `projection.concurrent_update` | Insert đồng thời |
| 422 | `validation_error` | Body/field không hợp lệ |

> Chưa triển khai outbox/retry phía Auth Service. Quyết định chi tiết xem `docs/DECISIONS.md`.

## 9. Auth Service — POST /api/auth/register

Base URL dev: `http://localhost:8081`.

### Request

```json
{
  "name": "Nguyen Van A",
  "email": "HR@Example.com",
  "password": "secret123",
  "company_name": "Corp"
}
```

- `name`: 1–100 ký tự.
- `email`: hợp lệ, unique; được normalize lowercase.
- `password`: 8–100 ký tự.
- `company_name`: 1–150 ký tự.

### Response 201

```json
{
  "id": 1,
  "role": "hr",
  "name": "Nguyen Van A",
  "email": "hr@example.com",
  "company_name": "Corp",
  "status": "pending",
  "created_at": "2026-12-05T10:00:00Z"
}
```

- Không trả `password_hash`.
- HR mới có `status = pending`, cần Admin duyệt.
- API trả `role`/`status` lowercase; DB lưu uppercase `HR`/`PENDING`.

### Lỗi

| Status | Code | Khi nào |
|---|---|---|
| 409 | `auth.email_exists` | Email đã tồn tại (case-insensitive) |
| 422 | `validation_error` | Body/field không hợp lệ |
| 500 | `internal_error` | Lỗi không xử lý |

## 10. Auth Service — POST /api/auth/login

Base URL dev: `http://localhost:8081`.

### Request

```json
{
  "email": "hr@example.com",
  "password": "secret123"
}
```

### Response 200

```json
{
  "id": 1,
  "role": "hr",
  "name": "Nguyen Van A",
  "email": "hr@example.com",
  "company_name": "Corp",
  "status": "pending",
  "created_at": "2026-12-05T10:00:00Z"
}
```

- Đặt cookie `access_token`:
  - HttpOnly
  - SameSite=Lax
  - Path=/
  - Max-Age 15 phút
  - Secure theo `app.auth-cookie-secure`
- Access token là JWT RS256, claims:
  - `iss=auth-service`
  - `aud=job-service`
  - `sub=<user_id>`
  - `roles=["HR"|"ADMIN"]`
  - `exp`, `iat`, `jti`
  - header có `kid=dev-1`
- Đặt thêm cookie `refresh_token`:
  - HttpOnly, SameSite=Lax, Path=/
  - Max-Age 7 ngày
  - Opaque token; hash SHA-256 lưu bảng `sessions`
- Refresh token được rotate mỗi lần dùng `/api/auth/refresh`.

### Lỗi

| Status | Code | Khi nào |
|---|---|---|
| 401 | `auth.invalid_credentials` | Sai email/password |
| 401 | `auth.user_blocked` | Tài khoản bị khoá |
| 422 | `validation_error` | Body/field không hợp lệ |

## 11. Auth Service — GET /api/auth/me

Yêu cầu cookie `access_token` hợp lệ.

### Response 200

Cùng shape `UserResponse` như login/register.

### Lỗi

| Status | Code | Khi nào |
|---|---|---|
| 401 | `auth.unauthorized` | Không có cookie |
| 401 | `auth.invalid_token` | Token sai/hết hạn |
| 401 | `auth.user_blocked` | Tài khoản bị khoá |

> JWT key pair hiện được generate lúc khởi động (dev). Production cần key cố định/JWKS.

## 12. Auth Service — POST /api/auth/refresh

Yêu cầu cookie `refresh_token`.

### Hành vi

- Verify refresh token bằng hash SHA-256 trong `sessions`.
- Token hết hạn → xoá session, `401 auth.session_expired`.
- User bị `BLOCKED` → `401 auth.user_blocked`.
- Xoá refresh token cũ, tạo refresh token mới (rotate).
- Cấp access JWT mới; set lại cả hai cookie.

### Response 200

```json
{ "detail": "Đã làm mới phiên" }
```

### Lỗi

| Status | Code | Khi nào |
|---|---|---|
| 401 | `auth.invalid_session` | Không có/sai refresh token |
| 401 | `auth.session_expired` | Refresh token hết hạn |
| 401 | `auth.user_blocked` | Tài khoản bị khoá |

## 13. Auth Service — POST /api/auth/logout

Yêu cầu cookie `refresh_token` (nếu có).

- Thu hồi refresh token hiện tại.
- Clear cả `access_token` và `refresh_token`.

### Response 200

```json
{ "detail": "Đã đăng xuất" }
```

## 14. Auth Service — Admin quản lý HR

Base path: `/api/admin/users`. Yêu cầu cookie `access_token` của user role `ADMIN`, status `ACTIVE`.

### GET /api/admin/users

Query: `search`, `status` (`pending|active|blocked`), `page` (>=1), `page_size` (1–100).

Response `PagedResponse<AdminUserResponse>`:

```json
{
  "items": [
    {
      "id": 2,
      "name": "HR One",
      "email": "hr1@example.com",
      "company_name": "Corp One",
      "status": "pending",
      "created_at": "2026-12-08T10:00:00Z"
    }
  ],
  "page": 1,
  "page_size": 20,
  "total": 1,
  "total_pages": 1
}
```

- Chưa có `job_count` (dữ liệu thuộc job-service).

### POST /api/admin/users/{id}/approve

- Chỉ HR `PENDING` → `ACTIVE`.
- Sai trạng thái → `400 user.only_pending_can_approve`.

### POST /api/admin/users/{id}/block

- Chuyển HR sang `BLOCKED`.
- Thu hồi toàn bộ refresh token của HR.
- **Chưa sync projection sang job-service**; public jobs có thể còn hiển thị cho tới khi outbox/sync được triển khai.

### POST /api/admin/users/{id}/unblock

- Chỉ HR `BLOCKED` → `ACTIVE`.
- Sai trạng thái → `400 user.only_blocked_can_unblock`.

### Lỗi chung

| Status | Code | Khi nào |
|---|---|---|
| 401 | `auth.unauthorized` | Không có access cookie |
| 401 | `auth.invalid_token` | Token sai/hết hạn |
| 403 | `auth.forbidden_admin` | Không phải Admin |
| 404 | `user.hr_not_found` | Không tìm thấy HR |
| 422 | `validation_error` | `status`/pagination không hợp lệ |
