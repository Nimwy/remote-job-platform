# Project State

## Current Phase
Job Service — public job list, catalog, job detail + view counting.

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
- Integration tests with Testcontainers PostgreSQL

## Current Architecture
Microservices, Monorepo. Job Service owns jobs/catalog and a read-only `hr_profiles` projection. Auth Service is not implemented yet.

## Next Step
- Record the `hr_profiles` sync/outbox decision in `docs/DECISIONS.md`.
- Add Auth Service when the job read slice is stable.
- Add HR/Admin job APIs.

## Pending
- Auth Service
- HR/Admin job APIs
- `hr_profiles` sync endpoint (including contacts)
- Projection/outbox design
