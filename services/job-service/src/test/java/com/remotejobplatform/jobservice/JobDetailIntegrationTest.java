package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import io.micrometer.core.instrument.MeterRegistry;

import jakarta.servlet.http.Cookie;

class JobDetailIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        JobTestData data = new JobTestData(jdbcTemplate);
        data.clean();
        data.seed();
    }

    @Test
    void recordsViewMetrics() throws Exception {
        double countedBefore = meterRegistry.counter("job.views", "result", "counted").count();
        double deduplicatedBefore =
                meterRegistry.counter("job.views", "result", "deduplicated").count();

        Long jobId = jobId("react-developer");

        MvcResult first = mockMvc.perform(get("/api/jobs/{jobId}", jobId))
                .andExpect(status().isOk())
                .andReturn();
        Cookie visitor = visitorCookie(first);

        mockMvc.perform(get("/api/jobs/{jobId}", jobId).cookie(visitor))
                .andExpect(status().isOk());

        assertThat(meterRegistry.counter("job.views", "result", "counted").count())
                .isEqualTo(countedBefore + 1);
        assertThat(meterRegistry.counter("job.views", "result", "deduplicated").count())
                .isEqualTo(deduplicatedBefore + 1);
    }

    @Test
    void returnsPublicJobDetailAndCountsFirstView() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/jobs/{jobId}", jobId("react-developer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("React Developer"))
                .andExpect(jsonPath("$.company_name").value("Corp"))
                .andExpect(jsonPath("$.category.slug").value("frontend"))
                .andExpect(jsonPath("$.job_type").value("fulltime"))
                .andExpect(jsonPath("$.salary_min").value(1000.00))
                .andExpect(jsonPath("$.tags[0]").value("React"))
                .andExpect(jsonPath("$.description").value("Build web apps"))
                .andExpect(jsonPath("$.requirements").value("2+ years React"))
                .andExpect(jsonPath("$.views").value(1))
                .andExpect(jsonPath("$.contacts[0].channel").value("email"))
                .andExpect(jsonPath("$.contacts[0].value").value("hr@example.com"))
                .andReturn();

        assertThat(result.getResponse().getHeader("Set-Cookie")).contains("visitor_id=");
    }

    @Test
    void doesNotCountSecondViewFromSameVisitorWithin24Hours() throws Exception {
        Long jobId = jobId("react-developer");

        MvcResult first = mockMvc.perform(get("/api/jobs/{jobId}", jobId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.views").value(1))
                .andReturn();

        Cookie visitor = visitorCookie(first);

        mockMvc.perform(get("/api/jobs/{jobId}", jobId).cookie(visitor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.views").value(1));
    }

    @Test
    void countsViewFromDifferentVisitor() throws Exception {
        Long jobId = jobId("react-developer");

        mockMvc.perform(get("/api/jobs/{jobId}", jobId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.views").value(1));

        mockMvc.perform(get("/api/jobs/{jobId}", jobId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.views").value(2));
    }

    @Test
    void returnsNotFoundForNonPublicJobs() throws Exception {
        for (String slug : List.of("pending-job", "expired-job", "blocked-hr-job", "pending-hr-job")) {
            mockMvc.perform(get("/api/jobs/{jobId}", jobId(slug)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.error.code").value("job.not_found"));
        }
    }

    @Test
    void returnsNotFoundForUnknownJob() throws Exception {
        mockMvc.perform(get("/api/jobs/{jobId}", 999999L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("job.not_found"));
    }

    @Test
    void returnsValidationErrorForInvalidId() throws Exception {
        mockMvc.perform(get("/api/jobs/abc"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("validation_error"));
    }

    private Long jobId(String slug) {
        return jdbcTemplate.queryForObject("SELECT id FROM jobs WHERE slug = ?", Long.class, slug);
    }

    private Cookie visitorCookie(MvcResult result) {
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).isNotNull();

        String pair = setCookie.split(";", 2)[0];
        String[] parts = pair.split("=", 2);
        return new Cookie(parts[0], parts[1]);
    }
}
