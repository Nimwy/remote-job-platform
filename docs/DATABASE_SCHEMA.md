# Database Schema

Hai service sở hữu hai database riêng trong cùng một PostgreSQL instance (dev).
Không service nào đọc bảng của service kia; giao tiếp qua API.

```text
PostgreSQL 16
├── auth_service     (auth-service sở hữu)
└── job_service      (job-service sở hữu)
```

Schema do **Flyway** quản lý. Không sửa file migration đã chạy; tạo version mới.

---

## 1. auth_service

### ER

```mermaid
erDiagram
    USERS ||--o{ SESSIONS : has
    USERS ||--o{ USER_CONTACTS : has
    USERS ||--o| PROJECTION_OUTBOX : queues
```

### users (V1, V3, V5, V6, V7)

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| id | BIGINT identity | PK |
| role | VARCHAR(20) | NOT NULL, CHECK `HR|ADMIN` |
| name | VARCHAR(100) | NOT NULL |
| email | VARCHAR(255) | NOT NULL, UNIQUE |
| password_hash | VARCHAR(255) | NULL (NULL khi tạo bằng Google) |
| google_id | VARCHAR(255) | NULL, unique index có điều kiện |
| company_name | VARCHAR(150) | NULL |
| avatar | VARCHAR(255) | NULL |
| status | VARCHAR(20) | NOT NULL, CHECK `PENDING|ACTIVE|BLOCKING|BLOCKED|UNBLOCKING` |
| profile_version | BIGINT | NOT NULL, default 0 |
| created_at / updated_at | TIMESTAMPTZ | NOT NULL |

Index: `ix_users_status_role (status, role)`, `uq_users_google_id` (partial, `WHERE google_id IS NOT NULL`).

Quy ước:
- `email` normalize lowercase trước khi lưu.
- `profile_version` tăng mỗi khi payload projection đổi; **không** tăng khi ACK nội bộ.
- `BLOCKING`/`UNBLOCKING` là trạng thái chuyển tiếp chờ Job Service ACK.

### sessions (V2)

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| id | BIGINT identity | PK |
| user_id | BIGINT | NOT NULL, FK → users(id) ON DELETE CASCADE |
| token_hash | VARCHAR(64) | NOT NULL, UNIQUE (SHA-256 của refresh token) |
| created_at | TIMESTAMPTZ | NOT NULL |
| expires_at | TIMESTAMPTZ | NOT NULL |

Index: `ix_sessions_user_id`, `ix_sessions_expires_at`.

- Không lưu raw refresh token.
- Nhiều session/user; rotate khi refresh; xoá khi logout/khoá HR/đổi mật khẩu.

### user_contacts (V4)

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| id | BIGINT identity | PK |
| user_id | BIGINT | NOT NULL, FK → users(id) ON DELETE CASCADE |
| channel | VARCHAR(20) | NOT NULL, CHECK `zalo|telegram|linkedin|phone|email` |
| value | VARCHAR(255) | NOT NULL |
| created_at / updated_at | TIMESTAMPTZ | NOT NULL |

Unique `(user_id, channel)`; index `ix_user_contacts_user_id`.

### projection_outbox (V3)

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| id | BIGINT identity | PK |
| user_id | BIGINT | NOT NULL, FK → users(id) ON DELETE CASCADE, UNIQUE |
| profile_version | BIGINT | NOT NULL |
| company_name | VARCHAR(150) | NULL |
| account_status | VARCHAR(20) | NOT NULL, CHECK `ACTIVE|BLOCKED|PENDING` |
| status | VARCHAR(20) | NOT NULL, CHECK `PENDING|DONE` |
| attempts | INTEGER | NOT NULL, default 0 |
| last_error | TEXT | NULL |
| next_attempt_at | TIMESTAMPTZ | NOT NULL |
| created_at / updated_at | TIMESTAMPTZ | NOT NULL |

Index: `ix_projection_outbox_due (status, next_attempt_at)`.

- Một dòng/HR: snapshot mới **replace** dòng cũ (không tạo nhiều bản chờ).
- `account_status` là trạng thái **đích** gửi sang Job Service.

---

## 2. job_service

### ER

```mermaid
erDiagram
    HR_PROFILES ||--o{ HR_PROFILE_CONTACTS : has
    HR_PROFILES ||--o{ JOBS : owns
    CATEGORIES ||--o{ JOBS : classifies
    JOBS ||--o{ JOB_TAGS : has
    TAGS ||--o{ JOB_TAGS : used_by
    JOBS ||--o{ JOB_VIEWS : viewed
    CHAT_CONVERSATIONS ||--o{ CHAT_MESSAGES : has
```

### hr_profiles (V3)

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| hr_user_id | BIGINT | PK (external ID từ auth-service, **không** identity) |
| company_name | VARCHAR(150) | NOT NULL |
| account_status | VARCHAR(20) | NOT NULL, CHECK `ACTIVE|BLOCKED|PENDING` |
| profile_version | BIGINT | NOT NULL |
| synced_at | TIMESTAMPTZ | NOT NULL, default now() |

Projection read-only; auth-service là nguồn sự thật.

### hr_profile_contacts (V7)

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| id | BIGINT identity | PK |
| hr_user_id | BIGINT | NOT NULL, FK → hr_profiles ON DELETE CASCADE |
| channel | VARCHAR(20) | NOT NULL, CHECK như trên |
| value | VARCHAR(255) | NOT NULL |
| created_at / updated_at | TIMESTAMPTZ | NOT NULL |

Unique `(hr_user_id, channel)`; full snapshot khi sync.

### categories (V1)

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| id | BIGINT identity | PK |
| name | VARCHAR(100) | NOT NULL |
| slug | VARCHAR(120) | NOT NULL, UNIQUE |
| sort_order | INTEGER | NOT NULL, default 0 |
| is_active | BOOLEAN | NOT NULL, default true |

### tags (V2)

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| id | BIGINT identity | PK |
| name | VARCHAR(50) | NOT NULL |
| slug | VARCHAR(60) | NOT NULL, UNIQUE |
| is_active | BOOLEAN | NOT NULL, default true |

Không hard-delete khi đã được job tham chiếu → dùng `is_active = false`.

### jobs (V4)

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| id | BIGINT identity | PK |
| hr_user_id | BIGINT | NOT NULL, FK → hr_profiles(hr_user_id) RESTRICT |
| category_id | BIGINT | NOT NULL, FK → categories(id) RESTRICT |
| title | VARCHAR(200) | NOT NULL |
| slug | VARCHAR(220) | NOT NULL, UNIQUE |
| job_type | VARCHAR(20) | NOT NULL, CHECK `fulltime|parttime|freelance|contract` |
| location | VARCHAR(150) | NULL |
| timezone | VARCHAR(50) | NULL |
| salary_min / salary_max | NUMERIC(12,2) | NULL, CHECK min ≤ max |
| currency | VARCHAR(10) | NULL, CHECK `VND|USD|EUR|SGD|JPY|GBP` |
| description / requirements | TEXT | NOT NULL |
| status | VARCHAR(20) | NOT NULL, CHECK `draft|pending|approved|rejected|closed|hidden|expired` |
| rejection_reason | TEXT | NULL |
| views | INTEGER | NOT NULL, default 0, CHECK ≥ 0 |
| expires_at | TIMESTAMPTZ | NULL |
| created_at / updated_at | TIMESTAMPTZ | NOT NULL |

Index:
- `ix_jobs_status_created_at (status, created_at DESC)`
- `ix_jobs_category_status (category_id, status)`
- `ix_jobs_hr_status (hr_user_id, status)`
- `ix_jobs_expires_status (expires_at, status)`
- unique `uq_jobs_slug`

### job_tags (V5)

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| job_id | BIGINT | FK → jobs(id) ON DELETE CASCADE |
| tag_id | BIGINT | FK → tags(id) RESTRICT |

PK `(job_id, tag_id)`; index `ix_job_tags_tag_id (tag_id, job_id)` cho query theo tag và FK.

### job_views (V6)

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| id | BIGINT identity | PK |
| job_id | BIGINT | NOT NULL, FK → jobs(id) ON DELETE CASCADE |
| visitor_key | VARCHAR(64) | NOT NULL |
| viewed_at | TIMESTAMPTZ | NOT NULL, default now() |

Unique `(job_id, visitor_key)` → tối đa 1 view/job/visitor; dedup 24h dựa trên `viewed_at`.

### chat_settings (V8, V9)

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| id | INTEGER | PK, CHECK `id = 1` (một dòng cấu hình) |
| provider | VARCHAR(20) | NOT NULL, CHECK `ollama|openai|deepseek|gemini|custom` |
| base_url | VARCHAR(500) | NOT NULL |
| model | VARCHAR(200) | NOT NULL |
| api_key_encrypted | TEXT | NULL (AES-GCM, không lưu plaintext) |
| enabled | BOOLEAN | NOT NULL, default true |
| tool_calling_enabled | BOOLEAN | NOT NULL, default true (V9) |
| updated_at | TIMESTAMPTZ | NOT NULL, default now() |
| updated_by | BIGINT | NULL (admin user id) |

### chat_conversations (V10)

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| id | UUID | PK |
| locale | VARCHAR(10) | NULL |
| provider | VARCHAR(20) | NULL |
| model | VARCHAR(200) | NULL |
| prompt_profile | VARCHAR(20) | NULL (`LOCAL|EXTERNAL`) |
| message_count | INTEGER | NOT NULL, default 0, CHECK ≥ 0 |
| last_mode | VARCHAR(30) | NULL (`RAG|TOOL|FOLLOW_UP|DETAIL|COMPARISON|COUNT|STATS`) |
| last_degraded | BOOLEAN | NOT NULL, default false |
| created_at | TIMESTAMPTZ | NOT NULL, default now() |
| updated_at | TIMESTAMPTZ | NOT NULL, default now() |
| closed_at | TIMESTAMPTZ | NULL (set khi đủ giới hạn 100 message) |

Index: `idx_chat_conversations_updated_at (updated_at DESC)`, `idx_chat_conversations_created_at (created_at DESC)`.

- Hội thoại anonymous; id UUID cũng là giá trị cookie `rjp_chat_session` (HttpOnly, session cookie).
- Giới hạn `CHAT_MAX_CONVERSATION_MESSAGES` mặc định 100, clamp 2–100; đủ giới hạn → `closed_at` và lượt sau tạo conversation mới.

### chat_messages (V10)

| Cột | Kiểu | Ràng buộc |
|---|---|---|
| id | BIGINT identity | PK |
| conversation_id | UUID | NOT NULL, FK → chat_conversations(id) ON DELETE CASCADE |
| role | VARCHAR(20) | NOT NULL, CHECK `user|assistant` |
| content | TEXT | NOT NULL |
| citations | JSONB | NULL (assistant citations `[{id,title,url}]`) |
| provider | VARCHAR(20) | NULL |
| model | VARCHAR(200) | NULL |
| prompt_profile | VARCHAR(20) | NULL |
| locale | VARCHAR(10) | NULL |
| mode | VARCHAR(30) | NULL |
| degraded | BOOLEAN | NOT NULL, default false |
| latency_ms | INTEGER | NULL, CHECK ≥ 0 |
| system_prompt | TEXT | NULL (snapshot prompt thực tế đã gửi LLM) |
| tool_trace | JSONB | NULL (id/name/arguments/result đã cắt gọn) |
| request_meta | JSONB | NULL (`tool_calling_enabled`, `tool_used`, `tool_fallback`, `history_messages`, intent...) |
| created_at | TIMESTAMPTZ | NOT NULL, default now() |

Index: `idx_chat_messages_conversation_id (conversation_id, id)`, `idx_chat_messages_created_at (created_at DESC)`.

- Chỉ lưu API public/HR public; không lưu API key/token/IP thô.
- `GET /api/chat/history` chỉ trả role/content/citations/created_at; metadata đầy đủ chỉ qua Admin API (JWT ADMIN).
- Xoá conversation cascade xoá messages.

---

## 3. Quy ước chung

- Khóa chính: `BIGINT GENERATED BY DEFAULT AS IDENTITY` cho bảng do service tự tạo.
- ID từ service khác (`hr_user_id`, `hr_user_id` trong contacts) là external ID, không identity.
- Enum lưu VARCHAR + CHECK (dễ thêm giá trị bằng migration mới, tránh Postgres enum).
- Thời gian: `TIMESTAMPTZ`, JPA dùng `Instant`, JDBC timezone UTC.
- Tiền: `NUMERIC(12,2)` + `BigDecimal`.
- Không hard-delete dữ liệu đã được tham chiếu (category/tag/HR) → soft deactivate/status.

## 4. Kiểm tra schema

```bash
docker compose exec db psql -U "$POSTGRES_USER" -d job_service -c '\dt'
docker compose exec db psql -U "$POSTGRES_USER" -d auth_service \
  -c "select version, description, success from flyway_schema_history order by installed_rank;"
```
