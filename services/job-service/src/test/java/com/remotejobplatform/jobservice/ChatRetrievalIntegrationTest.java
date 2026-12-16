package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.remotejobplatform.jobservice.chat.JobRetrievalService;
import com.remotejobplatform.jobservice.chat.JobRetrievalService.JobContext;

class ChatRetrievalIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JobRetrievalService retrievalService;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        JobTestData data = new JobTestData(jdbcTemplate);
        data.clean();
        data.seed();
    }

    @Test
    void retrievesOnlyPublicJobsMatchingKeyword() {
        List<JobContext> jobs = retrievalService.retrieve("Tìm việc Java remote", 5);

        assertThat(jobs).extracting(JobContext::slug).containsExactly("java-developer");
        Long javId = jdbcTemplate.queryForObject(
                "SELECT id FROM jobs WHERE slug = 'java-developer'", Long.class);
        assertThat(jobs.getFirst().url()).isEqualTo("/jobs/java-developer-" + javId);
    }

    @Test
    void excludesPendingExpiredAndBlockedJobs() {
        List<JobContext> jobs = retrievalService.retrieve("job", 20);

        assertThat(jobs).extracting(JobContext::slug)
                .doesNotContain("expired-job", "pending-job", "blocked-hr-job", "pending-hr-job")
                .contains("react-developer", "java-developer", "old-react-job");
    }

    @Test
    void filtersByCategoryAndSalary() {
        List<JobContext> jobs = retrievalService.retrieve("Frontend lương trên 1500 USD", 5);

        // React Developer: salary max 2000 >= 1500; Old React Job has no salary.
        assertThat(jobs).extracting(JobContext::slug).contains("react-developer");
        assertThat(jobs).extracting(JobContext::slug).doesNotContain("old-react-job");
    }

    @Test
    void retrievesByTagWhenMessageHasExtraWords() {
        List<JobContext> jobs = retrievalService.retrieve("Find remote React jobs and their salary", 5);

        assertThat(jobs).extracting(JobContext::slug).containsExactly("react-developer");
    }

    @Test
    void fallsBackToKeywordSearchWithoutTagOrCategory() {
        List<JobContext> jobs = retrievalService.retrieve("APIs", 5);

        assertThat(jobs).extracting(JobContext::slug).containsExactly("java-developer");
    }

    @Test
    void sortsByHighestAndLowestSalaryWhenAsked() {
        Long categoryId = jdbcTemplate.queryForObject(
                "SELECT id FROM categories WHERE slug = 'backend'", Long.class);
        Long javaTagId = jdbcTemplate.queryForObject(
                "SELECT id FROM tags WHERE slug = 'java'", Long.class);
        insertJavaJob(categoryId, javaTagId, "java-low-salary", "Java Low Salary", "800", "1200");
        insertJavaJob(categoryId, javaTagId, "java-high-salary", "Java High Salary", "5000", "7000");

        List<JobContext> highest = retrievalService.retrieve("job java nào lương cao nhất", 5);
        assertThat(highest).extracting(JobContext::slug)
                .containsExactly("java-high-salary", "java-low-salary", "java-developer");

        List<JobContext> lowest = retrievalService.retrieve("job java lương thấp nhất", 5);
        assertThat(lowest).extracting(JobContext::slug)
                .containsExactly("java-low-salary", "java-developer", "java-high-salary");

        List<JobContext> highestWithoutTag = retrievalService.retrieve("job nào lương cao nhất", 1);
        assertThat(highestWithoutTag).extracting(JobContext::slug).containsExactly("java-high-salary");
    }

    @Test
    void retrievingDoesNotIncrementViews() {
        Integer before = jdbcTemplate.queryForObject(
                "SELECT views FROM jobs WHERE slug = 'java-developer'", Integer.class);

        retrievalService.retrieve("Java", 5);

        Integer after = jdbcTemplate.queryForObject(
                "SELECT views FROM jobs WHERE slug = 'java-developer'", Integer.class);
        assertThat(after).isEqualTo(before);
    }

    private void insertJavaJob(Long categoryId, Long javaTagId, String slug, String title,
                               String salaryMin, String salaryMax) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Long jobId = jdbcTemplate.queryForObject("""
                INSERT INTO jobs (hr_user_id, category_id, title, slug, job_type, location, timezone,
                                  salary_min, salary_max, currency, description, requirements, status,
                                  views, expires_at, created_at, updated_at)
                VALUES (1001, ?, ?, ?, 'fulltime', 'Remote', 'UTC+7', ?, ?, 'USD',
                        'Build Java services', 'Java experience', 'approved',
                        0, NULL, ?, ?)
                RETURNING id
                """, Long.class, categoryId, title, slug,
                new BigDecimal(salaryMin), new BigDecimal(salaryMax), now, now);
        jdbcTemplate.update("INSERT INTO job_tags (job_id, tag_id) VALUES (?, ?)", jobId, javaTagId);
    }
}
