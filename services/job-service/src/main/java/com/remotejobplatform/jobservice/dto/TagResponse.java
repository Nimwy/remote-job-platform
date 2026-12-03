package com.remotejobplatform.jobservice.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record TagResponse(
        Long id,
        String name,
        String slug,
        @JsonProperty("is_active") boolean isActive
) {
}
