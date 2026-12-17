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
    void comparisonByNameReturnsBothExactJobsInMentionOrder() {
        insertTestJob("backend", "senior-java-backend-engineer", "Senior Java Backend Engineer",
                "Ho Chi Minh", "2500", "4000", 5, "java");
        insertTestJob("backend", "java-spring-boot-developer", "Java Spring Boot Developer",
                "Remote", "1800", "2800", 1, "java");
        insertTestJob("backend", "java-newest-filler", "Java Newest Filler",
                "Remote", "1000", "1500", 0, "java");

        List<JobContext> jobs = retrievalService.retrieve(
                "So sánh Senior Java Backend Engineer và Java Spring Boot Developer", 5);

        assertThat(jobs).extracting(JobContext::slug)
                .containsExactly("senior-java-backend-engineer", "java-spring-boot-developer");
    }

    @Test
    void comparisonSplitsSidesAndReturnsJobsFromEachSide() {
        long pythonTag = ensureTag("Python", "python");
        insertTestJob("backend", "python-developer", "Python Developer",
                "Remote", "2200", "3000", 10);
        attachTag("python-developer", pythonTag);

        List<JobContext> jobs = retrievalService.retrieve("So sánh job Java và job Python", 4);

        assertThat(jobs).extracting(JobContext::slug)
                .containsExactly("java-developer", "python-developer");
    }

    @Test
    void comparisonSalaryHigherUsesTopJobPerSide() {
        long javaTagId = jdbcTemplate.queryForObject(
                "SELECT id FROM tags WHERE slug = 'java'", Long.class);
        insertTestJob("backend", "java-low-salary", "Java Low Salary",
                "Remote", "800", "1200", 3, "java");
        insertTestJob("backend", "java-high-salary", "Java High Salary",
                "Remote", "5000", "7000", 2, "java");
        long pythonTag = ensureTag("Python", "python");
        insertTestJob("backend", "python-top", "Python Top",
                "Remote", "3000", "4000", 1);
        attachTag("python-top", pythonTag);
        assertThat(javaTagId).isNotNull();

        List<JobContext> jobs = retrievalService.retrieve("Job Java hay Python lương cao hơn?", 2);

        assertThat(jobs).extracting(JobContext::slug)
                .containsExactly("java-high-salary", "python-top");
    }

    @Test
    void filtersByLocationMatchingVietnameseAccents() {
        insertTestJob("frontend", "frontend-hanoi", "Frontend Hanoi Job",
                "Ha Noi", "1200", "1800", 2, "react");

        List<JobContext> jobs = retrievalService.retrieve("Tìm job Frontend ở Hà Nội", 5);

        assertThat(jobs).extracting(JobContext::slug).containsExactly("frontend-hanoi");
    }

    @Test
    void detailedRetrievalReturnsPublicDetailWithContactsAndSkipsHiddenIds() {
        Long reactId = jdbcTemplate.queryForObject(
                "SELECT id FROM jobs WHERE slug = 'react-developer'", Long.class);
        Long pendingId = jdbcTemplate.queryForObject(
                "SELECT id FROM jobs WHERE slug = 'pending-job'", Long.class);
        Integer before = jdbcTemplate.queryForObject(
                "SELECT views FROM jobs WHERE id = ?", Integer.class, reactId);

        List<JobContext> detail = retrievalService.retrieveDetailedByIds(
                List.of(reactId, pendingId, 999999L), 5);

        assertThat(detail).hasSize(1);
        JobContext react = detail.getFirst();
        assertThat(react.slug()).isEqualTo("react-developer");
        assertThat(react.contacts()).anyMatch(contact ->
                contact.channel().equals("email") && contact.value().equals("hr@example.com"));
        assertThat(retrievalService.retrieveDetailedFromText("React Developer tại Corp", 5))
                .extracting(JobContext::slug)
                .containsExactly("react-developer");

        Integer after = jdbcTemplate.queryForObject(
                "SELECT views FROM jobs WHERE id = ?", Integer.class, reactId);
        assertThat(after).isEqualTo(before);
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

    private long ensureTag(String name, String slug) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO tags (name, slug, is_active) VALUES (?, ?, true)
                ON CONFLICT (slug) DO UPDATE SET name = EXCLUDED.name
                RETURNING id
                """, Long.class, name, slug);
    }

    private void attachTag(String jobSlug, long tagId) {
        Long jobId = jdbcTemplate.queryForObject(
                "SELECT id FROM jobs WHERE slug = ?", Long.class, jobSlug);
        jdbcTemplate.update("INSERT INTO job_tags (job_id, tag_id) VALUES (?, ?)", jobId, tagId);
    }

    private void insertTestJob(String categorySlug, String slug, String title, String location,
                               String salaryMin, String salaryMax, int createdHoursAgo,
                               String... tagSlugs) {
        Long categoryId = jdbcTemplate.queryForObject(
                "SELECT id FROM categories WHERE slug = ?", Long.class, categorySlug);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC).minusHours(createdHoursAgo);
        Long jobId = jdbcTemplate.queryForObject("""
                INSERT INTO jobs (hr_user_id, category_id, title, slug, job_type, location, timezone,
                                  salary_min, salary_max, currency, description, requirements, status,
                                  views, expires_at, created_at, updated_at)
                VALUES (1001, ?, ?, ?, 'fulltime', ?, 'UTC+7', ?, ?, 'USD',
                        'Build systems', 'Relevant experience', 'approved',
                        0, NULL, ?, ?)
                RETURNING id
                """, Long.class, categoryId, title, slug, location,
                new BigDecimal(salaryMin), new BigDecimal(salaryMax), now, now);
        for (String tagSlug : tagSlugs) {
            Long tagId = jdbcTemplate.queryForObject(
                    "SELECT id FROM tags WHERE slug = ?", Long.class, tagSlug);
            jdbcTemplate.update("INSERT INTO job_tags (job_id, tag_id) VALUES (?, ?)", jobId, tagId);
        }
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
