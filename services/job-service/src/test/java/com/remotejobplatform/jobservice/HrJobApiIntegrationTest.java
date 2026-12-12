package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import jakarta.servlet.http.Cookie;

class HrJobApiIntegrationTest extends AbstractIntegrationTest {

    private static final long HR_ID = 3001L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        new JobTestData(jdbcTemplate).clean();
        jdbcTemplate.update(
                "INSERT INTO hr_profiles (hr_user_id, company_name, account_status, profile_version, synced_at) "
                        + "VALUES (?, 'Corp', 'ACTIVE', 1, now())",
                HR_ID);
        jdbcTemplate.update(
                "INSERT INTO categories (name, slug, sort_order, is_active) VALUES ('Frontend', 'frontend', 1, true)");
        jdbcTemplate.update(
                "INSERT INTO tags (name, slug, is_active) VALUES ('React', 'react', true)");
    }

    @Test
    void requiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/hr/jobs"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.unauthorized"));
    }

    @Test
    void rejectsNonHrRole() throws Exception {
        mockMvc.perform(get("/api/hr/jobs").cookie(adminCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("auth.forbidden_hr"));
    }

    @Test
    void rejectsInvalidAndExpiredTokens() throws Exception {
        mockMvc.perform(get("/api/hr/jobs")
                        .cookie(new Cookie("access_token", tokenSignedWithForeignKey(HR_ID, "HR"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.invalid_token"));

        mockMvc.perform(get("/api/hr/jobs")
                        .cookie(new Cookie("access_token", expiredToken(HR_ID, "HR"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("auth.token_expired"));
    }

    @Test
    void rejectsHrWithoutActiveProjection() throws Exception {
        jdbcTemplate.update("UPDATE hr_profiles SET account_status = 'BLOCKED' WHERE hr_user_id = ?", HR_ID);

        mockMvc.perform(get("/api/hr/jobs").cookie(hrCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("auth.hr_not_active"));
    }

    @Test
    void createsDraftJobWithGeneratedSlugAndTags() throws Exception {
        mockMvc.perform(post("/api/hr/jobs").cookie(hrCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("React Developer", 1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("React Developer"))
                .andExpect(jsonPath("$.slug").value("react-developer"))
                .andExpect(jsonPath("$.status").value("draft"))
                .andExpect(jsonPath("$.job_type").value("fulltime"))
                .andExpect(jsonPath("$.category.slug").value("frontend"))
                .andExpect(jsonPath("$.salary_min").value(1000.00))
                .andExpect(jsonPath("$.tags[0]").value("React"))
                .andExpect(jsonPath("$.views").value(0));

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM job_tags", Integer.class);
        assertThat(rows).isEqualTo(1);
    }

    @Test
    void rejectsInvalidCreatePayload() throws Exception {
        mockMvc.perform(post("/api/hr/jobs").cookie(hrCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"","category_id":1,"job_type":"nope","description":"",
                                 "requirements":"","location":""}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));

        mockMvc.perform(post("/api/hr/jobs").cookie(hrCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"X","category_id":999999,"job_type":"fulltime","description":"d",
                                 "requirements":"r","location":"VN"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("job.category_invalid"));

        Long categoryId = jdbcTemplate.queryForObject("SELECT id FROM categories LIMIT 1", Long.class);
        mockMvc.perform(post("/api/hr/jobs").cookie(hrCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"X","category_id":%d,"job_type":"fulltime","description":"d",
                                 "requirements":"r","location":"VN","salary_min":2000,"salary_max":1000}
                                """.formatted(categoryId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("job.salary_invalid"));
    }

    @Test
    void submitRequiresDraftOrRejectedAndLocation() throws Exception {
        Long jobId = createJob();

        mockMvc.perform(post("/api/hr/jobs/{id}/submit", jobId).cookie(hrCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("pending"));

        mockMvc.perform(post("/api/hr/jobs/{id}/submit", jobId).cookie(hrCookie()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("job.only_draft_or_rejected_can_submit"));
    }

    @Test
    void closeRequiresApprovedStatus() throws Exception {
        Long jobId = createJob();

        mockMvc.perform(post("/api/hr/jobs/{id}/close", jobId).cookie(hrCookie()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("job.only_approved_can_close"));

        jdbcTemplate.update("UPDATE jobs SET status = 'approved' WHERE id = ?", jobId);

        mockMvc.perform(post("/api/hr/jobs/{id}/close", jobId).cookie(hrCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("closed"));
    }

    @Test
    void editingApprovedSubstantiveContentReturnsToPending() throws Exception {
        Long jobId = createJob();
        jdbcTemplate.update("UPDATE jobs SET status = 'approved' WHERE id = ?", jobId);

        mockMvc.perform(patch("/api/hr/jobs/{id}", jobId).cookie(hrCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"description":"Updated description"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("pending"))
                .andExpect(jsonPath("$.description").value("Updated description"));
    }

    @Test
    void editingApprovedNonSubstantiveFieldKeepsStatus() throws Exception {
        Long jobId = createJob();
        jdbcTemplate.update("UPDATE jobs SET status = 'approved' WHERE id = ?", jobId);

        mockMvc.perform(patch("/api/hr/jobs/{id}", jobId).cookie(hrCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"timezone":"UTC+7"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("approved"))
                .andExpect(jsonPath("$.timezone").value("UTC+7"));
    }

    @Test
    void cannotAccessOtherHrJob() throws Exception {
        Long jobId = createJob();

        mockMvc.perform(get("/api/hr/jobs/{id}", jobId).cookie(new Cookie("access_token", accessToken(9999L, "HR"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("hr.profile_not_synced"));

        jdbcTemplate.update(
                "INSERT INTO hr_profiles (hr_user_id, company_name, account_status, profile_version, synced_at) "
                        + "VALUES (9999, 'Other', 'ACTIVE', 1, now())");

        mockMvc.perform(get("/api/hr/jobs/{id}", jobId).cookie(new Cookie("access_token", accessToken(9999L, "HR"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("job.not_found"));
    }

    @Test
    void listsOwnJobsWithStatusFilterAndPagination() throws Exception {
        createJob();
        createJob();
        Long closed = createJob();
        jdbcTemplate.update("UPDATE jobs SET status = 'closed' WHERE id = ?", closed);

        mockMvc.perform(get("/api/hr/jobs").cookie(hrCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.page_size").value(20));

        mockMvc.perform(get("/api/hr/jobs").param("status", "closed").cookie(hrCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].status").value("closed"));

        mockMvc.perform(get("/api/hr/jobs").param("page", "1").param("page_size", "2").cookie(hrCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.total_pages").value(2));

        mockMvc.perform(get("/api/hr/jobs").param("status", "unknown").cookie(hrCookie()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    @Test
    void deletesOnlyAllowedStatuses() throws Exception {
        Long draft = createJob();
        mockMvc.perform(delete("/api/hr/jobs/{id}", draft).cookie(hrCookie()))
                .andExpect(status().isNoContent());

        Long pending = createJob();
        jdbcTemplate.update("UPDATE jobs SET status = 'pending' WHERE id = ?", pending);
        mockMvc.perform(delete("/api/hr/jobs/{id}", pending).cookie(hrCookie()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("job.cannot_delete_status"));
    }

    private Long createJob() throws Exception {
        String body = mockMvc.perform(post("/api/hr/jobs").cookie(hrCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("Job " + System.nanoTime(), 1)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        return Long.parseLong(body.replaceAll("^\\{\"id\":(\\d+).*", "$1"));
    }

    private String createBody(String title, long ignoredCategoryId) {
        Long categoryId = jdbcTemplate.queryForObject("SELECT id FROM categories LIMIT 1", Long.class);
        Long tagId = jdbcTemplate.queryForObject("SELECT id FROM tags LIMIT 1", Long.class);
        return """
                {
                  "title": "%s",
                  "category_id": %d,
                  "job_type": "fulltime",
                  "description": "Build web apps",
                  "requirements": "2+ years",
                  "location": "Vietnam",
                  "timezone": "UTC+7",
                  "salary_min": 1000,
                  "salary_max": 2000,
                  "currency": "USD",
                  "tag_ids": [%d]
                }
                """.formatted(title, categoryId, tagId);
    }

    private Cookie hrCookie() {
        return new Cookie("access_token", accessToken(HR_ID, "HR"));
    }

    private Cookie adminCookie() {
        return new Cookie("access_token", accessToken(HR_ID, "ADMIN"));
    }
}
