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
        String timezone
) {
}
