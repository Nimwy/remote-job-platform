package com.remotejobplatform.jobservice.dto;

import java.math.BigDecimal;
import java.util.List;

public record JobSearchCriteria(
        String q,
        String category,
        List<String> tags,
        String jobType,
        BigDecimal salaryMin,
        BigDecimal salaryMax,
        String location,
        String timezone,
        String companySlug,
        String sort,
        List<String> keywords,
        boolean salaryRequired
) {

    public JobSearchCriteria(String q,
                             String category,
                             List<String> tags,
                             String jobType,
                             BigDecimal salaryMin,
                             BigDecimal salaryMax,
                             String location,
                             String timezone,
                             String companySlug,
                             String sort) {
        this(q, category, tags, jobType, salaryMin, salaryMax, location, timezone,
                companySlug, sort, null, false);
    }

    public JobSearchCriteria(String q,
                             String category,
                             List<String> tags,
                             String jobType,
                             BigDecimal salaryMin,
                             BigDecimal salaryMax,
                             String location,
                             String timezone) {
        this(q, category, tags, jobType, salaryMin, salaryMax, location, timezone,
                null, null);
    }
}
