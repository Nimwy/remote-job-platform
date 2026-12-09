# Project State

## Current Phase
Job Service read/sync + Auth Service register/login/refresh/admin/projection outbox.

## Completed
- Ubuntu 24.04 on WSL2
- Java 21
- Maven available
- Git available
- Docker Engine available
- Repository initialized with microservices monorepo structure
- Job Service scaffold: Spring Boot 4.2.0, Java 21, Maven Wrapper
- PostgreSQL + Flyway migrations V1–V7: categories, tags, hr_profiles, jobs, job_tags, job_views, hr_profile_contacts
- JPA entities for the job read model
- Public `GET /api/jobs` with keyword/category/tags/job type/salary/location/timezone filters and offset pagination
- Public `GET /api/jobs/{id}` with HR contacts and 24h view deduplication
- Public `GET /api/categories`, `GET /api/tags` returning active catalog data
- Internal `PUT /internal/hr-profiles/{hrUserId}` with versioned full-snapshot sync and contacts replacement
- Auth Service scaffold on port 8081 with Flyway `users` migration
- `POST /api/auth/register` for HR, Argon2id password hashing, lowercase email, `PENDING` status
- `POST /api/auth/login` issuing RS256 access JWT in HttpOnly cookie
- `GET /api/auth/me` validating access JWT and loading current user
- Opaque refresh token in `sessions` with 7-day TTL and rotation
- `POST /api/auth/refresh`, `POST /api/auth/logout`
- Admin HR management: list/filter, approve, block (revokes sessions), unblock
- Projection outbox with immediate post-commit sync and scheduled retry/backoff to Job Service
- `user_contacts` + `GET|PATCH /api/hr/profile` with full-snapshot contacts and version bumping
- BLOCKING/UNBLOCKING transitional statuses with Job Service ACK and `202 Accepted`
- Optional admin seed from `ADMIN_EMAIL`/`ADMIN_PASSWORD`
- `docs/DECISIONS.md` records the projection/versioning/internal-auth decisions
- Integration tests with Testcontainers PostgreSQL

## Current Architecture
Microservices, Monorepo. Job Service owns jobs/catalog and a read-only `hr_profiles` projection. Auth Service is not implemented yet.

## Next Step
- Replace dev RSA key pair with stable keys/JWKS.
- Add HR/Admin job APIs.

## Pending
- Stable RSA keys / JWKS
- HR/Admin job APIs
- Admin `job_count` (cross-service)
