package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.remotejobplatform.jobservice.service.JobExpirationScheduler;

import jakarta.servlet.http.Cookie;

class AdminJobApiIntegrationTest extends AbstractIntegrationTest {

    private static final long HR_ID = 4001L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JobExpirationScheduler jobExpirationScheduler;

    private Long categoryId;

    @BeforeEach
    void setUp() {
        new JobTestData(jdbcTemplate).clean();
        jdbcTemplate.update("DELETE FROM hr_profile_contacts");
        jdbcTemplate.update(
                "INSERT INTO hr_profiles (hr_user_id, company_name, account_status, profile_version, synced_at) "
                        + "VALUES (?, 'Corp', 'ACTIVE', 1, now())",
                HR_ID);
        categoryId = jdbcTemplate.queryForObject(
                "INSERT INTO categories (name, slug, sort_order, is_active) "
                        + "VALUES ('Frontend', 'frontend', 1, true) RETURNING id",
                Long.class);
    }

    @Test
    void requiresAdminRole() throws Exception {
        mockMvc.perform(get("/api/admin/jobs"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.unauthorized"));

        mockMvc.perform(get("/api/admin/jobs").cookie(new Cookie("access_token", accessToken(HR_ID, "HR"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("auth.forbidden_admin"));
    }

    @Test
    void approvesPendingJob() throws Exception {
        Long jobId = insertJob("pending");

        mockMvc.perform(post("/api/admin/jobs/{id}/approve", jobId).cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("approved"))
                .andExpect(jsonPath("$.company_name").value("Corp"))
                .andExpect(jsonPath("$.hr_user_id").value(HR_ID));

        mockMvc.perform(post("/api/admin/jobs/{id}/approve", jobId).cookie(adminCookie()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("job.only_pending_can_approve"));
    }

    @Test
    void rejectsWithReason() throws Exception {
        Long jobId = insertJob("pending");

        mockMvc.perform(post("/api/admin/jobs/{id}/reject", jobId).cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"Thiếu mô tả chi tiết"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("rejected"))
                .andExpect(jsonPath("$.rejection_reason").value("Thiếu mô tả chi tiết"));

        mockMvc.perform(post("/api/admin/jobs/{id}/reject", jobId).cookie(adminCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":""}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    @Test
    void hidesAndUnhidesApprovedJob() throws Exception {
        Long jobId = insertJob("approved");

        mockMvc.perform(post("/api/admin/jobs/{id}/hide", jobId).cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("hidden"));

        mockMvc.perform(post("/api/admin/jobs/{id}/hide", jobId).cookie(adminCookie()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("job.only_approved_can_hide"));

        mockMvc.perform(post("/api/admin/jobs/{id}/unhide", jobId).cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("approved"));
    }

    @Test
    void listsWithFilters() throws Exception {
        insertJob("pending");
        insertJob("approved");

        mockMvc.perform(get("/api/admin/jobs").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));

        mockMvc.perform(get("/api/admin/jobs/pending").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].status").value("pending"));

        mockMvc.perform(get("/api/admin/jobs").param("status", "approved").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));

        mockMvc.perform(get("/api/admin/jobs").param("hr_id", String.valueOf(HR_ID)).cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));

        mockMvc.perform(get("/api/admin/jobs").param("category_id", String.valueOf(categoryId)).cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));

        mockMvc.perform(get("/api/admin/jobs").param("q", "không-tồn-tại").cookie(adminCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));

        mockMvc.perform(get("/api/admin/jobs").param("status", "nope").cookie(adminCookie()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    @Test
    void deletesAnyStatus() throws Exception {
        Long jobId = insertJob("approved");

        mockMvc.perform(delete("/api/admin/jobs/{id}", jobId).cookie(adminCookie()))
                .andExpect(status().isOk());

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM jobs WHERE id = ?", Integer.class, jobId);
        assertThat(rows).isZero();
    }

    @Test
    void expiresOverdueApprovedJobs() throws Exception {
        Long jobId = insertJob("approved");
        jdbcTemplate.update("UPDATE jobs SET expires_at = ? WHERE id = ?",
                OffsetDateTime.now(ZoneOffset.UTC).minusDays(1), jobId);

        jobExpirationScheduler.expireOverdueJobs();

        String statusValue = jdbcTemplate.queryForObject(
                "SELECT status FROM jobs WHERE id = ?", String.class, jobId);
        assertThat(statusValue).isEqualTo("expired");
    }

    @Test
    void hrStatsCountsByStatus() throws Exception {
        insertJob("draft");
        insertJob("pending");
        insertJob("approved");
        insertJob("closed");

        mockMvc.perform(get("/api/hr/jobs/stats").cookie(hrCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.draft").value(1))
                .andExpect(jsonPath("$.pending").value(1))
                .andExpect(jsonPath("$.approved").value(1))
                .andExpect(jsonPath("$.closed").value(1))
                .andExpect(jsonPath("$.rejected").value(0))
                .andExpect(jsonPath("$.hidden").value(0))
                .andExpect(jsonPath("$.expired").value(0));
    }

    private Long insertJob(String status) {
        long timestamp = System.nanoTime();
        return jdbcTemplate.queryForObject(
                "INSERT INTO jobs (hr_user_id, category_id, title, slug, job_type, location, timezone, "
                        + "description, requirements, status, views, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 'fulltime', 'Vietnam', 'UTC+7', 'Desc', 'Req', ?, 0, "
                        + "now() - interval '1 hour', now() - interval '1 hour') RETURNING id",
                Long.class,
                HR_ID, categoryId, "Job " + timestamp, "job-" + timestamp, status);
    }

    private Cookie adminCookie() {
        return new Cookie("access_token", accessToken(9001L, "ADMIN"));
    }

    private Cookie hrCookie() {
        return new Cookie("access_token", accessToken(HR_ID, "HR"));
    }

    @SuppressWarnings("unused")
    private Instant unused() {
        return Instant.now();
    }
}
