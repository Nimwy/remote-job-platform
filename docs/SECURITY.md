# Security

Tài liệu này mô tả các lớp bảo vệ đã triển khai trong 2 service Java và những gì còn thiếu.

## 1. Nguyên tắc

- Backend là nguồn xác thực cuối cùng; không tin kiểm tra phía frontend.
- Không lưu plaintext password, không log token/cookie/secret.
- Mỗi service chỉ tin dữ liệu từ nguồn hợp lệ: user (JWT), service khác (internal token).
- Fail fast khi cấu hình production không an toàn.

## 2. Password

- Hash **Argon2id** (`Argon2PasswordEncoder`, salt 16, hash 32, memory 16MB, iterations 2).
- Không trả `password_hash` qua API.
- Đổi mật khẩu yêu cầu mật khẩu hiện tại, chặn trùng mật khẩu cũ, **thu hồi toàn bộ refresh token**.
- Chưa có password reset qua email (ngoài MVP).

## 3. Session / token

- Access token: **JWT RS256**, TTL 15 phút; claims `iss=auth-service`, `aud=job-service`, `sub`, `roles`, `exp`, `iat`, `jti`; header có `kid`.
- Refresh token: opaque, **hash SHA-256** lưu bảng `sessions`, TTL 7 ngày, rotate mỗi lần dùng.
- Cookie: `HttpOnly`, `SameSite=Lax`, `Path=/`, `Secure` khi `AUTH_COOKIE_SECURE=true`.
- Logout thu hồi refresh token + xoá cookie.
- Khoá HR thu hồi toàn bộ session của HR.
- Giới hạn cố hữu của JWT: access token vẫn dùng được tối đa 15 phút sau khi logout/khoá.

## 4. Xác thực giữa service

- `auth-service` → `job-service`: header `X-Internal-Token`, giá trị từ `INTERNAL_TOKEN`.
- Internal token không dùng lại cho user; production nên nâng cấp mTLS.
- `job-service` verify JWT bằng `JWT_PUBLIC_KEY` hoặc JWKS của auth-service (cache 300s).
- Internal endpoint (`PUT /internal/hr-profiles/{id}`) yêu cầu token; sai/thiếu → 401.

## 5. Authorization

- Role: `HR`, `ADMIN`; trạng thái user: `PENDING`, `ACTIVE`, `BLOCKING`, `BLOCKED`, `UNBLOCKING`.
- HR endpoint yêu cầu role `HR` **và** projection `hr_profiles.account_status = ACTIVE`.
- Admin endpoint yêu cầu role `ADMIN`.
- HR chỉ thao tác job của chính mình (`hr_user_id` lấy từ JWT, không từ body).
- `BLOCKING` bị coi như bị khoá với login/refresh/me/HR/Admin.

## 6. CSRF

Vì auth dùng cookie, request thay đổi trạng thái cần chống CSRF:

- `SameSite=Lax` trên cookie.
- `RequestGuardFilter` kiểm tra `Origin` (hoặc `Referer` nếu thiếu Origin) cho `POST/PUT/PATCH/DELETE`.
- So khớp **tuyệt đối** `scheme://host[:port]` với allowlist `app.security.allowed-origins`.
- Không dùng `startsWith` → tránh bypass kiểu `domain.evil.com`, `:30000`, `userinfo@host`.
- Không có Origin/Referer → bỏ qua (CLI/tool nội bộ); đây là quyết định có chủ đích.
- Vi phạm → `403 security.csrf_origin_blocked`.

## 7. Security headers

Mọi response có:

| Header | Giá trị |
|---|---|
| `X-Content-Type-Options` | `nosniff` |
| `X-Frame-Options` | `DENY` |
| `Referrer-Policy` | `strict-origin-when-cross-origin` |
| `Permissions-Policy` | `camera=(), microphone=(), geolocation=()` |
| `Strict-Transport-Security` | chỉ khi `HSTS_ENABLED=true` |

## 8. CORS

**Chưa triển khai.** Khi có frontend khác origin, cần cấu hình CORS tường minh với credentials:
allowlist origin, `allow-credentials=true`, không dùng `*`.
Hiện tại allowlist origin chỉ dùng cho CSRF check.

## 9. Input validation

- Bean Validation ở DTO (`@NotBlank`, `@Size`, `@Email`, `@Min/@Max`).
- Kiểm tra nghiệp vụ trong service (category/tag active, salary min ≤ max, currency whitelist, `expires_at` tương lai).
- Lỗi validation → `422 validation_error` với `details[]`.
- JPA parameterized query; không nối chuỗi SQL.

## 10. Rate limiting

- In-memory fixed-window theo `scope:client_ip`.
- Login 10/60s, register 10/3600s, refresh 30/60s, change-password 5/300s.
- Vượt → `429 rate_limit_exceeded`.
- Chưa hỗ trợ nhiều instance (cần Redis).

## 11. Dữ liệu cá nhân

- Chỉ trả contact HR mà HR tự công khai (zalo/telegram/linkedin/phone/email).
- Không trả `password_hash`, `google_id`, internal token, session hash.
- Log không chứa password/token/cookie.

## 12. Cấu hình production

`ProductionGuard` dừng ứng dụng nếu ở `APP_ENV=production` mà:

- `auth-service`: `AUTH_COOKIE_SECURE` không phải `true`, `INTERNAL_TOKEN` < 32 ký tự, `ADMIN_PASSWORD` < 12 ký tự (nếu set).
- `job-service`: `VISITOR_COOKIE_SECURE` không phải `true`, `INTERNAL_TOKEN` < 32 ký tự, thiếu cả `JWT_PUBLIC_KEY` và `AUTH_SERVICE_JWKS_URL`.

RSA key pair hiện sinh lúc khởi động (dev). Production cần key cố định/JWKS ổn định, nếu không restart auth-service sẽ invalidate toàn bộ token.

## 13. Health

- `GET /api/health` (cả 2 service) chạy `SELECT 1`; DB lỗi → `503` `health.db_unavailable`.
- Compose healthcheck dùng endpoint này.
- Không trả thông tin nội bộ (host, credential, stack trace) trong response.

## 14. Google OAuth

- Authorization code flow; token + userinfo lấy ở backend, không tin dữ liệu browser gửi.
- `state` ngẫu nhiên 32 byte, cookie HttpOnly TTL 300s, so sánh constant-time, dùng một lần.
- `google_id` unique (NULL allowed).
- User mới từ Google vẫn `PENDING`, cần Admin duyệt; Google không bypass duyệt.
- Chưa cấu hình credentials → `501`, không lộ chi tiết cấu hình.

## 15. Còn thiếu

- CORS tường minh cho frontend.
- CSP (cần biết asset thực tế trước khi đặt).
- mTLS giữa service.
- Distributed rate limiting.
- Audit log bảo mật (ai khoá HR, ai duyệt job).

## 16. CORS

Đã cấu hình tường minh trong `CorsConfig` của cả 2 service (`/api/**`):

- Allowlist từ `ALLOWED_ORIGINS` (mặc định dev `http://localhost:3000,http://localhost:3100`).
- Không bao giờ dùng `*`; `allowCredentials = true` vì auth dùng cookie.
- Method: `GET/POST/PATCH/PUT/DELETE/OPTIONS`; header: `Content-Type`, `X-Request-Id`;
  expose `X-Request-Id`. `X-Internal-Token` **không** nằm trong allowlist CORS
  (chỉ service-to-service, không bao giờ từ browser).
- Origin lạ bị Spring CORS từ chối (403), không trả `Access-Control-Allow-Origin`.
- CORS không thay thế CSRF: `RequestGuardFilter` vẫn kiểm Origin/Referer cho request thay đổi trạng thái.

## 17. CSP và header bảo mật

- API (cả 2 service) trả `Content-Security-Policy: default-src 'none'; frame-ancestors 'none';
  base-uri 'none'; form-action 'none'` — API chỉ trả JSON, không cần tài nguyên nào.
- Header được đặt **trước** filter chain để cả response 4xx/5xx đều có.
- Kèm `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy`,
  `Permissions-Policy`, HSTS khi bật.
- CSP cho **frontend** chưa đặt ở Nginx: Next.js dùng inline script (JSON-LD, bootstrap) nên CSP strict
  cần nonce/hash. Sẽ làm cùng lúc với nonce middleware, tránh làm hỏng trang.

## 17a. Giới hạn request body

- `RequestBodySizeFilter` chặn body > 1 MB (413 `http_413`), kiểm tra `Content-Length`
  và bọc stream cho request chunked.
- Tomcat chỉ áp `max-http-form-post-size` cho form, nên filter này là lớp thực thi cho JSON.
- `server.error.include-message=never`, `include-stacktrace=never` — lỗi mặc định không lộ chi tiết.
- Nginx đặt `client_max_body_size 2m` làm backstop, để app trả JSON 413 (1 MB) cho client thay vì HTML của Nginx.

## 18. Quản lý khoá JWT

- Dev: nếu không có `JWT_PRIVATE_KEY`, auth-service sinh key tạm và log cảnh báo; restart sẽ invalidate token.
- Production: **bắt buộc** `JWT_PRIVATE_KEY` (base64 PKCS#8) — thiếu thì app dừng khởi động.
- Public key suy ra từ private key; JWKS trả `kid` = `JWT_KEY_ID`.
- Chỉ auth-service giữ private key; job-service chỉ đọc JWKS (cache 300s).
- **Rotate key**: đổi `JWT_PRIVATE_KEY` + **đổi `JWT_KEY_ID`**. Nếu giữ nguyên `kid`, job-service có thể
  còn cache key cũ → verify fail tạm thời. Đổi kid để JWKS trả key mới ngay.
- Không commit private key; chỉ đặt trong `.env.production` (chmod 600) hoặc secret manager.

## 19. mTLS giữa service

`X-Internal-Token` là biện pháp phase 1; so sánh bằng `MessageDigest.isEqual` (constant-time),
token rỗng luôn bị từ chối. Khi chạy nhiều service:
- mTLS giữa auth-service ↔ job-service (hoặc service mesh).
- Token nội bộ vẫn giữ như lớp phòng thủ thứ hai.

## 20. Actuator và gateway

- Actuator chỉ bind trong mạng nội bộ; gateway trả `404` cho `/actuator/**`.
- Không expose `/actuator/env`, `/actuator/heapdump`, `/actuator/loggers` ra ngoài.
- `X-Request-Id` chỉ nhận ký tự an toàn (`[A-Za-z0-9._-]{1,64}`), tránh log injection.
- Nginx production cần `server_tokens off` và chỉ tin `X-Forwarded-For` do chính Nginx ghi.
