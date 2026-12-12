package com.remotejobplatform.jobservice.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.Size;

public record TagUpdateRequest(
        @Size(max = 50) String name,
        @Size(max = 60) String slug,
        @JsonProperty("is_active") Boolean active
) {
}
