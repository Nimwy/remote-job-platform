package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;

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
    void retrievingDoesNotIncrementViews() {
        Integer before = jdbcTemplate.queryForObject(
                "SELECT views FROM jobs WHERE slug = 'java-developer'", Integer.class);

        retrievalService.retrieve("Java", 5);

        Integer after = jdbcTemplate.queryForObject(
                "SELECT views FROM jobs WHERE slug = 'java-developer'", Integer.class);
        assertThat(after).isEqualTo(before);
    }
}
