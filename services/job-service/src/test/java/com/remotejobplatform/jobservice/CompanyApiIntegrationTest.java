package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.remotejobplatform.jobservice.service.PublicJobQueryService;

class CompanyApiIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PublicJobQueryService publicJobQueryService;

    @BeforeEach
    void setUp() {
        JobTestData data = new JobTestData(jdbcTemplate);
        data.clean();
        data.seed();
    }

    @Test
    void listsOnlyCompaniesWithPublicJobs() throws Exception {
        mockMvc.perform(get("/api/companies"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Corp"))
                .andExpect(jsonPath("$[0].slug").value("corp"))
                .andExpect(jsonPath("$[0].job_count").value(3));
    }

    @Test
    void getsCompanyBySlugAndReturnsNotFoundForUnknownSlug() throws Exception {
        mockMvc.perform(get("/api/companies/corp"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Corp"))
                .andExpect(jsonPath("$.slug").value("corp"))
                .andExpect(jsonPath("$.job_count").value(3));

        mockMvc.perform(get("/api/companies/khong-ton-tai"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("company.not_found"));
    }

    @Test
    void filtersPublicJobsByCompanySlugAndIncludesCompanySlugField() throws Exception {
        mockMvc.perform(get("/api/jobs").param("company_slug", "corp"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items[0].company_slug").value("corp"));

        mockMvc.perform(get("/api/jobs").param("company_slug", "blocked-corp"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));

        Long jobId = jdbcTemplate.queryForObject(
                "SELECT id FROM jobs WHERE slug = 'react-developer'", Long.class);
        mockMvc.perform(get("/api/jobs/{id}", jobId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.company_slug").value("corp"));
    }

    @Test
    void slugifiesVietnameseCompanyNames() throws Exception {
        insertPublicJob("Công Ty Việt", "Viet Job", "viet-job", "1500", "2500");

        mockMvc.perform(get("/api/companies/cong-ty-viet"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Công Ty Việt"))
                .andExpect(jsonPath("$.slug").value("cong-ty-viet"))
                .andExpect(jsonPath("$.job_count").value(1));

        mockMvc.perform(get("/api/jobs").param("company_slug", "cong-ty-viet"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].title").value("Viet Job"))
                .andExpect(jsonPath("$.items[0].company_slug").value("cong-ty-viet"));
    }

    @Test
    void supportsSortOptionsAndRejectsInvalidSort() throws Exception {
        insertPublicJob("Corp", "Very High Job", "very-high-job", "6000", "8000");

        mockMvc.perform(get("/api/jobs").param("sort", "salary_desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].title").value("Very High Job"));

        mockMvc.perform(get("/api/jobs").param("sort", "salary_asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].title").value("React Developer"));

        mockMvc.perform(get("/api/jobs").param("sort", "bad"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    @Test
    void publicJobQueryServiceReturnsDetailWithoutIncrementingViews() {
        Long jobId = jdbcTemplate.queryForObject(
                "SELECT id FROM jobs WHERE slug = 'react-developer'", Long.class);
        Long pendingId = jdbcTemplate.queryForObject(
                "SELECT id FROM jobs WHERE slug = 'pending-job'", Long.class);
        Integer before = jdbcTemplate.queryForObject(
                "SELECT views FROM jobs WHERE id = ?", Integer.class, jobId);

        assertThat(publicJobQueryService.findPublicDetailById(jobId))
                .isPresent()
                .get()
                .extracting(detail -> detail.title())
                .isEqualTo("React Developer");
        assertThat(publicJobQueryService.findPublicDetailBySlug("react-developer"))
                .isPresent()
                .get()
                .extracting(detail -> detail.companySlug())
                .isEqualTo("corp");
        assertThat(publicJobQueryService.findPublicDetail(String.valueOf(jobId))).isPresent();
        assertThat(publicJobQueryService.findPublicDetailById(pendingId)).isEmpty();
        assertThat(publicJobQueryService.findPublicDetail("khong-ton-tai")).isEmpty();

        Integer after = jdbcTemplate.queryForObject(
                "SELECT views FROM jobs WHERE id = ?", Integer.class, jobId);
        assertThat(after).isEqualTo(before);
    }

    private Long insertPublicJob(String companyName, String title, String slug,
                                 String salaryMin, String salaryMax) {
        jdbcTemplate.update("""
                INSERT INTO hr_profiles (hr_user_id, company_name, account_status, profile_version, synced_at)
                VALUES (1004, ?, 'ACTIVE', 1, now())
                ON CONFLICT (hr_user_id) DO UPDATE
                SET company_name = EXCLUDED.company_name, account_status = 'ACTIVE'
                """, companyName);
        Long categoryId = jdbcTemplate.queryForObject(
                "SELECT id FROM categories WHERE slug = 'backend'", Long.class);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return jdbcTemplate.queryForObject("""
                INSERT INTO jobs (hr_user_id, category_id, title, slug, job_type, location, timezone,
                                  salary_min, salary_max, currency, description, requirements, status,
                                  views, expires_at, created_at, updated_at)
                VALUES (1004, ?, ?, ?, 'fulltime', 'Remote', 'UTC+7', ?, ?, 'USD',
                        'Description', 'Requirements', 'approved', 0, NULL, ?, ?)
                RETURNING id
                """, Long.class, categoryId, title, slug,
                new java.math.BigDecimal(salaryMin), new java.math.BigDecimal(salaryMax), now, now);
    }
}
