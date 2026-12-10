package com.remotejobplatform.jobservice.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record JobCreateRequest(
        @NotBlank @Size(max = 200) String title,
        @NotNull Long categoryId,
        @NotBlank String jobType,
        @NotBlank String description,
        @NotBlank String requirements,
        @NotBlank @Size(max = 150) String location,
        @Size(max = 50) String timezone,
        BigDecimal salaryMin,
        BigDecimal salaryMax,
        @Size(max = 10) String currency,
        Instant expiresAt,
        List<Long> tagIds
) {
}
