package com.remotejobplatform.jobservice.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record JobListItemResponse(
        Long id,
        String title,
        String slug,
        String companyName,
        String companySlug,
        CategoryResponse category,
        String jobType,
        String location,
        String timezone,
        BigDecimal salaryMin,
        BigDecimal salaryMax,
        String currency,
        List<String> tags,
        List<String> tagSlugs,
        Instant createdAt
) {
}
