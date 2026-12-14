# Legacy migration — Python `remoteit` → auth/job databases

Chuyển dữ liệu từ DB cũ (`remoteit`, schema SQLAlchemy) sang 2 DB mới:
`auth_service` và `job_service` (schema Flyway).

## Yêu cầu

- `auth_service` và `job_service` đã chạy Flyway ít nhất một lần.
- DB cũ đã restore vào một database tạm, ví dụ `legacy`.
- Chạy trong container Python cùng network với Postgres (không cần cài Python trên host).

## Chạy

```bash
docker run --rm --network remote-job-platform_default \
  -v "$PWD/scripts/legacy-migration:/app:ro" -w /app \
  -e DB_HOST=db -e DB_USER=remotejob -e DB_PASSWORD='...' \
  -e OLD_DB=legacy -e AUTH_DB=auth_service -e JOB_DB=job_service \
  python:3.12-slim sh -c 'pip install -q psycopg2-binary && python migrate.py'
```

## Mapping

| Nguồn | Đích | Quy tắc |
|---|---|---|
| `users` | `auth_service.users` | giữ `id`; `role/status` → UPPERCASE; `profile_version=0`; giữ password hash, google_id, avatar, timestamps |
| `user_contacts` | `auth_service.user_contacts` | dedupe `(user_id, channel)` |
| `users` role=hr | `job_service.hr_profiles` | `company_name = COALESCE(company_name, name)`; status map; version 0 |
| `user_contacts` của HR | `job_service.hr_profile_contacts` | dedupe channel |
| `categories`, `tags` | job DB | giữ id/slug/sort_order/is_active |
| `jobs` | `job_service.jobs` | `hr_id` → `hr_user_id`; chuẩn hoá currency; giữ id/status/slug/views/timestamps |
| `job_tags` | `job_service.job_tags` | giữ cặp id |
| `job_views` | `job_service.job_views` | dedupe `(job_id, visitor_key)` |
| `sessions` | — | **không migrate**, buộc đăng nhập lại |

Sau insert, script `setval` lại sequence cho các bảng identity.

## Kiểm chứng

Script tự in số dòng nguồn/đích và kiểm tra job mồ côi (`hr_user_id` không có `hr_profiles`).
Kiểm tra thêm:

```bash
# Public API sau khi start stack
curl -s http://127.0.0.1:8080/api/jobs | jq '.total'
curl -s http://127.0.0.1:8080/api/categories | jq 'length'
curl -s http://127.0.0.1:8080/api/tags | jq 'length'
```

Đăng nhập thử một tài khoản cũ. Hash cũ là Argon2id (`$argon2id$v=19$m=65536,t=3,p=4$...`);
Spring `Argon2PasswordEncoder` verify được định dạng này (đã test với hash sinh bởi
`argon2-cffi` cùng tham số). Nếu mật khẩu thật fail, dừng cutover và xử lý riêng.

## Kết quả thử với dump production 2026-12-14

```text
users 3 · user_contacts 0 · categories 8 · tags 12 · jobs 2 · job_tags 0 · job_views 257
hr_profiles 2 · job mồ côi 0
public API: total=2, categories=8, tags=12
login với hash Argon2 kiểu cũ: 200
```
