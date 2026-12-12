package com.remotejobplatform.jobservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record TagCreateRequest(
        @NotBlank @Size(max = 50) String name,
        @Size(max = 60) String slug
) {
}
