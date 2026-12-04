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
