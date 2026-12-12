package com.remotejobplatform.jobservice.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CategoryCreateRequest(
        @NotBlank @Size(max = 100) String name,
        @Size(max = 120) String slug,
        @Min(0) @Max(1_000_000) Integer sortOrder
) {
}
