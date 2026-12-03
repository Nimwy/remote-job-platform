package com.remotejobplatform.jobservice.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record CatalogCategoryResponse(
        Long id,
        String name,
        String slug,
        int sortOrder,
        @JsonProperty("is_active") boolean isActive
) {
}
