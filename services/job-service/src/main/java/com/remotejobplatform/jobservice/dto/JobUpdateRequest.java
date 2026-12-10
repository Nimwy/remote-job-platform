package com.remotejobplatform.jobservice.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import jakarta.validation.constraints.Size;

/**
 * PATCH semantics: field `null` = không thay đổi.
 * Vì vậy chưa hỗ trợ xoá giá trị (ví dụ set salary về null) — sẽ bổ sung khi cần.
 */
public record JobUpdateRequest(
        @Size(max = 200) String title,
        Long categoryId,
        String jobType,
        String description,
        String requirements,
        @Size(max = 150) String location,
        @Size(max = 50) String timezone,
        BigDecimal salaryMin,
        BigDecimal salaryMax,
        @Size(max = 10) String currency,
        Instant expiresAt,
        List<Long> tagIds
) {
}
