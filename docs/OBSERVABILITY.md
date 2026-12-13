# Observability

Mục tiêu: trả lời nhanh 3 câu hỏi — service có sống không, người dùng gặp lỗi gì, và luồng
nghiệp vụ (đăng nhập, đồng bộ projection, xem tin) có bất thường không.

## 1. Stack

```text
auth-service :8081 ─┐
                    ├─► Prometheus :9090 ─► Grafana :3001 (dashboard rjp-overview)
job-service  :8080 ─┘        │
                              └─► alerts.yml (ServiceDown, 5xx, p95, login failures)
```

- Metrics lấy từ Actuator + Micrometer Prometheus registry.
- Prometheus/Grafana nằm sau compose profile `observability`, không chạy mặc định.
- Chỉ bind `127.0.0.1` ở host; không mở qua Nginx.
- Gateway chặn `/actuator/**` (trả 404), nên Prometheus scrape trực tiếp service trong mạng nội bộ.

## 2. Chạy local

```bash
cd infrastructure
docker compose --profile observability up -d
```

| Thành phần | URL | Ghi chú |
|---|---|---|
| Prometheus | http://localhost:9090 | targets, query, rules |
| Grafana | http://localhost:3001 | `admin` / `GRAFANA_ADMIN_PASSWORD` (dev mặc định `admin`) |
| Auth metrics | http://localhost:8081/actuator/prometheus | chỉ trong máy |
| Job metrics | http://localhost:8080/actuator/prometheus | chỉ trong máy |

Dashboard `Remote Job Platform — Overview` (uid `rjp-overview`) được provision tự động.
Tắt stack observability: `docker compose --profile observability stop prometheus grafana`.

## 3. Metric nghiệp vụ

| Metric | Nhãn | Ý nghĩa |
|---|---|---|
| `auth_login_total` | `outcome=success\|invalid_credentials\|blocked\|error` | Kết quả đăng nhập mật khẩu |
| `auth_register_total` | `outcome=success\|rejected` | Kết quả đăng ký HR |
| `job_projection_sync_total` | `result=APPLIED\|NO_OP` | Kết quả đồng bộ HR profile sang Job Service |
| `job_views_total` | `result=counted\|deduplicated` | Lượt xem job được đếm / bị dedup 24h |

Metric chuẩn của Spring Boot cũng có sẵn:

- `http_server_requests_seconds_{count,bucket}` — request rate, p95, tỷ lệ 5xx.
- `jvm_memory_used_bytes`, `jvm_gc_*` — bộ nhớ/GC.
- `hikaricp_connections_active` — kết nối DB đang dùng.
- `process_uptime_seconds`, `system_cpu_usage`.

Mọi metric đều có nhãn `application="auth-service"` hoặc `application="job-service"`.
Prometheus thêm nhãn `job`/`instance` theo scrape config.

## 4. Truy vấn hữu ích

```promql
# Request/giây theo service
sum by (job) (rate(http_server_requests_seconds_count[5m]))

# p95 latency
histogram_quantile(0.95, sum by (job, le) (rate(http_server_requests_seconds_bucket[5m])))

# Tỷ lệ 5xx
sum by (job) (rate(http_server_requests_seconds_count{status=~"5.."}[5m]))
  / sum by (job) (rate(http_server_requests_seconds_count[5m]))

# Đăng nhập thất bại
sum by (outcome) (rate(auth_login_total{outcome!="success"}[5m]))

# Projection không apply (NO_OP) — có thể là retry trùng
sum(rate(job_projection_sync_total{result="NO_OP"}[5m]))
```

## 5. Alert rules

`infrastructure/observability/prometheus/alerts.yml`:

| Alert | Điều kiện | For |
|---|---|---|
| `ServiceDown` | `up == 0` | 2m |
| `HighHttp5xxRate` | tỷ lệ 5xx > 5% | 5m |
| `HighP95Latency` | p95 > 1s | 5m |
| `AuthLoginFailuresSpike` | > 5 lần fail/giây | 10m |

Prometheus chỉ đánh giá rule và hiển thị trạng thái. **Chưa có Alertmanager** — muốn gửi
Telegram/Slack/email cần thêm Alertmanager (hoặc Grafana alerting) ở bước sau.

## 6. Production

```bash
# .env.production phải có GRAFANA_ADMIN_PASSWORD
docker compose -f docker-compose.prod.yml --env-file .env.production \
  --profile observability up -d
```

- Prometheus retention 30 ngày (`promdata` volume).
- Grafana bắt buộc `GRAFANA_ADMIN_PASSWORD`; đăng ký tự do và anonymous đều tắt.
- Chỉ bind `127.0.0.1:9090` và `127.0.0.1:3001`; muốn xem từ xa dùng SSH tunnel:
  `ssh -L 3001:127.0.0.1:3001 user@server`.
- Không đưa Prometheus/Grafana vào Nginx public.

## 7. Chưa làm

- Distributed tracing (OpenTelemetry → Tempo/Jaeger). `X-Request-Id` đã có để correlate log;
  tracing là bước riêng vì cần thêm collector và lan truyền context qua HTTP client.
- Log aggregation (Loki/ELK).
- Alertmanager.
