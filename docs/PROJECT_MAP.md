# Project Map

Bản đồ mã nguồn 2 service, để biết sửa ở đâu khi thêm tính năng.

## 1. Gốc repository

```text
remote-job-platform/
├── README.md
├── CONTRIBUTING.md
├── traodoi.md            # quy ước phối hợp AI (không phải code)
├── docs/                 # tài liệu dự án
├── infrastructure/       # docker compose + init SQL
├── services/
│   ├── auth-service/
│   └── job-service/
└── .github/workflows/    # CI
```

## 2. auth-service

```text
services/auth-service/
├── Dockerfile
├── pom.xml
└── src/main/
    ├── java/com/remotejobplatform/authservice/
    │   ├── AuthServiceApplication.java
    │   ├── client/        GoogleOAuthClient, JobServiceProjectionClient
    │   ├── config/        GoogleOAuthProperties, PasswordConfig, RateLimitConfig,
    │   │                  SchedulingConfig, AdminSeeder, ProductionGuard
    │   ├── controller/    AuthController, GoogleOAuthController, JwksController,
    │   │                  HrProfileController, AdminUserController, HealthController
    │   ├── dto/           AuthDtos, HrProfileDtos, AdminUserResponse, AdminActionResult,
    │   │                  PagedResponse, GoogleUserInfo
    │   ├── entity/        User, Session, UserContact, ProjectionOutbox
    │   ├── exception/     ApiException, GlobalExceptionHandler
    │   ├── repository/    UserRepository, SessionRepository, ProjectionOutboxRepository
    │   ├── security/      JwtService, OAuthStateService, CurrentUserService,
    │   │                  RateLimiter, ClientIpResolver, RequestGuardFilter
    │   └── service/       AuthService, RefreshTokenService, HrProfileService,
    │                      AdminUserService, GoogleAuthService, ProjectionSyncService,
    │                      ProjectionRetryScheduler, AuthCookieService
    └── resources/
        ├── application.properties
        └── db/migration/  V1..V6
```

## 3. job-service

```text
services/job-service/
├── Dockerfile
├── pom.xml
└── src/main/
    ├── java/com/remotejobplatform/jobservice/
    │   ├── JobServiceApplication.java
    │   ├── config/        SchedulingConfig, ProductionGuard
    │   ├── controller/    JobController, CatalogController, HrJobController,
    │   │                  AdminJobController, AdminCatalogController,
    │   │                  InternalHrProfileController, HealthController
    │   ├── dto/           JobListItemResponse, JobDetailResponse, HrJobResponse,
    │   │                  AdminJobResponse, PageResponse, JobSearchCriteria,
    │   │                  JobCreateRequest, JobUpdateRequest, RejectRequest,
    │   │                  Category*/Tag* request, CatalogCategoryResponse, TagResponse,
    │   │                  ContactInfo, HrProfileSync*, HrContactSnapshot, HrStatsResponse
    │   ├── entity/        Job, JobTag, JobTagId, JobView, Category, Tag,
    │   │                  HrProfile, HrProfileContact, JobType, JobStatus,
    │   │                  AccountStatus, JobTypeConverter, JobStatusConverter
    │   ├── exception/     ApiException, InvalidRequestException,
    │   │                  ErrorDetail, FieldErrorDetail, ApiErrorResponse,
    │   │                  GlobalExceptionHandler
    │   ├── mapper/        JobMapper
    │   ├── repository/    JobRepository, JobSpecifications, JobViewRepository,
    │   │                  CategoryRepository, TagRepository, HrProfileRepository
    │   ├── security/      JwtVerifier, AuthenticatedUser, CurrentUserResolver,
    │   │                  RequestGuardFilter
    │   └── service/       JobQueryService, JobDetailService, HrJobService,
    │                      AdminJobService, HrJobStatsService, CatalogQueryService,
    │                      AdminCatalogService, HrProfileSyncService, SlugService,
    │                      JobExpirationScheduler, VisitorCookieService
    └── resources/
        ├── application.properties
        └── db/migration/  V1..V7
```

## 4. Muốn sửa gì thì vào đâu

| Việc cần làm | Nơi sửa |
|---|---|
| Thêm endpoint public mới | `job-service/controller` + `service` + `dto` |
| Thêm field job | migration mới, `entity/Job`, request/response DTO, mapper, test |
| Đổi rule duyệt job | `job-service/service/AdminJobService` |
| Đổi rule hiển thị public | `JobSpecifications.publiclyVisible` |
| Đổi cách cấp token | `auth-service/service/AuthService`, `security/JwtService` |
| Đổi chính sách session | `RefreshTokenService` |
| Đổi đồng bộ projection | `ProjectionSyncService` + `InternalHrProfileController` |
| Thêm role/status | migration CHECK, enum Java, guard tương ứng |
| Đổi bảo mật request | `security/RequestGuardFilter`, `docs/SECURITY.md` |
| Đổi cấu hình deploy | `infrastructure/docker-compose.yml`, `docs/DEPLOYMENT.md` |

## 5. Quy ước đặt tên

- Package theo tầng, không theo feature (dự án nhỏ, 1 domain chính/service).
- DTO là `record` bất biến; entity là class có constructor `protected` cho JPA.
- Request DTO dùng hậu tố `Request`, response dùng `Response`.
- Converter JPA cho enum lưu lowercase (`JobTypeConverter`, `JobStatusConverter`).
