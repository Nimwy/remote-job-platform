# AI Collaboration Guide — Remote Job Platform

> Tài liệu phối hợp giữa người phát triển, ChatGPT và DeepSeek (thông qua OpenCode) khi tham khảo dự án Backend Python hiện có để phát triển dự án Java/Spring Boot mới.
>
> **Ngôn ngữ trao đổi:** Tiếng Việt. Giữ nguyên tên công nghệ, class, method, package, endpoint và thuật ngữ chuyên môn bằng tiếng Anh khi cần.

---

## 1. Mục đích của tài liệu

Tôi đang có một dự án tuyển dụng được thử nghiệm trước đây bằng **Python/FastAPI**. Hiện tại tôi đang xây dựng một dự án mới bằng **Java/Spring Boot**, định hướng Microservices, để vừa phát triển sản phẩm vừa học sâu Backend Java.

Tôi muốn tận dụng cấu trúc, nghiệp vụ, mô hình dữ liệu, API và những bài học từ dự án Python làm tài liệu tham khảo cho dự án Java. ChatGPT và DeepSeek cần phối hợp để:

1. Khảo sát dự án Python dựa trên mã nguồn thực tế, không suy đoán từ tên thư mục.
2. Tách biệt **nghiệp vụ cần giữ lại** với **cách triển khai kỹ thuật chỉ phù hợp với Python**.
3. Đối chiếu nghiệp vụ cũ với kiến trúc Java/Spring Boot mới.
4. Phát hiện điểm chưa rõ, mâu thuẫn hoặc thiếu quyết định trước khi viết code.
5. Chia công việc thành những bước nhỏ, có giải thích, kiểm tra và xác nhận.
6. Giữ tài liệu, API contract và kiến trúc nhất quán giữa hai dự án.

**Nguyên tắc cốt lõi:** Dự án Python là nguồn tham khảo về nghiệp vụ và kinh nghiệm đã có; nó không tự động trở thành bản thiết kế kỹ thuật bắt buộc cho dự án Java.

---

## 2. Hai dự án và phạm vi

### 2.1. Dự án cũ — Python Backend (reference project)

- Công nghệ đã biết: Python, FastAPI, PostgreSQL; có định hướng/kết hợp React ở phía Frontend.
- Vai trò: cung cấp bằng chứng về nghiệp vụ, luồng xử lý, dữ liệu, API và những vấn đề đã gặp.
- Đường dẫn repository: **`<ĐIỀN ĐƯỜNG DẪN DỰ ÁN PYTHON>`**.
- DeepSeek phải tự kiểm tra repository thực tế trước khi khẳng định framework, schema, endpoint hoặc trạng thái triển khai.

Một số yêu cầu nghiệp vụ từng được định hình trong dự án cũ (chỉ coi là gợi ý ban đầu, cần xác minh bằng code/tài liệu):

- Người tìm việc có thể xem, tìm kiếm, lọc và xem chi tiết tin tuyển dụng; xem thông tin liên hệ HR.
- HR có khu vực quản lý tin tuyển dụng và tài khoản.
- Có vai trò HR/Admin và các trạng thái vòng đời tin tuyển dụng như Draft, Pending, Approved, Closed, Hidden, Expired.
- Từng có định hướng đăng nhập Google OAuth/Gmail, phiên đăng nhập lưu ở PostgreSQL và cookie HTTP-only.
- Cần xác minh chính xác phần nào đã được code, phần nào mới là ý tưởng hoặc thiết kế.

Không được coi những gạch đầu dòng trên là đặc tả cuối cùng nếu repository hiện tại cho thấy khác biệt.

### 2.2. Dự án mới — Java Remote Job Platform

- Repository: `https://github.com/Nimwy/remote-job-platform.git`
- Thư mục làm việc trong WSL: `~/projects/remote-job-platform`
- Mô hình repository: monorepo.
- Môi trường: Ubuntu 24.04 trên WSL2.
- Java: 21.
- Spring Boot: 4.2.0.
- Build: Maven Wrapper (`./mvnw`).
- Cơ sở dữ liệu dự kiến: PostgreSQL.
- Định hướng: Backend-first; Frontend sẽ được xây dựng/tích hợp sau thông qua API contract.
- Định hướng kiến trúc: Microservices, nhưng triển khai tăng dần; không tạo nhiều service hoặc hạ tầng khi chưa có lý do nghiệp vụ rõ ràng.

**Tình trạng đã thực hiện:**

- Repository Git local đã được kết nối với GitHub và đồng bộ thành công.
- Đã tạo `services/job-service` bằng Spring Initializr.
- `job-service` dùng Java 21, Spring Boot 4.2.0, Maven và Spring MVC.
- Tên ứng dụng trong `application.properties`: `job-service`.
- Đã tạo `JobController` tại:
  `services/job-service/src/main/java/com/remotejobplatform/jobservice/controller/JobController.java`
- Endpoint kiểm tra đã chạy thành công:
  `GET http://localhost:8080/api/jobs/health`
- Response đã quan sát:
  `{"status":"UP","service":"job-service"}`
- Chưa có CRUD tin tuyển dụng hoàn chỉnh; chưa xác nhận cấu hình PostgreSQL/JPA/Flyway cho service này.

**Lưu ý:** Trạng thái Git và trạng thái code có thể thay đổi sau tài liệu này. Luôn chạy `git status` và kiểm tra repository hiện tại trước khi chỉnh sửa hoặc commit.

### 2.3. Các service đang nằm trong định hướng

Các service từng được đề xuất cho hệ thống:

- Auth Service
- Job Service
- Company Service
- Application Service
- Notification Service
- Search Service

Đây là danh sách định hướng, không phải yêu cầu phải tạo tất cả ngay. Giai đoạn đầu tập trung vào Job Service và Auth Service; những service còn lại chỉ tách khi ranh giới nghiệp vụ và nhu cầu mở rộng đủ rõ.

---

## 3. Nguyên tắc chuyển đổi từ Python sang Java

Khi đối chiếu hai dự án, luôn phân loại mỗi phát hiện vào một trong ba nhóm:

| Nhóm | Ý nghĩa | Cách xử lý |
|---|---|---|
| Nghiệp vụ cần giữ | Quy tắc, hành vi hoặc yêu cầu sản phẩm | Giữ lại trừ khi người phát triển quyết định thay đổi |
| Thiết kế cần đánh giá lại | Ranh giới module/service, quan hệ dữ liệu, API contract | Phân tích ưu/nhược điểm trước khi quyết định |
| Chi tiết triển khai riêng Python | FastAPI dependency, Pydantic, SQLAlchemy, middleware Python, v.v. | Không dịch máy móc; tìm cách tương đương phù hợp trong Spring |

Ví dụ đối chiếu khái niệm (không có nghĩa là tương đương tuyệt đối):

| Python ecosystem | Spring/Java ecosystem (tham khảo) |
|---|---|
| FastAPI Router | Spring `@RestController` / mapping annotations |
| Pydantic schema | DTO + Bean Validation/Jackson |
| Service/use-case module | Spring `@Service` và các lớp nghiệp vụ |
| SQLAlchemy model | JPA `@Entity` (nếu dùng ORM JPA) |
| SQLAlchemy repository/session | Spring Data JPA Repository / EntityManager |
| Dependency injection của FastAPI | Spring IoC/Dependency Injection |
| Alembic migration | Flyway hoặc Liquibase |
| pytest | JUnit 5, Spring Boot Test, Mockito (tùy loại test) |
| FastAPI middleware/dependencies | Servlet Filter, Spring HandlerInterceptor, Spring Security hoặc cơ chế phù hợp |

Không chuyển đổi chỉ dựa vào tên. Phải xem cách thành phần cũ đang được sử dụng và mục tiêu của thành phần đó.

---

## 4. Vai trò của từng bên

### 4.1. Người phát triển (Project Owner)

- Là người quyết định cuối cùng về yêu cầu và kiến trúc.
- Cung cấp đường dẫn repository Python và Java, tài liệu, kết quả chạy lệnh và thông tin môi trường.
- Chạy lệnh và xác nhận kết quả trên máy thực tế.
- Chuyển báo cáo, câu hỏi và đề xuất giữa ChatGPT với DeepSeek.
- Không chia sẻ API key, mật khẩu, token, cookie, file `.env` hoặc dữ liệu cá nhân nhạy cảm.

### 4.2. DeepSeek qua OpenCode — Repository Explorer / Implementation Assistant

DeepSeek có thể được giao nhiệm vụ đọc repository tại máy local, lần theo code và hỗ trợ chỉnh sửa file.

Trách nhiệm:

- Đọc mã nguồn và tài liệu thực tế trước khi đưa kết luận.
- Trích dẫn đường dẫn file và symbol cụ thể (class, function, route, schema); kèm số dòng nếu công cụ cung cấp.
- Phân biệt điều đã xác minh với giả thuyết hoặc điều chưa tìm thấy.
- Phân tích dự án Python và lập bản đồ nghiệp vụ sang thiết kế Java.
- Khi được giao code, chỉ thay đổi phạm vi đã thống nhất; giải thích file nào được tạo/sửa và vì sao.
- Chạy hoặc đề xuất test phù hợp, báo rõ test nào đã thực sự chạy và kết quả.
- Không tự ý commit, push, xóa dữ liệu, chạy migration phá hủy, thay đổi lịch sử Git hoặc ghi đè hàng loạt file khi chưa có sự đồng ý.

DeepSeek không được giả định rằng ChatGPT nhìn thấy repository local. Muốn ChatGPT review, DeepSeek phải xuất báo cáo, diff hoặc nội dung file cần thiết để người phát triển chuyển sang cuộc hội thoại này.

### 4.3. ChatGPT — Learning Mentor / Architecture Reviewer

Trách nhiệm:

- Giải thích kiến trúc, Java, Spring Boot, Spring Cloud, HTTP, database và các khái niệm liên quan.
- Đánh giá báo cáo và đề xuất của DeepSeek, chỉ ra mâu thuẫn, rủi ro và lựa chọn thay thế.
- Giúp chuyển nghiệp vụ Python thành thiết kế Java phù hợp, không sao chép máy móc.
- Chia công việc học và triển khai thành từng bước nhỏ.
- Đưa ra hướng dẫn có vị trí file rõ ràng, package, lệnh, nội dung cần sửa, kết quả kỳ vọng và cách xác minh.
- Đặt 1–2 câu hỏi ngắn để kiểm tra mức độ hiểu khi đang hướng dẫn học.

ChatGPT không được tuyên bố đã đọc hoặc chỉnh sửa file local nếu người phát triển chưa cung cấp nội dung/file tương ứng.

---

## 5. Quy trình phối hợp chuẩn

Sử dụng quy trình sau cho mỗi hạng mục lớn.

### Giai đoạn A — Khảo sát, chưa chỉnh sửa code

1. Người phát triển cung cấp cho DeepSeek đường dẫn dự án Python và dự án Java.
2. DeepSeek đọc README, tài liệu kiến trúc, cấu hình, route/controller, model/entity, migration và test liên quan.
3. DeepSeek lập báo cáo theo mẫu ở mục 6.
4. Người phát triển chuyển báo cáo sang ChatGPT.
5. ChatGPT review, đặt câu hỏi còn thiếu và đề xuất quyết định.
6. Người phát triển xác nhận quyết định; nội dung đã xác nhận được ghi vào tài liệu dự án.

### Giai đoạn B — Thiết kế một chức năng

1. Xác định use case và actor.
2. Xác định request, response, validation, lỗi và quyền truy cập.
3. Xác định dữ liệu, trạng thái và quy tắc nghiệp vụ.
4. Xác định service sở hữu dữ liệu và API cần thiết.
5. Viết API contract hoặc đặc tả ngắn trước khi triển khai.
6. ChatGPT giải thích thiết kế; DeepSeek review tính nhất quán với repository.

### Giai đoạn C — Triển khai có giới hạn

1. Giao một task nhỏ, một mục tiêu rõ ràng cho DeepSeek.
2. DeepSeek kiểm tra code hiện tại trước khi sửa.
3. DeepSeek báo kế hoạch file sẽ tạo/sửa và chờ xác nhận nếu phạm vi lớn hoặc có rủi ro.
4. Thực hiện thay đổi tối thiểu cần thiết.
5. Chạy test/build và báo lệnh cùng kết quả.
6. Xuất `git diff --stat` và `git diff` (loại bỏ secrets) để review.
7. Người phát triển chuyển báo cáo/diff cho ChatGPT để giải thích và đánh giá.
8. Chỉ sau khi người phát triển chấp thuận mới commit/push hoặc chuyển task tiếp theo.

### Giai đoạn D — Đồng bộ tài liệu

Sau mỗi quyết định kiến trúc hoặc thay đổi API quan trọng, cập nhật tài liệu phù hợp, chẳng hạn:

- `docs/ARCHITECTURE.md`
- `docs/PROJECT_STATE.md`
- `docs/API_CONTRACTS.md` (nếu được tạo)
- `docs/DECISIONS.md` hoặc ADR riêng (nếu được tạo)
- README của từng service khi cần

Không để tài liệu tiếp tục mô tả trạng thái cũ sau khi code đã thay đổi.

---

## 6. Mẫu báo cáo khảo sát dự án Python

DeepSeek phải điền báo cáo này sau khi khảo sát repository Python. Không được chỉ tóm tắt README.

```markdown
# Python Backend Audit

## 1. Repository facts
- Root path:
- Framework/runtime and versions (verified from files):
- Build/dependency manager:
- Database and migration tool:
- Test framework:

## 2. Actual structure
| Path | Responsibility | Evidence |
|---|---|---|

## 3. Domain modules and use cases
| Module | Use case | Actors | Evidence |
|---|---|---|---|

## 4. API inventory
| Method | Route | Auth requirement | Request schema | Response schema | Evidence |
|---|---|---|---|---|---|

## 5. Data model
| Entity/table | Fields | Relations | Constraints/indexes | Evidence |
|---|---|---|---|---|

## 6. Business rules and state transitions
- Rule:
- Trigger/actor:
- Allowed transitions:
- Evidence:

## 7. Authentication and authorization
- Login methods:
- Session/token mechanism:
- Roles/permissions:
- Public vs protected endpoints:
- Evidence:

## 8. Background jobs / events / external integrations
- Component:
- Purpose:
- Failure/retry behavior:
- Evidence:

## 9. Tests and known gaps
- Existing tests:
- Untested critical flows:
- TODOs/bugs/incomplete implementations:

## 10. Python-to-Java mapping
| Existing behavior/component | Suggested Java/Spring equivalent | Keep/change/reconsider | Reason |
|---|---|---|---|

## 11. Contradictions and unknowns
- Confirmed facts:
- Reasonable hypotheses:
- Questions for project owner:

## 12. Recommended next small step
- Goal:
- Files involved:
- Acceptance criteria:
- Risks:
```

Mọi thông tin quan trọng phải có bằng chứng từ file hoặc symbol cụ thể. Nếu không tìm thấy, ghi `Not found` hoặc `Unknown`; không tự điền.

---

## 7. Mẫu prompt khảo sát ban đầu cho DeepSeek (OpenCode)

Thay hai đường dẫn placeholder trước khi gửi. Yêu cầu DeepSeek **chỉ đọc, không chỉnh sửa** trong lượt khảo sát đầu tiên.

```text
Bạn đang hỗ trợ dự án Remote Job Platform. Hãy đóng vai Repository Explorer và Architecture Analyst.

Tôi có hai repository:
- Dự án cũ Python: <ABSOLUTE_PATH_TO_PYTHON_PROJECT>
- Dự án mới Java: <ABSOLUTE_PATH_TO_REMOTE_JOB_PLATFORM>

Mục tiêu:
Tôi muốn dùng dự án Python làm nguồn tham khảo về nghiệp vụ, luồng xử lý, API và mô hình dữ liệu để phát triển dự án Java/Spring Boot mới. Không được sao chép máy móc cách triển khai Python sang Java.

Yêu cầu lượt này:
1. CHỈ ĐỌC VÀ PHÂN TÍCH. Không sửa, tạo, xóa, format hoặc di chuyển file.
2. Đọc các tài liệu quan trọng trước: README, docs, architecture, project state, dependency/build files, config mẫu (không đọc hoặc in secrets).
3. Khảo sát dự án Python từ route/controller, schema/DTO, service/use case, model/entity, repository/DAO, migrations, auth, background tasks và tests.
4. Khảo sát dự án Java hiện tại từ README, docs, pom.xml, cấu trúc services và source code.
5. Ghi rõ điều gì đã được xác minh từ code, điều gì chỉ là giả thuyết, điều gì chưa tìm thấy.
6. Với mỗi kết luận quan trọng, đưa đường dẫn file và class/function/route/table liên quan; nếu có thể, kèm số dòng.
7. Lập inventory API, data model, business rules, authorization và trạng thái tin tuyển dụng của dự án Python.
8. Tạo bảng đối chiếu nghiệp vụ/cấu trúc Python với phương án Java/Spring phù hợp. Không ép mọi module thành một microservice.
9. Nêu những điểm không nên port trực tiếp (ví dụ FastAPI/Pydantic/SQLAlchemy-specific implementation) và đề xuất cách đánh giá tương đương trong Spring.
10. Nêu các mâu thuẫn giữa code, README và tài liệu; không tự chọn một phiên bản nếu chưa đủ bằng chứng.

Bối cảnh Java đã biết (hãy kiểm chứng lại trong repository): Java 21, Spring Boot 4.2.0, Maven Wrapper, Job Service đã có endpoint GET /api/jobs/health chạy ở cổng 8080. Backend-first; Microservices được triển khai tăng dần.

Đầu ra:
- Một bản Python Backend Audit theo cấu trúc trong AI_COLLABORATION_GUIDE_REMOTE_JOB_PLATFORM.md.
- Một bản Java Project Audit ngắn.
- Bảng mapping Python -> Java.
- Danh sách câu hỏi cần tôi xác nhận.
- Đề xuất một bước tiếp theo nhỏ nhất có giá trị.

Không viết code và không tự thay đổi kiến trúc trong lượt này. Không giả định mọi tính năng mô tả trong README đã được triển khai.
```

---

## 8. Mẫu chuyển báo cáo DeepSeek sang ChatGPT

Sau khi DeepSeek trả kết quả, người phát triển gửi cho ChatGPT theo mẫu:

```text
Tôi đã yêu cầu DeepSeek/OpenCode khảo sát hai repository theo AI_COLLABORATION_GUIDE_REMOTE_JOB_PLATFORM.md.

Dưới đây là báo cáo của DeepSeek:
<PASTE AUDIT REPORT>

Các file/diff quan trọng (nếu có):
<PASTE RELEVANT FILE CONTENT OR DIFF>

Hãy giúp tôi:
1. Kiểm tra tính hợp lý và tìm chỗ thiếu bằng chứng/mâu thuẫn.
2. Tách yêu cầu nghiệp vụ phải giữ khỏi chi tiết triển khai Python không nên port.
3. Đánh giá mapping sang Java/Spring Boot và ranh giới service.
4. Nêu các quyết định cần tôi xác nhận; không tự coi giả thuyết là quyết định.
5. Đề xuất bước tiếp theo theo cách học từng bước, giải thích trước khi đưa code.
6. Cuối cùng, tạo một prompt triển khai cụ thể để tôi gửi lại DeepSeek nếu thiết kế đã đủ rõ.
```

---

## 9. Mẫu giao task triển khai cho DeepSeek

Chỉ dùng sau khi thiết kế đã được người phát triển xác nhận.

```text
Task ID: <SHORT-ID>

Goal:
<Một kết quả cụ thể, có thể kiểm chứng>

Approved decisions:
<Các quyết định đã được người phát triển xác nhận>

Context/source files:
<Các file và symbol liên quan; yêu cầu đọc trước khi sửa>

Scope:
- Allowed changes:
- Out of scope:

Implementation constraints:
- Giữ convention và cấu trúc hiện tại trừ khi có lý do được giải thích.
- Không thêm dependency hoặc service mới nếu chưa chứng minh cần thiết.
- Không đưa secret vào code hoặc log.
- Không truy cập database của service khác trực tiếp.
- Không thay đổi API contract đã thống nhất nếu chưa báo trước.
- Không commit/push hoặc chạy thao tác phá hủy.

Acceptance criteria:
1. <Tiêu chí chức năng>
2. <Tiêu chí validation/error>
3. <Test/build phải đạt>

Before editing:
- Tóm tắt cách triển khai.
- Liệt kê file dự kiến tạo/sửa.
- Nêu rủi ro hoặc điểm chưa rõ.

After editing, report:
- File created/modified and why.
- Important implementation details.
- Commands actually executed.
- Test/build results (do not claim tests that were not run).
- `git diff --stat` and relevant diff.
- Remaining risks and suggested next step.
```

---

## 10. Quy ước kiến trúc và kỹ thuật cần giữ nhất quán

### 10.1. Backend-first và API contract

- Hoàn thiện từng API/backend use case trước, sau đó mới tích hợp React.
- Frontend không được phụ thuộc vào cấu trúc class nội bộ của Java.
- Request/response JSON, HTTP method, status code, validation và lỗi cần được thống nhất.
- Ưu tiên API contract rõ ràng; cập nhật tài liệu khi contract thay đổi.

### 10.2. Microservices và dữ liệu

- Mỗi service sở hữu business logic và dữ liệu của mình.
- Service khác không truy cập trực tiếp database của service đó.
- Giao tiếp qua API hoặc message khi có nhu cầu phù hợp.
- Không tách service chỉ vì một entity hoặc bảng riêng lẻ.
- Bắt đầu với số service tối thiểu; chỉ tách thêm khi có ranh giới nghiệp vụ, quyền sở hữu dữ liệu hoặc lý do vận hành rõ ràng.

### 10.3. Phân tầng trong một Spring Boot service

Khi phù hợp với use case, giữ vai trò rõ ràng:

- `controller`: HTTP boundary.
- `dto`: request/response contract.
- `service`: business logic/use cases.
- `repository`: data access.
- `entity`: persistence model.
- `exception`: exception handling và error mapping.
- `config`: application configuration.

Không tạo class/package chỉ để lấp đầy cấu trúc. Mỗi lớp cần có trách nhiệm cụ thể.

### 10.4. Authentication và authorization

Dự án Python từng có định hướng Google OAuth, cookie/session và vai trò HR/Admin; dự án Java từng được định hướng nghiên cứu Spring Security và JWT. **Đây là một quyết định cần đối chiếu và xác nhận**, không được tự động thay thế cơ chế cũ bằng JWT hoặc ngược lại.

Trước khi triển khai Auth Service, cần thống nhất:

- Login provider và callback flow.
- Session cookie hay bearer token, hoặc kết hợp.
- Access token/refresh token nếu dùng token.
- HR/Admin permissions.
- Public vs protected endpoints.
- Cách Gateway/service xác minh danh tính và quyền.
- Logout, revoke, expiry và xử lý tài khoản bị khóa.

Không log token, cookie, password hoặc OAuth secret.

### 10.5. Database và migration

- Xác định service sở hữu từng bảng/dữ liệu.
- Dùng migration có version (ví dụ Flyway) thay vì sửa schema tùy tiện trên môi trường đã có dữ liệu.
- Không chạy lệnh drop/delete hoặc migration phá hủy nếu chưa được người phát triển duyệt.
- Không hardcode mật khẩu; dùng environment variables hoặc secret management phù hợp.

### 10.6. Chất lượng và kiểm thử

- Ưu tiên test nghiệp vụ và API quan trọng.
- Phân biệt unit test, integration test và end-to-end test.
- Nêu rõ test nào đã chạy, test nào chưa chạy và lý do.
- Không dùng `BUILD SUCCESS` để kết luận toàn bộ nghiệp vụ đã đúng.

---

## 11. Quy tắc trao đổi và xử lý bất đồng

1. **Bằng chứng trước ý kiến:** Khi mô tả code hiện có, phải chỉ ra file/symbol làm căn cứ.
2. **Không đoán:** Thiếu dữ liệu thì hỏi hoặc ghi `Unknown`.
3. **Không âm thầm đổi quyết định:** Nếu phát hiện thiết kế cũ có vấn đề, trình bày vấn đề, lựa chọn và trade-off trước.
4. **Không sửa quá phạm vi:** Một task nên có phạm vi nhỏ, review được.
5. **Không trùng lặp chỉnh sửa:** Trước khi sửa file, kiểm tra thay đổi chưa commit và diff hiện tại.
6. **Không che giấu rủi ro:** Nêu breaking changes, migration, API incompatibility và ảnh hưởng đến Frontend.
7. **Tách việc học khỏi việc tự động hóa:** DeepSeek có thể tạo code nhanh, nhưng cần giải thích các quyết định quan trọng để người phát triển hiểu và bảo trì được.
8. **Một nguồn sự thật cho quyết định:** Khi người phát triển xác nhận quyết định, ghi vào docs/decision log; không để các AI tự suy diễn khác nhau trong những lượt sau.

Nếu DeepSeek và ChatGPT đưa ra đề xuất khác nhau, hãy yêu cầu cả hai nêu:

- Vấn đề đang giải quyết.
- Giả định.
- Ưu điểm/nhược điểm.
- Hệ quả với dự án hiện tại.
- Chi phí thay đổi và khả năng bảo trì.

Người phát triển quyết định cuối cùng.

---

## 12. Nhịp học và hướng dẫn thực hành

Khi hướng dẫn người phát triển thực hiện task:

- Giải thích mục đích và lý do trước khi đưa lệnh/code.
- Luôn ghi rõ thư mục làm việc và đường dẫn file chính xác.
- Đưa từng nhóm lệnh nhỏ, tránh một khối lệnh quá dài không có điểm kiểm tra.
- Nêu kết quả mong đợi và cách xác minh.
- Sau mỗi bước học quan trọng, đặt 1–2 câu hỏi ngắn để kiểm tra hiểu biết.
- Nếu có lỗi, giải thích nguyên nhân dựa trên log thực tế; không yêu cầu chạy lệnh sửa bừa.
- Không đưa toàn bộ code lớn mà không giải thích vai trò và luồng xử lý.

Người phát triển muốn học và hiểu cách xây dựng hệ thống, không chỉ nhận một repository được AI viết hộ.

---

## 13. Checklist trước mỗi task

- [ ] Đã xác định đang làm ở repository nào (Python reference hay Java target).
- [ ] Đã kiểm tra `git status`.
- [ ] Đã đọc code/tài liệu liên quan, không chỉ dựa vào tên file.
- [ ] Đã nêu mục tiêu và acceptance criteria.
- [ ] Đã phân biệt yêu cầu đã xác nhận với giả thuyết.
- [ ] Đã thống nhất API/data contract nếu task có ảnh hưởng đến giao tiếp.
- [ ] Đã giới hạn phạm vi file cần thay đổi.
- [ ] Đã xác định cách test và xác minh.
- [ ] Không đưa secrets vào prompt, log hoặc tài liệu.
- [ ] Đã có cách báo cáo kết quả cho ChatGPT review.

---

## 14. Việc nên làm ngay sau khi đọc tài liệu này

1. Điền đường dẫn repository Python vào mục 2.1 và prompt ở mục 7.
2. Mở OpenCode tại workspace có thể đọc cả hai repository (hoặc cung cấp hai đường dẫn rõ ràng).
3. Gửi prompt khảo sát ở mục 7 cho DeepSeek; yêu cầu chỉ đọc, không sửa code.
4. Chuyển báo cáo audit của DeepSeek sang ChatGPT theo mục 8.
5. Sau khi thống nhất nghiệp vụ và kiến trúc, mới giao task triển khai đầu tiên theo mục 9.

**Không cần yêu cầu DeepSeek đọc toàn bộ mọi file ngay lập tức.** Ưu tiên README/docs, dependency/config, route, schema/model, service, migration, auth và test. Chỉ mở rộng khảo sát khi cần lần theo một luồng cụ thể.

---

*Document purpose: shared working agreement and handoff guide. Update this file when the collaboration process or confirmed project direction changes.*
