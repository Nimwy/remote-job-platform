package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.remotejobplatform.jobservice.chat.ChatToolExecutor;
import com.remotejobplatform.jobservice.chat.ChatToolExecutor.ToolExecution;
import com.remotejobplatform.jobservice.chat.JobRetrievalService.JobContext;
import com.remotejobplatform.jobservice.chat.ToolCallingChatProvider.ToolSpec;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ChatToolExecutorIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ChatToolExecutor toolExecutor;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final JsonMapper mapper = JsonMapper.builder().build();

    @BeforeEach
    void setUp() {
        JobTestData data = new JobTestData(jdbcTemplate);
        data.clean();
        data.seed();
    }

    @Test
    void exposesExpectedPublicToolSchemas() {
        List<ToolSpec> specs = toolExecutor.specs();

        assertThat(specs).extracting(ToolSpec::name)
                .containsExactly("search_jobs", "get_job_detail", "count_jobs", "stats", "list_companies");
        ToolSpec search = specs.getFirst();
        assertThat(search.parameters()).containsEntry("type", "object");
        assertThat(search.parameters().toString())
                .contains("query", "company", "job_type", "salary_min", "salary_max", "location",
                        "currency", "tags", "sort", "limit");
    }

    @Test
    void searchJobsSupportsStructuredFiltersAndSafeOutput() {
        ToolExecution byQuery = toolExecutor.execute("search_jobs", "{\"query\":\"Java\"}", 5);
        JsonNode json = mapper.readTree(byQuery.contentJson());
        assertThat(json.get("total").asInt()).isEqualTo(1);
        assertThat(json.get("jobs").get(0).get("slug").asText()).isEqualTo("java-developer");
        assertThat(json.get("jobs").get(0).get("employment_type").asText()).isEqualTo("Full-time");
        assertThat(json.get("jobs").get(0).has("public_hr_contacts")).isFalse();
        assertThat(byQuery.contentJson()).doesNotContain("/jobs/", "\"id\"", "\"url\"");
        assertThat(byQuery.jobs()).extracting(JobContext::slug).containsExactly("java-developer");

        ToolExecution companyContract = toolExecutor.execute(
                "search_jobs", "{\"company\":\"Corp\",\"job_type\":\"contract\"}", 5);
        assertThat(companyContract.jobs()).extracting(JobContext::slug).containsExactly("old-react-job");

        ToolExecution unknownTag = toolExecutor.execute(
                "search_jobs", "{\"tags\":[\"NoSuchTag\"]}", 5);
        assertThat(unknownTag.jobs()).isEmpty();
        assertThat(mapper.readTree(unknownTag.contentJson()).get("total").asInt()).isZero();
        assertThat(unknownTag.contentJson()).contains("No matching public jobs found");

        ToolExecution clamped = toolExecutor.execute(
                "search_jobs", "{\"limit\":50,\"sort\":\"salary_desc\"}", 5);
        assertThat(clamped.jobs()).hasSize(3);
        assertThat(clamped.jobs().getFirst().slug()).isEqualTo("react-developer");
    }

    @Test
    void getJobDetailReturnsPublicContactsAndRejectsHiddenJobs() {
        ToolExecution detail = toolExecutor.execute(
                "get_job_detail", "{\"id_or_slug\":\"react-developer\"}", 5);
        JsonNode json = mapper.readTree(detail.contentJson());
        assertThat(json.get("found").asBoolean()).isTrue();
        assertThat(json.get("job").get("slug").asText()).isEqualTo("react-developer");
        assertThat(json.get("job").get("description").asText()).isEqualTo("Build web apps");
        assertThat(detail.contentJson())
                .contains("public_hr_contacts", "email", "hr@example.com")
                .doesNotContain("/jobs/", "\"id\"", "\"url\"");
        assertThat(detail.jobs()).extracting(JobContext::slug).containsExactly("react-developer");

        ToolExecution pending = toolExecutor.execute(
                "get_job_detail", "{\"id_or_slug\":\"pending-job\"}", 5);
        assertThat(mapper.readTree(pending.contentJson()).get("found").asBoolean()).isFalse();
        assertThat(pending.jobs()).isEmpty();

        ToolExecution missing = toolExecutor.execute("get_job_detail", "{}", 5);
        assertThat(missing.contentJson()).contains("missing_id_or_slug");
    }

    @Test
    void countStatsAndCompaniesUsePublicData() {
        ToolExecution count = toolExecutor.execute("count_jobs", "{\"company\":\"Corp\"}", 5);
        JsonNode countJson = mapper.readTree(count.contentJson());
        assertThat(countJson.get("total").asInt()).isEqualTo(3);
        assertThat(countJson.get("sample_jobs")).hasSize(3);
        assertThat(count.jobs()).hasSize(3);

        ToolExecution stats = toolExecutor.execute("stats", "{\"group_by\":\"company\"}", 5);
        JsonNode statsJson = mapper.readTree(stats.contentJson());
        assertThat(statsJson.get("total").asInt()).isEqualTo(3);
        JsonNode companyCounts = statsJson.get("sections").get(0).get("counts");
        assertThat(companyCounts.get(0).get("name").asText()).isEqualTo("Corp");
        assertThat(companyCounts.get(0).get("count").asInt()).isEqualTo(3);
        JsonNode salaryStats = statsJson.get("salary_stats");
        assertThat(salaryStats).hasSize(1);
        assertThat(salaryStats.get(0).get("currency").asText()).isEqualTo("USD");
        assertThat(salaryStats.get(0).get("job_count").asInt()).isEqualTo(2);
        assertThat(salaryStats.get(0).get("min").asInt()).isEqualTo(1000);
        assertThat(salaryStats.get(0).get("max").asInt()).isEqualTo(2000);
        assertThat(salaryStats.get(0).get("average").asInt()).isEqualTo(1750);

        ToolExecution byType = toolExecutor.execute("stats", "{\"group_by\":\"job_type\"}", 5);
        JsonNode typeCounts = mapper.readTree(byType.contentJson()).get("sections").get(0).get("counts");
        assertThat(typeCounts.get(0).get("name").asText()).isEqualTo("Full-time");
        assertThat(typeCounts.get(0).get("count").asInt()).isEqualTo(2);
        assertThat(typeCounts.get(1).get("name").asText()).isEqualTo("Contract");
        assertThat(typeCounts.get(1).get("count").asInt()).isEqualTo(1);

        ToolExecution companies = toolExecutor.execute("list_companies", "{}", 5);
        JsonNode companiesJson = mapper.readTree(companies.contentJson());
        assertThat(companiesJson.get("total").asInt()).isEqualTo(1);
        assertThat(companiesJson.get("companies").get(0).get("name").asText()).isEqualTo("Corp");
        assertThat(companiesJson.get("companies").get(0).get("slug").asText()).isEqualTo("corp");
        assertThat(companiesJson.get("companies").get(0).get("job_count").asInt()).isEqualTo(3);
    }

    @Test
    void rejectsUnknownToolsInvalidJsonAndDoesNotIncrementViews() {
        ToolExecution unknown = toolExecutor.execute("delete_all_jobs", "{}", 5);
        assertThat(unknown.contentJson()).contains("unknown_tool");
        assertThat(unknown.jobs()).isEmpty();

        ToolExecution invalid = toolExecutor.execute("search_jobs", "{not json", 5);
        assertThat(invalid.contentJson()).contains("invalid_arguments");

        Long reactId = jdbcTemplate.queryForObject(
                "SELECT id FROM jobs WHERE slug = 'react-developer'", Long.class);
        Integer before = jdbcTemplate.queryForObject(
                "SELECT views FROM jobs WHERE id = ?", Integer.class, reactId);
        toolExecutor.execute("search_jobs", "{\"query\":\"React\"}", 5);
        toolExecutor.execute("get_job_detail", "{\"id_or_slug\":\"react-developer\"}", 5);
        toolExecutor.execute("count_jobs", "{\"query\":\"React\"}", 5);
        toolExecutor.execute("stats", "{}", 5);
        Integer after = jdbcTemplate.queryForObject(
                "SELECT views FROM jobs WHERE id = ?", Integer.class, reactId);
        assertThat(after).isEqualTo(before);
    }
}
