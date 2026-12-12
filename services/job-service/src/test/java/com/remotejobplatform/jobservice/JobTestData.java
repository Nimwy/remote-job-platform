package com.remotejobplatform.jobservice;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.springframework.jdbc.core.JdbcTemplate;

final class JobTestData {

    private final JdbcTemplate jdbc;

    JobTestData(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void clean() {
        jdbc.update("DELETE FROM job_tags");
        jdbc.update("DELETE FROM job_views");
        jdbc.update("DELETE FROM jobs");
        jdbc.update("DELETE FROM hr_profile_contacts");
        jdbc.update("DELETE FROM hr_profiles");
        jdbc.update("DELETE FROM tags");
        jdbc.update("DELETE FROM categories");
    }

    void seed() {
        long frontend = insertCategory("Frontend", "frontend", 1);
        long backend = insertCategory("Backend", "backend", 2);
        long react = insertTag("React", "react");
        long java = insertTag("Java", "java");

        insertCategory("Legacy", "legacy", 0, false);
        insertTag("Old", "old", false);

        insertHrProfile(1001L, "Corp", "ACTIVE");
        insertHrProfile(1002L, "Blocked Corp", "BLOCKED");
        insertHrProfile(1003L, "Pending Corp", "PENDING");
        insertContact(1001L, "email", "hr@example.com");

        long reactJob = insertJob(1001L, frontend, "React Developer", "react-developer",
                "fulltime", "Vietnam", "UTC+7",
                new BigDecimal("1000.00"), new BigDecimal("2000.00"), "USD",
                "Build web apps", "2+ years React", "approved",
                null, 1);
        insertJobTag(reactJob, react);

        insertJob(1001L, frontend, "Expired Job", "expired-job",
                "fulltime", "Vietnam", "UTC+7",
                null, null, null,
                "Expired", "Expired", "approved",
                -1, 2);

        insertJob(1001L, frontend, "Pending Job", "pending-job",
                "fulltime", "Vietnam", "UTC+7",
                null, null, null,
                "Pending", "Pending", "pending",
                null, 5);

        insertJob(1002L, frontend, "Blocked HR Job", "blocked-hr-job",
                "fulltime", "Vietnam", "UTC+7",
                null, null, null,
                "Blocked", "Blocked", "approved",
                null, 6);

        insertJob(1003L, frontend, "Pending HR Job", "pending-hr-job",
                "fulltime", "Vietnam", "UTC+7",
                null, null, null,
                "Pending HR", "Pending HR", "approved",
                null, 7);

        long javaJob = insertJob(1001L, backend, "Java Developer", "java-developer",
                "fulltime", "Remote", "UTC",
                new BigDecimal("2000.00"), null, "USD",
                "Build APIs", "3+ years Java", "approved",
                null, 3);
        insertJobTag(javaJob, java);

        insertJob(1001L, frontend, "Old React Job", "old-react-job",
                "contract", "Vietnam", "UTC+7",
                null, null, null,
                "Old job", "Old job", "approved",
                null, 4);
    }

    private long insertCategory(String name, String slug, int sortOrder) {
        return insertCategory(name, slug, sortOrder, true);
    }

    private long insertCategory(String name, String slug, int sortOrder, boolean active) {
        return jdbc.queryForObject(
                "INSERT INTO categories (name, slug, sort_order, is_active) VALUES (?, ?, ?, ?) RETURNING id",
                Long.class,
                name, slug, sortOrder, active
        );
    }

    private long insertTag(String name, String slug) {
        return insertTag(name, slug, true);
    }

    private long insertTag(String name, String slug, boolean active) {
        return jdbc.queryForObject(
                "INSERT INTO tags (name, slug, is_active) VALUES (?, ?, ?) RETURNING id",
                Long.class,
                name, slug, active
        );
    }

    private void insertHrProfile(long hrUserId, String companyName, String accountStatus) {
        jdbc.update(
                "INSERT INTO hr_profiles (hr_user_id, company_name, account_status, profile_version, synced_at) "
                        + "VALUES (?, ?, ?, 1, ?)",
                hrUserId, companyName, accountStatus, OffsetDateTime.now(ZoneOffset.UTC)
        );
    }

    private void insertContact(long hrUserId, String channel, String value) {
        jdbc.update(
                "INSERT INTO hr_profile_contacts (hr_user_id, channel, value) VALUES (?, ?, ?)",
                hrUserId, channel, value
        );
    }

    private long insertJob(long hrUserId, long categoryId, String title, String slug,
                           String jobType, String location, String timezone,
                           BigDecimal salaryMin, BigDecimal salaryMax, String currency,
                           String description, String requirements, String status,
                           Integer expiresInDays, int createdHoursAgo) {
        OffsetDateTime createdAt = OffsetDateTime.now(ZoneOffset.UTC).minusHours(createdHoursAgo);
        OffsetDateTime expiresAt = expiresInDays == null ? null : createdAt.plusDays(expiresInDays);

        return jdbc.queryForObject(
                "INSERT INTO jobs (hr_user_id, category_id, title, slug, job_type, location, timezone, "
                        + "salary_min, salary_max, currency, description, requirements, status, views, "
                        + "expires_at, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?) RETURNING id",
                Long.class,
                hrUserId, categoryId, title, slug, jobType, location, timezone,
                salaryMin, salaryMax, currency, description, requirements, status,
                expiresAt, createdAt, createdAt
        );
    }

    private void insertJobTag(long jobId, long tagId) {
        jdbc.update("INSERT INTO job_tags (job_id, tag_id) VALUES (?, ?)", jobId, tagId);
    }
}
