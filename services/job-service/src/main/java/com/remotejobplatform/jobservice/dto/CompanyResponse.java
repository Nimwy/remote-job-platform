package com.remotejobplatform.jobservice.dto;

public record CompanyResponse(
        String name,
        String slug,
        long jobCount
) {
}
