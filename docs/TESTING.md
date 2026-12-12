# Testing

Tài liệu này mô tả cách chạy test, những gì CI chạy và cách đọc kết quả.

## 1. Nguyên tắc

- **Không nói "BUILD SUCCESS" là nghiệp vụ đúng.** Kết quả test mới là bằng chứng.
- Mỗi service có test riêng; chạy độc lập, không cần chạy compose.
- Test tích hợp dùng **Testcontainers PostgreSQL** → Docker phải đang chạy.
- Không dùng H2 thay PostgreSQL: `ILIKE`, enum/check constraint, JSONB và Flyway khác nhau giữa H2 và Postgres.
- Test dùng database riêng do Testcontainers tạo; Flyway chạy migration ngay trong test.
- Mỗi test nên dọn dữ liệu ở `@BeforeEach` (`JobTestData.clean()` hoặc tương đương) để không phụ thuộc thứ tự chạy.

## 2. Các loại test

| Loại | Công cụ | Ví dụ trong repo |
|---|---|---|
| Unit | JUnit 5 | `RateLimiterTest` (fixed-window) |
| Integration API | `@SpringBootTest` + `@AutoConfigureMockMvc` + Testcontainers | `AuthLoginIntegrationTest`, `JobQueryIntegrationTest` |
| Service/DB | Cùng context integration, gọi JdbcTemplate để assert | `ProjectionOutboxIntegrationTest`, `AdminJobApiIntegrationTest` |
| Security | Mint JWT trong test, kiểm tra 401/403/signature/expiry | `HrJobApiIntegrationTest` |

Test files là một phần của repository và **được CI chạy**. Không có test nào bị loại khỏi Git.

## 3. Chạy local

Yêu cầu: Docker Engine đang chạy (`docker ps` phải trả về không lỗi).

```bash
# Auth Service
cd ~/projects/remote-job-platform/services/auth-service
./mvnw test

# Job Service
cd ~/projects/remote-job-platform/services/job-service
./mvnw test
```

Chạy một test cụ thể:

```bash
./mvnw -Dtest=AuthLoginIntegrationTest test
./mvnw -Dtest=HrJobApiIntegrationTest test
```

Xem báo cáo:

```bash
ls target/surefire-reports/
grep -h "Tests run" target/surefire-reports/*.txt
```

## 4. CI

File: `.github/workflows/ci.yml`

- Trigger: push / pull_request vào `main`.
- 2 job song song: `auth-service`, `job-service`.
- Môi trường: `ubuntu-latest`, Java 21 Temurin, cache Maven.
- Lệnh: `./mvnw -B verify` trong từng thư mục service.
- Docker có sẵn trên runner GitHub → Testcontainers chạy được.
- Job nào fail thì PR fail; không tự động merge.
- Toàn bộ test files nằm trong repo nên CI phủ đúng những gì chạy local.

Số lượng test không ghi cố định trong docs để tránh lỗi thời; luôn đọc kết quả CI/surefire reports.

## 5. Những gì test đang phủ

**auth-service**
- Đăng ký: email lowercase, duplicate 409, validation 422, Argon2id hash.
- Login/refresh/logout: cookie HttpOnly, rotate refresh, revoke, session hết hạn.
- `me`: token sai/hết hạn, user blocked.
- Admin: list/filter HR, approve/block/unblock, 202/200, thu hồi session.
- HR profile: full-snapshot contacts, replace thay vì append, no-op không tăng version.
- Projection outbox: ghi sau commit, backoff, snapshot thay thế.
- Rate limit: giới hạn, key độc lập, reset theo window.
- Change password: verify mật khẩu cũ, chặn trùng, thu hồi session.

**job-service**
- Public jobs: visibility (approved/chưa hết hạn/HR ACTIVE), filter, sort, pagination.
- Job detail: contacts, view dedup 24h, visitor cookie, 404.
- Internal sync: idempotency, version conflict, stale version, replace outbox.
- HR job API: JWT verify, ownership, create/update/submit/close/delete, substantive edit → pending.
- Admin job API: approve/reject/hide/unhide/delete, filter, 405/404/422.
- Stats & expiration: đếm 7 trạng thái, scheduler `approved → expired`.

## 6. Chưa có test

- Chưa có e2e chạy xuyên 2 service (sẽ ở Bước 7).
- Chưa test Google OAuth (chưa triển khai).
- Chưa test tải/cross-service latency.
- Chưa test trên production config (cookie secure, stable key/JWKS).

## 7. Quy ước báo cáo

Khi báo cáo kết quả, ghi rõ:

```text
Lệnh: ./mvnw test
Thư mục: services/auth-service
EXIT: 0
Kết quả: X tests, 0 failures, 0 errors
Nguồn: target/surefire-reports/*.txt
```

Không viết "đã test" nếu chưa chạy lệnh.
