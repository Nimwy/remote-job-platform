# API Contracts

OpenAPI thực tế (chỉ nội bộ): `http://localhost:8081/v3/api-docs`, `http://localhost:8080/v3/api-docs`.
Swagger UI: `/swagger-ui.html`. Gateway chặn các path này (404).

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

> Outbox + retry phía Auth Service đã triển khai; chi tiết xem `docs/DECISIONS.md`.

## 8a. Internal API — POST /internal/hr-profiles/job-counts

Đếm số job theo danh sách HR, dùng cho `GET /api/admin/users`.

### Auth

- Header `X-Internal-Token`, giống internal sync.

### Body

```json
{ "hr_user_ids": [2, 3, 99] }
```

- Tối đa 100 id; id không tồn tại trả count `0`.

### Response 200

```json
{ "counts": { "2": 5, "3": 0, "99": 0 } }
```

### Lỗi

| Status | Code | Khi nào |
|---|---|---|
| 401 | `internal.unauthorized` | Thiếu/sai internal token |
| 422 | `validation_error` | Thiếu list hoặc > 100 id |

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
      "job_count": 3,
      "profile_version": 0,
      "projection_sync": null,
      "created_at": "2026-12-08T10:00:00Z"
    }
  ],
  "page": 1,
  "page_size": 20,
  "total": 1,
  "total_pages": 1
}
```

- `job_count`: số job HR đã đăng, lấy từ Job Service qua internal batch API.
  `null` khi Job Service không truy cập được (UI hiển thị `—`), không báo sai `0`.
- `profile_version`: phiên bản projection hiện tại của HR.
- `projection_sync`: `null` khi chỉ đọc; `"QUEUED"` sau approve/block/unblock.

### POST /api/admin/users/{id}/approve

- Chỉ HR `PENDING` → `ACTIVE`.
- Tăng `profile_version`, ghi `projection_outbox` snapshot `ACTIVE`, sync sau commit.
- Trả **`202 Accepted`** khi còn chờ sync; **`200`** nếu idempotent.
- Sai trạng thái → `400 user.only_pending_can_approve`.

### POST /api/admin/users/{id}/block

- HR `ACTIVE` (hoặc `UNBLOCKING`) → **`BLOCKING`** (trạng thái chuyển tiếp, chưa phải `BLOCKED`).
- Thu hồi toàn bộ refresh token ngay.
- Tăng `profile_version`, ghi outbox snapshot **`BLOCKED`**, sync sang Job Service.
- Job Service nhận `BLOCKED` → loại HR khỏi public jobs; **sau khi ACK** auth mới chuyển `BLOCKING → BLOCKED`.
- Trả `202 Accepted` khi còn chờ ACK. `BLOCKING`/`BLOCKED` là idempotent.
- Trong lúc `BLOCKING`, user bị coi như bị khoá (login/refresh/`me` đều bị từ chối).

### POST /api/admin/users/{id}/unblock

- HR `BLOCKED` (hoặc `BLOCKING`) → **`UNBLOCKING`**.
- Tăng `profile_version`, ghi outbox snapshot **`ACTIVE`**, sync sang Job Service.
- **Sau khi ACK** auth mới chuyển `UNBLOCKING → ACTIVE`, nên job không public lại quá sớm.
- Trả `202 Accepted`; `ACTIVE` là idempotent → `200`.
- Sai trạng thái → `400 user.only_blocked_can_unblock`.

### Trạng thái user

| Giá trị | Ý nghĩa | Dùng được? |
|---|---|---|
| `pending` | Chờ Admin duyệt | Không |
| `active` | Bình thường | Có |
| `blocking` | Đang chờ Job Service ACK `BLOCKED` | Không |
| `blocked` | Đã khoá | Không |
| `unblocking` | Đang chờ Job Service ACK `ACTIVE` | Không |

- `profile_version` chỉ tăng khi **payload projection** đổi; chuyển nội bộ `BLOCKING→BLOCKED`/`UNBLOCKING→ACTIVE` không tăng.

### Giới hạn nhất quán (eventual consistency)

- Nếu Job Service không truy cập được, projection có thể tạm thời cũ: HR `BLOCKING` vẫn có thể còn hiển thị public cho tới khi sync `BLOCKED` thành công.
- Outbox + retry đảm bảo cuối cùng đồng bộ; không có giao dịch phân tán.

### Ngữ nghĩa `projection_sync`

| Giá trị | Ý nghĩa |
|---|---|
| `null` | Endpoint chỉ đọc |
| `QUEUED` | Đã ghi outbox; sync chạy ngay sau commit và có retry |

- Đồng bộ là **best-effort + retry**, không chặn response.
- Admin API chưa trả kết quả sync cuối cùng; trạng thái thật nằm ở `projection_outbox` (PENDING/DONE).
- Snapshot gửi sang Job Service gồm cả `contacts` hiện tại của HR (từ `user_contacts`).

### Lỗi chung

| Status | Code | Khi nào |
|---|---|---|
| 401 | `auth.unauthorized` | Không có access cookie |
| 401 | `auth.invalid_token` | Token sai/hết hạn |
| 403 | `auth.forbidden_admin` | Không phải Admin |
| 404 | `user.hr_not_found` | Không tìm thấy HR |
| 422 | `validation_error` | `status`/pagination không hợp lệ |

## 15. Auth Service — HR profile

Base path: `/api/hr/profile`. Yêu cầu cookie `access_token` của user `role=HR`, `status=ACTIVE`.

- HR `PENDING`/`BLOCKED` → `403 auth.hr_not_active`.

### GET /api/hr/profile

```json
{
  "id": 2,
  "name": "HR One",
  "email": "hr1@example.com",
  "company_name": "Corp One",
  "avatar": "https://cdn.example.com/avatar.png",
  "status": "active",
  "profile_version": 1,
  "contacts": [
    { "channel": "email", "value": "hr@corp.vn" }
  ]
}
```

### PATCH /api/hr/profile

Body (mọi field optional; `contacts` là full snapshot):

```json
{
  "name": "HR One Updated",
  "company_name": "Corp New",
  "avatar": "https://cdn.example.com/avatar.png",
  "contacts": [
    { "channel": "email", "value": "hr@corp.vn" },
    { "channel": "phone", "value": "0901234567" }
  ]
}
```

Quy tắc:

- `name`: 1–100 ký tự nếu gửi.
- `company_name`: tối đa 150 ký tự nếu gửi.
- `avatar`: tối đa 255 ký tự; chuỗi rỗng xoá avatar.
- `contacts`: tối đa 1 giá trị/kênh; kênh hợp lệ `zalo|telegram|linkedin|phone|email`; value 1–255 ký tự.
- `contacts` gửi lên **thay thế toàn bộ** contacts cũ (không merge).
- Nếu dữ liệu thực sự thay đổi: tăng `profile_version`, ghi `projection_outbox`, sync sang Job Service.
- Không thay đổi gì → `profile_version` giữ nguyên, không ghi outbox.

### Lỗi

| Status | Code | Khi nào |
|---|---|---|
| 401 | `auth.unauthorized` / `auth.invalid_token` | Thiếu/sai access cookie |
| 403 | `auth.forbidden_hr` | Không phải HR |
| 403 | `auth.hr_not_active` | HR chưa active hoặc bị khoá |
| 422 | `validation_error` | Field/contact không hợp lệ |

## 16. Auth Service — GET /api/auth/jwks

Công bố public key để service khác verify access token.

```json
{
  "keys": [
    {
      "kty": "RSA",
      "kid": "dev-1",
      "use": "sig",
      "alg": "RS256",
      "n": "...",
      "e": "AQAB"
    }
  ]
}
```

- Job Service cache JWKS (mặc định 300s).
- Dev: key pair sinh lúc khởi động nên restart auth-service sẽ đổi key.
- Production: cần key cố định (env/secret) hoặc JWKS ổn định.

## 17. Job Service — HR job management

Base path: `/api/hr/jobs`. Yêu cầu cookie `access_token` (JWT do auth-service phát hành).

Điều kiện:

- JWT hợp lệ: signature, `iss=auth-service`, `aud=job-service`, `exp` còn hạn, `kid` khớp.
- `roles` chứa `HR`.
- `hr_profiles` của HR tồn tại và `account_status = ACTIVE`.
  - Chưa sync → `403 hr.profile_not_synced`.
  - `BLOCKING`/`BLOCKED`/`PENDING` → `403 auth.hr_not_active`.

### GET /api/hr/jobs

Query: `status` (draft/pending/approved/rejected/closed/hidden/expired), `page`, `page_size`.

Response `PagedResponse<HrJobResponse>`, sort `created_at DESC, id DESC`.

### POST /api/hr/jobs

```json
{
  "title": "React Developer",
  "category_id": 1,
  "job_type": "fulltime",
  "description": "Build web apps",
  "requirements": "2+ years React",
  "location": "Vietnam",
  "timezone": "UTC+7",
  "salary_min": 1000,
  "salary_max": 2000,
  "currency": "USD",
  "expires_at": "2027-01-01T00:00:00Z",
  "tag_ids": [1, 2]
}
```

- Tạo với `status = draft`, slug tự sinh (unique, thêm `-2`, `-3` nếu trùng).
- `location` bắt buộc; `salary_min <= salary_max`; `currency` thuộc `VND|USD|EUR|SGD|JPY|GBP`; `expires_at` phải ở tương lai.
- `category_id` phải tồn tại và active; `tag_ids` phải tồn tại và active.
- Response `201`.

### GET /api/hr/jobs/{job_id}

Chỉ job thuộc HR hiện tại; job của HR khác → `404 job.not_found`.

### PATCH /api/hr/jobs/{job_id}

- Field `null`/không gửi = **không đổi** (chưa hỗ trợ set về null).
- Sửa field substantive (`title`, `description`, `requirements`, `salary_*`, `location`, `job_type`, `category_id`, `tag_ids`) trên job `approved` → tự chuyển `pending`.
- Sửa field không substantive (`timezone`, `currency`, `expires_at`) giữ nguyên status.

### POST /api/hr/jobs/{job_id}/submit

- Chỉ `draft` hoặc `rejected` → `pending`.
- `location` phải có.
- Sai trạng thái → `400 job.only_draft_or_rejected_can_submit`.

### POST /api/hr/jobs/{job_id}/close

- Chỉ `approved` → `closed`.
- Sai trạng thái → `400 job.only_approved_can_close`.

### DELETE /api/hr/jobs/{job_id}

- Chỉ `draft`, `rejected`, `closed`, `expired`.
- Sai trạng thái → `400 job.cannot_delete_status`.
- Thành công → `204`.

### HrJobResponse

```json
{
  "id": 1,
  "title": "React Developer",
  "slug": "react-developer",
  "category": { "id": 1, "name": "Frontend", "slug": "frontend" },
  "job_type": "fulltime",
  "location": "Vietnam",
  "timezone": "UTC+7",
  "salary_min": 1000.00,
  "salary_max": 2000.00,
  "currency": "USD",
  "description": "Build web apps",
  "requirements": "2+ years React",
  "status": "draft",
  "rejection_reason": null,
  "views": 0,
  "expires_at": null,
  "tags": ["React"],
  "created_at": "2026-12-09T10:00:00Z",
  "updated_at": "2026-12-09T10:00:00Z"
}
```

### Lỗi

| Status | Code | Khi nào |
|---|---|---|
| 401 | `auth.unauthorized` | Không có cookie |
| 401 | `auth.invalid_token` / `auth.token_expired` | Token sai/hết hạn |
| 403 | `auth.forbidden_hr` | Không phải HR |
| 403 | `hr.profile_not_synced` | Chưa có projection HR |
| 403 | `auth.hr_not_active` | HR chưa active/bị khoá |
| 404 | `job.not_found` | Không sở hữu hoặc không tồn tại |
| 400 | `job.category_invalid`, `job.tag_invalid`, `job.salary_invalid` | Dữ liệu nghiệp vụ sai |
| 400 | `job.only_draft_or_rejected_can_submit`, `job.only_approved_can_close`, `job.cannot_delete_status` | Sai trạng thái |
| 422 | `validation_error` | Payload/pagination không hợp lệ |

## 18. Job Service — Admin job moderation

Base path: `/api/admin/jobs`. Yêu cầu JWT role `ADMIN`.

### GET /api/admin/jobs

Query: `status`, `q`, `hr_id`, `category_id`, `page`, `page_size`.

- `status`: một trong `draft|pending|approved|rejected|closed|hidden|expired`.
- `q`: tìm trong title/description.
- Sort `created_at DESC, id DESC`.

### GET /api/admin/jobs/pending

Tương đương `status=pending`.

### POST /api/admin/jobs/{job_id}/approve

- Chỉ `pending` → `approved`, xoá `rejection_reason`.
- Sai trạng thái → `400 job.only_pending_can_approve`.

### POST /api/admin/jobs/{job_id}/reject

```json
{ "reason": "Thiếu mô tả chi tiết" }
```

- Chỉ `pending` → `rejected`, lưu `rejection_reason`.
- `reason` rỗng → `422 validation_error`.
- Sai trạng thái → `400 job.only_pending_can_reject`.

### POST /api/admin/jobs/{job_id}/hide

- Chỉ `approved` → `hidden`. Sai trạng thái → `400 job.only_approved_can_hide`.

### POST /api/admin/jobs/{job_id}/unhide

- Chỉ `hidden` → `approved`. Sai trạng thái → `400 job.only_hidden_can_unhide`.

### DELETE /api/admin/jobs/{job_id}

- Xoá vĩnh viễn; `job_views` xoá theo (cascade FK).
- Không tồn tại → `404 job.not_found`.

### AdminJobResponse

Giống `HrJobResponse` nhưng thêm `company_name` và `hr_id`; không có `slug`-based ownership.

### Lỗi

| Status | Code | Khi nào |
|---|---|---|
| 401 | `auth.unauthorized` / `auth.invalid_token` | Thiếu/sai token |
| 403 | `auth.forbidden_admin` | Không phải Admin |
| 404 | `job.not_found` | Không tồn tại |
| 400 | `job.only_*` | Sai trạng thái |
| 422 | `validation_error` | Payload/pagination/status không hợp lệ |

## 19. Job Service — HR job stats

`GET /api/hr/jobs/stats` (JWT `HR`).

```json
{
  "total": 4,
  "draft": 1,
  "pending": 1,
  "open": 1,
  "rejected": 0,
  "closed": 1,
  "hidden": 0,
  "expired": 0
}
```

- `open` = số job `approved` (đang hiển thị). Khác Python ở chỗ giá trị được tính đúng,
  không còn bug `open` luôn bằng 0.
- `total` = tổng các trạng thái trên.

## 20. Job Service — job expiration

- Scheduler chạy mỗi `app.expiration.interval-ms` (mặc định 300000ms).
- `approved` + `expires_at < now` → `expired` (bulk UPDATE).
- Public query vẫn tự kiểm tra `expires_at`, scheduler chỉ đồng bộ dữ liệu.

## 21. Auth Service — POST /api/auth/change-password

Yêu cầu cookie `access_token` hợp lệ.

```json
{
  "current_password": "secret123",
  "new_password": "newSecret456"
}
```

Quy tắc:

- `new_password`: 8–100 ký tự.
- Mật khẩu hiện tại phải đúng.
- Mật khẩu mới phải khác mật khẩu hiện tại.
- Thành công: cập nhật hash Argon2id, **thu hồi toàn bộ refresh token**, xoá cookie → user phải đăng nhập lại.

Response 200:

```json
{ "detail": "Đổi mật khẩu thành công, vui lòng đăng nhập lại" }
```

| Status | Code | Khi nào |
|---|---|---|
| 400 | `auth.invalid_current_password` | Mật khẩu hiện tại sai |
| 400 | `auth.no_password` | Tài khoản không có mật khẩu |
| 400 | `auth.password_unchanged` | Mật khẩu mới trùng cũ |
| 401 | `auth.unauthorized` / `auth.invalid_token` | Thiếu/sai token |
| 422 | `validation_error` | Payload không hợp lệ |
| 429 | `rate_limit_exceeded` | Vượt giới hạn |

## 22. Rate limiting (Auth Service)

Fixed-window, in-memory, theo `scope:client_ip`.

| Endpoint | Mặc định |
|---|---|
| `POST /api/auth/login` | 10 / 60s |
| `POST /api/auth/register` | 10 / 3600s |
| `POST /api/auth/refresh` | 30 / 60s |
| `POST /api/auth/change-password` | 5 / 300s |

- Vượt giới hạn → `429 rate_limit_exceeded`.
- Cấu hình qua `app.rate-limit.*`.
- Mặc định dùng `request.remoteAddr`; bật `app.rate-limit.trust-forwarded-header=true` khi chạy sau proxy tin cậy.
- Giới hạn theo từng instance; nhiều instance cần Redis (chưa làm).

## 23. Job Service — Admin catalog management

Base path: `/api/admin`. Yêu cầu JWT role `ADMIN`.

Khác `GET /api/categories|tags` (public, chỉ active): admin thấy **cả inactive**.

### GET /api/admin/categories

Sort `sort_order ASC, id ASC`. Trả `CatalogCategoryResponse` (id, name, slug, sort_order, is_active).

### POST /api/admin/categories

```json
{ "name": "Backend", "slug": "backend", "sort_order": 2 }
```

- `name`: 1–100 ký tự (bắt buộc).
- `slug`: tùy chọn, tối đa 120 ký tự.
  - Có slug: giữ nguyên, trùng → `409 catalog.category_slug_exists`.
  - Không slug: sinh từ name; trùng → tự thêm `-2`, `-3`…
- `sort_order`: >= 0, mặc định 0.
- Response `201`.

### PATCH /api/admin/categories/{id}

Body optional: `name`, `slug`, `sort_order`, `is_active`.

- `is_active` cho phép bật lại category đã tắt.
- Slug đổi sang giá trị đã tồn tại → `409`.
- Không tồn tại → `404 catalog.category_not_found`.

### POST /api/admin/categories/{id}/deactivate

- `is_active = false`; vẫn giữ job cũ tham chiếu (không hard-delete).
- Category biến mất khỏi `GET /api/categories` (public) nhưng vẫn hiện ở admin list.

### Tags

Tương tự với `/api/admin/tags`:

- `name`: 1–50; `slug`: tối đa 60; không có `sort_order`.
- Sort theo `name ASC, id ASC`.
- Mã lỗi: `catalog.tag_slug_exists`, `catalog.tag_not_found`.

### Lỗi chung

| Status | Code | Khi nào |
|---|---|---|
| 401 | `auth.unauthorized` / `auth.invalid_token` | Thiếu/sai token |
| 403 | `auth.forbidden_admin` | Không phải Admin |
| 404 | `catalog.*_not_found` | Id không tồn tại |
| 409 | `catalog.*_slug_exists` | Slug trùng |
| 422 | `validation_error` | Payload không hợp lệ |

## 24. Health (cả hai service)

`GET /api/health` — công khai.

```json
{ "status": "ok", "service": "job-service" }
```

- Chạy `SELECT 1` xuống DB của chính service.
- DB lỗi → `503`:

```json
{ "status": "error", "code": "health.db_unavailable", "message": "Database không sẵn sàng" }
```

- `GET /api/jobs/health` vẫn giữ để tương thích, nhưng **không** kiểm tra DB; dùng `/api/health` cho healthcheck.

## 25. Lỗi HTTP chuẩn

| Status | Code | Khi nào |
|---|---|---|
| 404 | `http_404` | Route/tài nguyên không tồn tại |
| 405 | `http_405` | Sai HTTP method (ví dụ POST vào endpoint GET) |
| 415 | `http_415` | `Content-Type` không được hỗ trợ |

Trước đây 405/415 bị map thành 500 do `@ExceptionHandler(Exception.class)`; đã sửa ở cả 2 service.

## 26. CSRF origin check (cả hai service)

- Áp dụng cho `POST/PUT/PATCH/DELETE`.
- Header `Origin` (hoặc `Referer`) phải khớp tuyệt đối một origin trong `app.security.allowed-origins`.
- Mặc định: `http://localhost:3000,http://localhost:3100`.
- Không có header → cho qua (CLI/tool nội bộ).
- Sai → `403`:

```json
{ "error": { "code": "security.csrf_origin_blocked", "message": "Nguồn gốc request không hợp lệ", "details": null } }
```

## 27. Security headers (cả hai service)

Mọi response có `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`,
`Referrer-Policy: strict-origin-when-cross-origin`, `Permissions-Policy: camera=(), microphone=(), geolocation=()`,
và `Strict-Transport-Security` khi `HSTS_ENABLED=true`.

## 28. Auth Service — Google OAuth

### GET /api/auth/google/login

- Chưa cấu hình `GOOGLE_CLIENT_ID`/`GOOGLE_CLIENT_SECRET` → `501 auth.google_not_configured`.
- Đã cấu hình → `302` tới Google authorize URL với:
  - `client_id`, `redirect_uri`, `response_type=code`, `scope=openid email profile`, `state`.
- Sinh `state` ngẫu nhiên 32 byte, lưu cookie `oauth_state` (HttpOnly, SameSite=Lax, Path=/api/auth, TTL 300s).

### GET /api/auth/google/callback?code&state

1. Không cấu hình → `501`.
2. `state` thiếu/sai/không khớp cookie → `400 auth.google_state_invalid`.
3. Thiếu `code` → `400 auth.google_missing_code`.
4. Đổi code lấy access token tại Google token endpoint; lỗi → `400 auth.google_callback_failed`.
5. Lấy userinfo (`sub`, `email`, `name`); thiếu → `400 auth.google_missing_info`/`auth.google_missing_identity`.
6. Tìm/tạo user:
   - `google_id` đã có → dùng lại.
   - Email đã tồn tại, chưa liên kết → liên kết `google_id`.
   - Email đã liên kết Google khác → `409 auth.google_link_conflict`.
   - Chưa có → tạo HR `PENDING` (vẫn phải Admin duyệt).
7. User `BLOCKED`/`BLOCKING` → `401 auth.user_blocked`.
8. Thành công: set `access_token` + `refresh_token`, `302` về `FRONTEND_URL`.

### Lưu ý

- Google không bypass bước Admin duyệt HR.
- Tài khoản tạo bằng Google có `password_hash = NULL`.
- `state` một lần dùng: callback xoá cookie sau khi validate.
- Chưa có endpoint unlink Google khỏi tài khoản.

## 29. Đối chiếu parity với dự án Python

Tổng hợp theo route (không tính health):

| Nhóm | Python | Java | Ghi chú |
|---|---|---|---|
| auth | 8 | 8 | register, login, google login/callback, refresh, logout, me, change-password |
| jobs public | 2 | 2 | list, detail |
| catalog public | 2 | 2 | categories, tags |
| HR | 10 | 10 | profile GET/PATCH, jobs list/stats/create/get/patch/delete/submit/close |
| Admin jobs | 7 | 7 | list, pending, approve, reject, hide, unhide, delete |
| Admin users | 4 | 4 | list, approve, block, unblock |
| Admin catalog | 8 | 8 | category 4 + tag 4 |
| **Tổng** | **41** | **41** | parity đạt |

Java có thêm (không có ở Python):

| Endpoint | Mục đích |
|---|---|
| `GET /api/health` (x2 service) | health có kiểm tra DB |
| `GET /api/auth/jwks` | công bố public key cho job-service |
| `PUT /internal/hr-profiles/{id}` | đồng bộ projection HR |
| `GET /api/jobs/health` | giữ tương thích healthcheck cũ |

Khác biệt hành vi có chủ đích (đã ghi trong `DECISIONS.md`):

- JWT RS256 + JWKS thay vì HS256.
- BLOCKING/UNBLOCKING + `202` + ACK.
- Rate limit và đổi mật khẩu thu hồi session.
- `GET /api/hr/jobs/stats` trả `approved` thay cho field `open` luôn bằng 0 của Python.
- Scheduler `approved → expired`.
