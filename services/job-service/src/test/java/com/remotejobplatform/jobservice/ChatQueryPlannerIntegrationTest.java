package com.remotejobplatform.jobservice;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.remotejobplatform.jobservice.chat.ChatQueryPlan;
import com.remotejobplatform.jobservice.chat.JobRetrievalService;
import com.remotejobplatform.jobservice.chat.JobRetrievalService.JobContext;
import com.remotejobplatform.jobservice.chat.RetrievalOutcome;
import com.remotejobplatform.jobservice.chat.RetrievalOutcome.StatsSection;

class ChatQueryPlannerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JobRetrievalService retrievalService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        JobTestData data = new JobTestData(jdbcTemplate);
        data.clean();
        data.seed();
    }

    @Test
    void plansMultiFilterCombiningCategoryTypeSalaryRangeAndLocation() {
        insertJob(1001L, "backend", "backend-hanoi-fulltime", "Backend Hanoi Fulltime",
                "fulltime", "Ha Noi", "1600", "2400", 0, "approved");
        insertJob(1001L, "backend", "backend-hanoi-contract", "Backend Hanoi Contract",
                "contract", "Ha Noi", "1800", "2600", 0, "approved");

        RetrievalOutcome outcome = retrievalService.retrieveOutcome(
                "Tìm job backend full-time lương từ 1500 đến 3000 USD ở Hà Nội", 5);

        assertThat(outcome.kind()).isEqualTo(RetrievalOutcome.Kind.SEARCH);
        assertThat(outcome.plan().categoryName()).isEqualTo("Backend");
        assertThat(outcome.plan().jobType()).isEqualTo("fulltime");
        assertThat(outcome.plan().salaryMin()).isEqualByComparingTo("1500");
        assertThat(outcome.plan().salaryMax()).isEqualByComparingTo("3000");
        assertThat(outcome.plan().locationName()).isEqualTo("Ha Noi");
        assertThat(outcome.jobs()).extracting(JobContext::slug)
                .containsExactly("backend-hanoi-fulltime");
    }

    @Test
    void supportsSalaryUpperBoundWithMaxPhrase() {
        RetrievalOutcome outcome = retrievalService.retrieveOutcome(
                "Tìm job Frontend lương dưới 1500 USD", 5);

        assertThat(outcome.plan().salaryMin()).isNull();
        assertThat(outcome.plan().salaryMax()).isEqualByComparingTo("1500");
        assertThat(outcome.jobs()).extracting(JobContext::slug)
                .containsExactly("react-developer");
    }

    @Test
    void filtersByCompanyAndCountsOnlyPublicCompanyJobs() {
        insertCompany(2001L, "TechNova");
        insertJob(2001L, "backend", "technova-java", "TechNova Java Backend",
                "fulltime", "Remote", "2000", "3000", 0, "approved", "java");
        insertJob(2001L, "frontend", "technova-frontend", "TechNova Frontend",
                "fulltime", "Ha Noi", "1500", "2500", 0, "approved", "react");
        insertJob(2001L, "backend", "technova-pending", "TechNova Pending",
                "fulltime", "Remote", "2000", "3000", 0, "pending", "java");

        RetrievalOutcome list = retrievalService.retrieveOutcome("TechNova có những job nào?", 5);
        assertThat(list.plan().companyName()).isEqualTo("TechNova");
        assertThat(list.plan().kind()).isEqualTo(ChatQueryPlan.Kind.SEARCH);
        assertThat(list.jobs()).extracting(JobContext::slug)
                .containsExactlyInAnyOrder("technova-java", "technova-frontend");
        assertThat(list.jobs()).noneMatch(job -> "Corp".equals(job.company()));

        RetrievalOutcome count = retrievalService.retrieveOutcome("TechNova có bao nhiêu job?", 5);
        assertThat(count.kind()).isEqualTo(RetrievalOutcome.Kind.COUNT);
        assertThat(count.plan().companyName()).isEqualTo("TechNova");
        assertThat(count.totalCount()).isEqualTo(2);
        assertThat(count.jobs()).extracting(JobContext::slug)
                .containsExactlyInAnyOrder("technova-java", "technova-frontend");

        insertCompany(2002L, "Công Ty Việt");
        insertJob(2002L, "backend", "viet-job", "Viet Job",
                "fulltime", "Remote", "1000", "2000", 0, "approved");
        RetrievalOutcome viet = retrievalService.retrieveOutcome("job của Công Ty Việt", 5);
        assertThat(viet.plan().companyName()).isEqualTo("Công Ty Việt");
        assertThat(viet.jobs()).extracting(JobContext::slug).containsExactly("viet-job");
    }

    @Test
    void countsJobsWithMultiFiltersAndEnglishQuery() {
        RetrievalOutcome count = retrievalService.retrieveOutcome(
                "Có bao nhiêu job Frontend lương trên 1500 USD?", 5);
        assertThat(count.kind()).isEqualTo(RetrievalOutcome.Kind.COUNT);
        assertThat(count.plan().categoryName()).isEqualTo("Frontend");
        assertThat(count.plan().salaryMin()).isEqualByComparingTo("1500");
        assertThat(count.totalCount()).isEqualTo(1);
        assertThat(count.jobs()).extracting(JobContext::slug).containsExactly("react-developer");

        RetrievalOutcome english = retrievalService.retrieveOutcome(
                "How many contract jobs at Corp?", 5);
        assertThat(english.kind()).isEqualTo(RetrievalOutcome.Kind.COUNT);
        assertThat(english.plan().companyName()).isEqualTo("Corp");
        assertThat(english.plan().jobType()).isEqualTo("contract");
        assertThat(english.totalCount()).isEqualTo(1);
        assertThat(english.jobs()).extracting(JobContext::slug).containsExactly("old-react-job");

        RetrievalOutcome zero = retrievalService.retrieveOutcome(
                "Có bao nhiêu job Kubernetes?", 5);
        assertThat(zero.kind()).isEqualTo(RetrievalOutcome.Kind.COUNT);
        assertThat(zero.totalCount()).isZero();
        assertThat(zero.jobs()).isEmpty();
    }

    @Test
    void statsByCompanyJobTypeOverviewAndFiltered() {
        insertCompany(2001L, "TechNova");
        insertJob(2001L, "backend", "technova-java", "TechNova Java Backend",
                "fulltime", "Remote", "2000", "3000", 0, "approved", "java");
        insertJob(2001L, "frontend", "technova-frontend", "TechNova Frontend",
                "fulltime", "Ha Noi", "1500", "2500", 0, "approved", "react");

        RetrievalOutcome byCompany = retrievalService.retrieveOutcome(
                "Thống kê job theo công ty", 5);
        assertThat(byCompany.kind()).isEqualTo(RetrievalOutcome.Kind.STATS);
        assertThat(byCompany.plan().groupBy()).isEqualTo(ChatQueryPlan.GroupBy.COMPANY);
        assertThat(byCompany.totalCount()).isEqualTo(5);
        assertThat(byCompany.jobs()).isEmpty();
        StatsSection companySection = byCompany.statsSections().getFirst();
        assertThat(companySection.groupBy()).isEqualTo(ChatQueryPlan.GroupBy.COMPANY);
        assertThat(companySection.counts())
                .containsEntry("Corp", 3L)
                .containsEntry("TechNova", 2L);
        assertThat(new ArrayList<>(companySection.counts().keySet()))
                .containsExactly("Corp", "TechNova");

        RetrievalOutcome byType = retrievalService.retrieveOutcome(
                "Thống kê job theo hình thức làm việc", 5);
        assertThat(byType.kind()).isEqualTo(RetrievalOutcome.Kind.STATS);
        StatsSection typeSection = byType.statsSections().getFirst();
        assertThat(typeSection.groupBy()).isEqualTo(ChatQueryPlan.GroupBy.JOB_TYPE);
        assertThat(typeSection.counts())
                .containsEntry("fulltime", 4L)
                .containsEntry("contract", 1L);

        RetrievalOutcome overview = retrievalService.retrieveOutcome("thống kê job", 5);
        assertThat(overview.plan().groupBy()).isEqualTo(ChatQueryPlan.GroupBy.OVERVIEW);
        assertThat(overview.statsSections()).hasSize(2);
        assertThat(overview.statsSections().get(0).groupBy())
                .isEqualTo(ChatQueryPlan.GroupBy.JOB_TYPE);
        assertThat(overview.statsSections().get(1).groupBy())
                .isEqualTo(ChatQueryPlan.GroupBy.COMPANY);

        RetrievalOutcome englishOverview = retrievalService.retrieveOutcome("Give me job stats", 5);
        assertThat(englishOverview.kind()).isEqualTo(RetrievalOutcome.Kind.STATS);
        assertThat(englishOverview.plan().groupBy()).isEqualTo(ChatQueryPlan.GroupBy.OVERVIEW);
        assertThat(englishOverview.totalCount()).isEqualTo(5);

        RetrievalOutcome filtered = retrievalService.retrieveOutcome(
                "Thống kê job Java theo công ty", 5);
        assertThat(filtered.kind()).isEqualTo(RetrievalOutcome.Kind.STATS);
        assertThat(filtered.totalCount()).isEqualTo(2);
        assertThat(filtered.statsSections().getFirst().counts())
                .containsEntry("Corp", 1L)
                .containsEntry("TechNova", 1L);
    }

    @Test
    void sortsByNewestSalaryAndAppliesExplicitLimit() {
        insertJob(1001L, "backend", "java-newest", "Java Newest",
                "fulltime", "Remote", "1000", "1500", 0, "approved", "java");
        insertJob(1001L, "backend", "java-high", "Java High",
                "fulltime", "Remote", "5000", "7000", 10, "approved", "java");

        RetrievalOutcome newest = retrievalService.retrieveOutcome("job Java mới nhất", 5);
        assertThat(newest.plan().sortMode()).isEqualTo(ChatQueryPlan.SortMode.NEWEST);
        assertThat(newest.jobs().getFirst().slug()).isEqualTo("java-newest");

        RetrievalOutcome high = retrievalService.retrieveOutcome(
                "sắp xếp job Java theo lương giảm dần", 5);
        assertThat(high.plan().sortMode()).isEqualTo(ChatQueryPlan.SortMode.SALARY_DESC);
        assertThat(high.plan().criteria().salaryRequired()).isTrue();
        assertThat(high.jobs()).extracting(JobContext::slug)
                .containsExactly("java-high", "java-newest", "java-developer");

        RetrievalOutcome limited = retrievalService.retrieveOutcome("Cho tôi top 2 job", 5);
        assertThat(limited.plan().limit()).isEqualTo(2);
        assertThat(limited.jobs()).hasSize(2);
        assertThat(limited.jobs()).extracting(JobContext::slug)
                .containsExactly("java-newest", "react-developer");
    }

    @Test
    void plansPartTimeHighestSalaryAliasesAndAllJobTypes() {
        insertJob(1001L, "frontend", "junior-react-parttime", "Junior React Developer",
                "parttime", "Remote", "600", "1000", 0, "approved");
        insertJob(1001L, "backend", "parttime-lower", "Part Time Lower",
                "parttime", "Remote", "300", "500", 1, "approved");
        insertJob(1001L, "backend", "fulltime-high", "Full Time High",
                "fulltime", "Remote", "5000", "7000", 0, "approved");
        insertJob(1001L, "backend", "freelance-mid", "Freelance Mid",
                "freelance", "Remote", "1500", "2500", 0, "approved");
        insertJob(1001L, "backend", "contract-mid", "Contract Mid",
                "contract", "Remote", "800", "1200", 0, "approved");

        RetrievalOutcome highest = retrievalService.retrieveOutcome(
                "việc bán thời gian nào có lương cao nhất", 5);
        assertThat(highest.kind()).isEqualTo(RetrievalOutcome.Kind.SEARCH);
        assertThat(highest.plan().jobType()).isEqualTo("parttime");
        assertThat(highest.plan().sortMode()).isEqualTo(ChatQueryPlan.SortMode.SALARY_DESC);
        assertThat(highest.plan().criteria().salaryRequired()).isTrue();
        assertThat(highest.plan().criteria().keywords()).isEmpty();
        assertThat(highest.plan().limit()).isEqualTo(5);
        assertThat(highest.jobs()).extracting(JobContext::slug)
                .containsExactly("junior-react-parttime", "parttime-lower");
        assertThat(highest.jobs().getFirst().jobType()).isEqualTo("parttime");

        RetrievalOutcome lowest = retrievalService.retrieveOutcome(
                "job part-time lương thấp nhất", 5);
        assertThat(lowest.plan().jobType()).isEqualTo("parttime");
        assertThat(lowest.plan().sortMode()).isEqualTo(ChatQueryPlan.SortMode.SALARY_ASC);
        assertThat(lowest.jobs().getFirst().slug()).isEqualTo("parttime-lower");

        for (String query : new String[]{
                "job bán thời gian lương cao nhất",
                "job parttime lương cao nhất",
                "part-time job nào lương cao nhất"}) {
            RetrievalOutcome alias = retrievalService.retrieveOutcome(query, 5);
            assertThat(alias.plan().jobType()).isEqualTo("parttime");
            assertThat(alias.plan().sortMode()).isEqualTo(ChatQueryPlan.SortMode.SALARY_DESC);
            assertThat(alias.jobs()).extracting(JobContext::slug)
                    .containsExactly("junior-react-parttime", "parttime-lower");
        }

        RetrievalOutcome fullTime = retrievalService.retrieveOutcome(
                "job toàn thời gian nào lương cao nhất", 5);
        assertThat(fullTime.plan().jobType()).isEqualTo("fulltime");
        assertThat(fullTime.plan().sortMode()).isEqualTo(ChatQueryPlan.SortMode.SALARY_DESC);
        assertThat(fullTime.jobs().getFirst().slug()).isEqualTo("fulltime-high");

        RetrievalOutcome contract = retrievalService.retrieveOutcome(
                "job hợp đồng nào lương cao nhất", 5);
        assertThat(contract.plan().jobType()).isEqualTo("contract");
        assertThat(contract.jobs().getFirst().slug()).isEqualTo("contract-mid");

        RetrievalOutcome freelance = retrievalService.retrieveOutcome(
                "job freelance nào lương cao nhất", 5);
        assertThat(freelance.plan().jobType()).isEqualTo("freelance");
        assertThat(freelance.jobs().getFirst().slug()).isEqualTo("freelance-mid");
    }

    @Test
    void detailIntentReturnsFullPublicDetailWithContacts() {
        RetrievalOutcome detail = retrievalService.retrieveOutcome("Chi tiết Java Developer", 5);
        assertThat(detail.kind()).isEqualTo(RetrievalOutcome.Kind.DETAIL);
        assertThat(detail.jobs()).hasSize(1);
        JobContext java = detail.jobs().getFirst();
        assertThat(java.slug()).isEqualTo("java-developer");
        assertThat(java.description()).isEqualTo("Build APIs");
        assertThat(java.contacts()).anyMatch(contact ->
                contact.channel().equals("email") && contact.value().equals("hr@example.com"));

        RetrievalOutcome english = retrievalService.retrieveOutcome(
                "What are the requirements of React Developer?", 5);
        assertThat(english.kind()).isEqualTo(RetrievalOutcome.Kind.DETAIL);
        assertThat(english.jobs()).extracting(JobContext::slug)
                .containsExactly("react-developer");
        assertThat(english.jobs().getFirst().requirements()).isEqualTo("2+ years React");
        assertThat(english.jobs().getFirst().contacts()).isNotEmpty();

        RetrievalOutcome normal = retrievalService.retrieveOutcome("Tìm job Java Developer", 5);
        assertThat(normal.kind()).isEqualTo(RetrievalOutcome.Kind.SEARCH);
        assertThat(normal.jobs().getFirst().slug()).isEqualTo("java-developer");
        assertThat(normal.jobs().getFirst().contacts()).isEmpty();
    }

    private void insertCompany(long hrUserId, String companyName) {
        jdbcTemplate.update(
                "INSERT INTO hr_profiles (hr_user_id, company_name, account_status, profile_version, synced_at) "
                        + "VALUES (?, ?, 'ACTIVE', 1, ?)",
                hrUserId, companyName, OffsetDateTime.now(ZoneOffset.UTC));
    }

    private void insertJob(long hrUserId, String categorySlug, String slug, String title,
                           String jobType, String location, String salaryMin, String salaryMax,
                           int createdHoursAgo, String status, String... tagSlugs) {
        Long categoryId = jdbcTemplate.queryForObject(
                "SELECT id FROM categories WHERE slug = ?", Long.class, categorySlug);
        OffsetDateTime createdAt = OffsetDateTime.now(ZoneOffset.UTC).minusHours(createdHoursAgo);
        Long jobId = jdbcTemplate.queryForObject("""
                INSERT INTO jobs (hr_user_id, category_id, title, slug, job_type, location, timezone,
                                  salary_min, salary_max, currency, description, requirements, status,
                                  views, expires_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, 'UTC+7', ?, ?, 'USD',
                        'Build systems', 'Relevant experience', ?,
                        0, NULL, ?, ?)
                RETURNING id
                """, Long.class, hrUserId, categoryId, title, slug, jobType, location,
                new BigDecimal(salaryMin), new BigDecimal(salaryMax), status, createdAt, createdAt);
        for (String tagSlug : tagSlugs) {
            Long tagId = jdbcTemplate.queryForObject(
                    "SELECT id FROM tags WHERE slug = ?", Long.class, tagSlug);
            jdbcTemplate.update("INSERT INTO job_tags (job_id, tag_id) VALUES (?, ?)", jobId, tagId);
        }
    }
}
