
# Remote Job Platform

A Microservices-based job recruitment platform built with Java and Spring Boot.

## Architecture

Đã triển khai:

- **Auth Service** (`:8081`) — đăng ký/đăng nhập, JWT RS256 + JWKS, refresh session, hồ sơ HR, Admin quản lý HR
- **Job Service** (`:8080`) — job public (list/detail), catalog, HR quản lý job, Admin moderation, projection HR, chatbot `/api/chat`
- **Chatbot** (local) — frontend gốc `remote-it-job` với ChatWidget kiểu Messenger + backend trong
  `job-service`; RAG có comparison intent + prompt profiles LOCAL/EXTERNAL; Admin AI settings
  (`/admin/ai`) cấu hình Ollama/OpenAI/DeepSeek/Gemini/custom và API key mã hoá trong DB; không deploy VPS

Định hướng thêm (chưa làm): Company, Application, Notification, Search.

## Technology Stack

- Java 21, Spring Boot 4.2.0 (Spring MVC, Spring Data JPA, Hibernate 7)
- PostgreSQL 16 + Flyway
- JWT RS256 (Nimbus) + JWKS, Argon2id, refresh session
- Google OAuth (authorization code flow)
- Docker Compose (local), Testcontainers (test), GitHub Actions (CI)
- Maven Wrapper
- Frontend: Next.js 16 + React 19 + TypeScript + Tailwind CSS 4 + TanStack Query + next-intl
  (public/auth/HR/Admin + ChatWidget)

## Chạy nhanh bằng Docker Compose

```bash
cd infrastructure
cp .env.example .env      # điền POSTGRES_PASSWORD và INTERNAL_TOKEN
docker compose up -d --build
```

Kiểm tra:

```bash
curl -s http://localhost:8080/api/jobs/health
curl -s http://localhost:8081/api/auth/jwks
```

Chi tiết biến môi trường, migration, reset dữ liệu, xử lý sự cố: xem [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md).

## Frontend

```bash
cd frontend
cp .env.example .env.local
npm install
npm run dev        # http://localhost:3000
```

Giao diện gốc của `remote-it-job`: danh sách/chi tiết việc làm, đăng nhập/đăng ký HR,
khu vực HR/Admin (gồm `/admin/ai` cài đặt model AI và `/admin/chat-history` xem lịch sử chat)
và ChatWidget trợ lý việc làm (lịch sử lưu DB, không dùng localStorage). Cấu hình
`JOB_API_URL`/`AUTH_API_URL` trong `frontend/.env.local` (mặc định `:8080`/`:8081`).
Backend chat lấy cấu hình provider từ DB (Admin AI settings) → fallback `CHAT_*` trong `.env`
(với `CHAT_PROVIDER`, `CHAT_SETTINGS_ENC_KEY`). Xem chi tiết `docs/CHATBOT.md`.
Chi tiết: [`frontend/README.md`](frontend/README.md).

## Chạy test

```bash
cd services/job-service && ./mvnw test
cd services/auth-service && ./mvnw test
cd frontend && npm test && npm run build
```

Test tích hợp dùng Testcontainers nên cần Docker đang chạy.

## Documentation

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — kiến trúc
- [`docs/API_CONTRACTS.md`](docs/API_CONTRACTS.md) — contract API
- [`docs/DECISIONS.md`](docs/DECISIONS.md) — quyết định kiến trúc
- [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md) — chạy local bằng Docker
- [`docs/TESTING.md`](docs/TESTING.md) — test layers, CI, cách đọc kết quả
- [`docs/OBSERVABILITY.md`](docs/OBSERVABILITY.md) — metrics, Prometheus/Grafana, alert
- [`docs/CHATBOT.md`](docs/CHATBOT.md) — chatbot local, RAG so sánh, prompt profiles, Admin AI settings, Ollama Windows, widget, lịch sử chat lưu DB và trang Admin xem lại
- [`docs/PROJECT_STATE.md`](docs/PROJECT_STATE.md) — trạng thái hiện tại
- [`docs/DATABASE_SCHEMA.md`](docs/DATABASE_SCHEMA.md) — bảng, constraint, index
- [`docs/PROJECT_MAP.md`](docs/PROJECT_MAP.md) — bản đồ mã nguồn
- [`CONTRIBUTING.md`](CONTRIBUTING.md) — quy ước nhánh, commit, PR

## Development Environment

- Ubuntu 24.04 trên WSL2
- Maven Wrapper (`./mvnw`)
