package com.remotejobplatform.jobservice.chat;

import java.util.List;
import java.util.Map;

import com.remotejobplatform.jobservice.chat.JobRetrievalService.JobContext;

/**
 * Kết quả retrieval cho một câu hỏi: danh sách job (search/detail), tổng số (count)
 * hoặc các nhóm thống kê (stats), kèm plan đã dùng.
 */
public record RetrievalOutcome(
        Kind kind,
        List<JobContext> jobs,
        long totalCount,
        List<StatsSection> statsSections,
        ChatQueryPlan plan
) {

    public enum Kind {
        SEARCH,
        COUNT,
        STATS,
        DETAIL
    }

    public record StatsSection(
            ChatQueryPlan.GroupBy groupBy,
            Map<String, Long> counts
    ) {
    }

    public static RetrievalOutcome search(ChatQueryPlan plan, List<JobContext> jobs) {
        List<JobContext> safeJobs = jobs == null ? List.of() : List.copyOf(jobs);
        return new RetrievalOutcome(Kind.SEARCH, safeJobs, safeJobs.size(), List.of(), plan);
    }

    public static RetrievalOutcome detail(ChatQueryPlan plan, List<JobContext> jobs) {
        List<JobContext> safeJobs = jobs == null ? List.of() : List.copyOf(jobs);
        return new RetrievalOutcome(Kind.DETAIL, safeJobs, safeJobs.size(), List.of(), plan);
    }
}
