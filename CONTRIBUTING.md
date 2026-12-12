# Contributing

Quy ước làm việc trong repository này. Mục tiêu: thay đổi nhỏ, review được, không phá dữ liệu.

## 1. Trước khi code

- Xác định đang sửa service nào (`auth-service` hay `job-service`).
- Chạy `git status` — không ghi đè thay đổi chưa commit của người khác.
- Đọc `docs/ARCHITECTURE.md` và phần contract liên quan trong `docs/API_CONTRACTS.md`.
- Nếu thay đổi ảnh hưởng API/data: cập nhật contract trước khi code.

## 2. Nhánh

- `main` là nhánh ổn định, CI phải xanh.
- Nhánh tính năng: `feat/<mô-tả-ngắn>`, sửa lỗi: `fix/<mô-tả-ngắn>`.
- Không commit trực tiếp lên `main` khi có nhiều người làm.

## 3. Commit

Conventional Commits:

```text
feat(job-service): add admin catalog management
fix(auth-service): revoke sessions on password change
chore(infra): add docker compose stack
docs: describe projection outbox
test: track service test suites
```

- Tiêu đề ≤ 72 ký tự, tiếng Anh, không dấu chấm cuối.
- Body nêu **vì sao**, không chỉ **cái gì**.
- Kết thúc bằng trailer:

```text
AI-Assisted: OpenCode
```

- Không commit secret, `.env`, `target/`, file log.

## 4. Trước khi mở PR

1. `./mvnw -B verify` trong service bị ảnh hưởng (và service còn lại nếu sửa contract).
2. Cập nhật docs liên quan: `API_CONTRACTS`, `DECISIONS`, `PROJECT_STATE`.
3. `git diff` — không có thay đổi ngoài phạm vi.
4. Không có `System.out`, log chứa password/token/cookie.

## 5. Checklist review

- [ ] Endpoint mới có contract + test
- [ ] Migration mới (không sửa file cũ)
- [ ] Validate input ở DTO + nghiệp vụ ở service
- [ ] Phân quyền đúng (public/HR/Admin/internal)
- [ ] Không lộ dữ liệu nội bộ trong response
- [ ] Không thêm dependency/service mới khi chưa chứng minh cần
- [ ] CI xanh

## 6. Quy ước dữ liệu

- Không hard-delete dữ liệu đã được tham chiếu (category/tag/HR).
- Đổi schema → Flyway migration mới, có `downgrade`/rollback plan khi cần.
- Không chạy `drop`/`delete` trên môi trường có dữ liệu thật khi chưa được duyệt.

## 7. Quy ước API

- JSON `snake_case`.
- Lỗi theo envelope `{ "error": { "code", "message", "details" } }`.
- Thời gian ISO-8601 UTC.
- Phân trang: `items, page, page_size, total, total_pages`.
- Không breaking change im lặng: cập nhật `docs/API_CONTRACTS.md` và ghi chú ảnh hưởng frontend.

## 8. Báo cáo khi hoàn thành

- File đã tạo/sửa và lý do.
- Lệnh đã chạy, kết quả test thật (không suy đoán).
- Rủi ro còn lại và bước tiếp theo.
