package com.remotejobplatform.jobservice.chat;

import java.math.BigDecimal;
import java.util.List;

import com.remotejobplatform.jobservice.dto.JobSearchCriteria;

/**
 * Kế hoạch truy vấn deterministic do {@link ChatQueryPlanner} tạo từ câu hỏi người dùng.
 * Mọi truy vấn job đều đi qua {@link com.remotejobplatform.jobservice.service.PublicJobQueryService}.
 */
public record ChatQueryPlan(
        Kind kind,
        JobSearchCriteria criteria,
        int limit,
        GroupBy groupBy,
        SortMode sortMode,
        boolean detailRequested,
        boolean comparison,
        String companyName,
        String categoryName,
        List<String> tagNames,
        String jobType,
        String locationName,
        BigDecimal salaryMin,
        BigDecimal salaryMax,
        boolean explicitLimitRequested
) {

    public enum Kind {
        SEARCH,
        COUNT,
        STATS
    }

    public enum GroupBy {
        OVERVIEW,
        COMPANY,
        JOB_TYPE,
        CATEGORY,
        LOCATION
    }

    public enum SortMode {
        NEWEST,
        SALARY_DESC,
        SALARY_ASC
    }

    public ChatQueryPlan {
        tagNames = tagNames == null ? List.of() : List.copyOf(tagNames);
    }

    public ChatQueryPlan(Kind kind,
                         JobSearchCriteria criteria,
                         int limit,
                         GroupBy groupBy,
                         SortMode sortMode,
                         boolean detailRequested,
                         boolean comparison,
                         String companyName,
                         String categoryName,
                         List<String> tagNames,
                         String jobType,
                         String locationName,
                         BigDecimal salaryMin,
                         BigDecimal salaryMax) {
        this(kind, criteria, limit, groupBy, sortMode, detailRequested, comparison,
                companyName, categoryName, tagNames, jobType, locationName, salaryMin, salaryMax, false);
    }
}
