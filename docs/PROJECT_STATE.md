# Project State

## Current Phase
Job Service — public job list + catalog read.

## Completed
- Ubuntu 24.04 on WSL2
- Java 21
- Maven available
- Git available
- Docker Engine available
- Repository initialized with microservices monorepo structure
- Job Service scaffold: Spring Boot 4.2.0, Java 21, Maven Wrapper
- PostgreSQL + Flyway migrations V1–V5: categories, tags, hr_profiles, jobs, job_tags
- JPA entities for the job read model
- Public `GET /api/jobs` with keyword/category/tags/job type/salary/location/timezone filters and offset pagination
- Public `GET /api/categories`, `GET /api/tags` returning active catalog data
- Integration tests with Testcontainers PostgreSQL

## Current Architecture
Microservices, Monorepo. Job Service owns jobs/catalog and a read-only `hr_profiles` projection. Auth Service is not implemented yet.

## Next Step
- Implement Job detail + view counting.
- Record the `hr_profiles` sync/outbox decision in `docs/DECISIONS.md`.
- Add Auth Service when the job read slice is stable.

## Pending
- Auth Service
- HR/Admin job APIs
- Job detail/view counting
- `hr_profiles` sync endpoint
- Projection/outbox design
