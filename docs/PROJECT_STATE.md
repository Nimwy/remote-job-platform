# Project State

## Current Phase
Job Service — public job list, catalog, job detail + view counting, internal HR projection sync.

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
- `docs/DECISIONS.md` records the projection/versioning/internal-auth decisions
- Integration tests with Testcontainers PostgreSQL

## Current Architecture
Microservices, Monorepo. Job Service owns jobs/catalog and a read-only `hr_profiles` projection. Auth Service is not implemented yet.

## Next Step
- Add Auth Service and outbox/retry for projection sync.
- Implement BLOCKING/UNBLOCKING semantics and 202 responses in Auth Service.
- Add HR/Admin job APIs.

## Pending
- Auth Service
- Outbox/retry + BLOCKING/UNBLOCKING
- HR/Admin job APIs
- JWT RS256 / kid / JWKS
