# Decisions

## D-001 — Tách Auth Service và Job Service
- Trạng thái: đã chốt.
- Auth Service sở hữu users/sessions/contacts gốc.
- Job Service sở hữu jobs/catalog và các projection read-only.
- Triển khai tuần tự; chưa dựng toàn bộ hạ tầng microservices.

## D-002 — `hr_profiles` là projection read-only
- Job Service giữ `hr_profiles` gồm `hr_user_id`, `company_name`, `account_status`, `profile_version`, `synced_at`.
- `jobs` chỉ giữ `hr_user_id`, không duplicate trạng thái HR vào từng job.
- Auth Service là nguồn sự thật; gọi internal REST khi profile/trạng thái thay đổi.
- Chưa dùng RabbitMQ; retry/outbox thuộc Auth Service.

## D-003 — Contacts projection
- `hr_profile_contacts` là projection contacts được phép công khai.
- Sync dạng full snapshot: thay toàn bộ contacts, không merge.
- Unique `(hr_user_id, channel)`.
- Channel hợp lệ: `zalo`, `telegram`, `linkedin`, `phone`, `email`.

## D-004 — Internal sync contract
- Endpoint: `PUT /internal/hr-profiles/{hrUserId}`.
- Auth: header `X-Internal-Token` lấy từ env `INTERNAL_TOKEN`.
- Body full snapshot: `profile_version`, `company_name`, `account_status`, `contacts`.
- Idempotency:
  - cùng version + cùng payload → `200 NO_OP`
  - cùng version + payload khác → `409 projection.version_conflict`
  - version cũ hơn → `409 projection.stale_version`
  - version mới hơn → apply + replace contacts
- `profile_version` chỉ tăng khi projection payload thực sự thay đổi.
- Internal token là biện pháp phase 1; production thay bằng mTLS/service token.

## D-005 — Trạng thái public và khoá HR
- Public jobs yêu cầu `hr_profiles.account_status = ACTIVE`.
- Trạng thái xử lý nội bộ của Auth (`BLOCKING`, `BLOCKED`, `UNBLOCKING`, `ACTIVE`) tách khỏi projection.
- Auth chỉ chuyển `BLOCKED`/`ACTIVE` sau khi Job Service ACK.
- Outbox/retry thuộc Auth Service; trả `202` khi còn chờ ACK.
- Transition nội bộ `BLOCKING → BLOCKED` không tăng `profile_version`.

## D-006 — JWT (tương lai)
- Auth Service ký RS256, Job Service verify bằng `kid`/JWKS.
- Claims: `iss`, `aud`, `exp`, `sub`, `roles`.
- `roles` chuẩn hoá `["HR"]` hoặc `["ADMIN"]`.
- Chưa triển khai trong slice hiện tại.

## D-007 — View counting
- Cookie `visitor_id`; tối đa 1 view/job/24h.
- Dùng `job_views` unique `(job_id, visitor_key)` + `ON CONFLICT DO NOTHING`.
- Tăng `jobs.views` bằng UPDATE atomic, không đọc-sửa-ghi.

## D-008 — Auth Service registration
- Auth Service chạy port `8081`, database riêng `auth_service`.
- HR đăng ký email/password; role `HR`, status `PENDING`.
- Password hash Argon2id; không trả hash qua API.
- Email normalize lowercase; unique.
- API trả `role`/`status` lowercase; DB lưu uppercase.
- Password tối thiểu 8 ký tự (fix so với Python).
- Login/JWT/refresh sẽ ở slice sau.

## D-009 — Access JWT + login/me
- Access JWT RS256, TTL 15 phút.
- Claims: `iss=auth-service`, `aud=job-service`, `sub`, `roles`, `exp`, `iat`, `jti`; header `kid=dev-1`.
- Token đặt trong cookie `access_token` HttpOnly, SameSite=Lax, Path=/, Secure theo config.
- `GET /api/auth/me` đọc cookie, verify signature/iss/aud/exp, load lại user từ DB.
- HR `PENDING` vẫn login/me được; `BLOCKED` bị từ chối.
- Chưa có refresh token/session table; sẽ bổ sung sau.
- Dev key pair generate lúc startup; production cần key cố định/JWKS.

## D-010 — Refresh token/session + Admin HR management
- Bảng `sessions`: `user_id`, `token_hash` SHA-256, `created_at`, `expires_at`; unique hash, index user/expires.
- Refresh token opaque, TTL 7 ngày, rotate mỗi lần dùng; lưu hash, không lưu raw.
- Login set `access_token` + `refresh_token`; access 15 phút, refresh 7 ngày.
- `/api/auth/refresh` rotate refresh token và cấp access mới; hết hạn → `session_expired`; user blocked → `user_blocked`.
- `/api/auth/logout` thu hồi refresh token và clear cookies.
- Admin HR management: list/filter, approve, block, unblock.
- Block HR thu hồi toàn bộ refresh token của HR.
- **Chưa sync projection sang job-service**; do đó job public có thể còn hiển thị sau khi block cho tới khi outbox/sync được triển khai.
- Admin seed tùy chọn từ `ADMIN_EMAIL`/`ADMIN_PASSWORD`; không commit credentials.
- Admin list chưa có `job_count` (dữ liệu thuộc job-service).
