package com.remotejobplatform.jobservice.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record HrJobResponse(
        Long id,
        String title,
        String slug,
        CategoryResponse category,
        String jobType,
        String location,
        String timezone,
        BigDecimal salaryMin,
        BigDecimal salaryMax,
        String currency,
        String description,
        String requirements,
        String status,
        String rejectionReason,
        int views,
        Instant expiresAt,
        List<String> tags,
        Instant createdAt,
        Instant updatedAt
) {
}
