package com.remotejobplatform.jobservice.chat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import com.remotejobplatform.jobservice.chat.JobRetrievalService.JobContext;

/**
 * Kết quả retrieval cho một câu hỏi: danh sách job (search/detail), tổng số (count),
 * các nhóm thống kê (stats) + thống kê lương, kèm plan gốc và các filter đã nới nếu có.
 */
public record RetrievalOutcome(
        Kind kind,
        List<JobContext> jobs,
        long totalCount,
        List<StatsSection> statsSections,
        ChatQueryPlan plan,
        List<SalaryStats> salaryStats,
        List<RelaxedFilter> relaxedFilters
) {

    public enum Kind {
        SEARCH,
        COUNT,
        STATS,
        DETAIL
    }

    public enum RelaxedFilter {
        LOCATION,
        SALARY,
        COMPANY,
        JOB_TYPE
    }

    public record StatsSection(
            ChatQueryPlan.GroupBy groupBy,
            Map<String, Long> counts
    ) {
    }

    public record SalaryStats(
            String currency,
            long jobCount,
            BigDecimal minSalary,
            BigDecimal maxSalary,
            BigDecimal avgSalary
    ) {
    }

    public RetrievalOutcome {
        jobs = jobs == null ? List.of() : List.copyOf(jobs);
        statsSections = statsSections == null ? List.of() : List.copyOf(statsSections);
        salaryStats = salaryStats == null ? List.of() : List.copyOf(salaryStats);
        relaxedFilters = relaxedFilters == null ? List.of() : List.copyOf(relaxedFilters);
    }

    public RetrievalOutcome(Kind kind,
                            List<JobContext> jobs,
                            long totalCount,
                            List<StatsSection> statsSections,
                            ChatQueryPlan plan) {
        this(kind, jobs, totalCount, statsSections, plan, List.of(), List.of());
    }

    public static RetrievalOutcome search(ChatQueryPlan plan, List<JobContext> jobs) {
        return search(plan, jobs, List.of());
    }

    public static RetrievalOutcome search(ChatQueryPlan plan,
                                          List<JobContext> jobs,
                                          List<RelaxedFilter> relaxedFilters) {
        List<JobContext> safeJobs = jobs == null ? List.of() : List.copyOf(jobs);
        return new RetrievalOutcome(Kind.SEARCH, safeJobs, safeJobs.size(), List.of(), plan,
                List.of(), relaxedFilters);
    }

    public static RetrievalOutcome detail(ChatQueryPlan plan, List<JobContext> jobs) {
        List<JobContext> safeJobs = jobs == null ? List.of() : List.copyOf(jobs);
        return new RetrievalOutcome(Kind.DETAIL, safeJobs, safeJobs.size(), List.of(), plan);
    }
}
