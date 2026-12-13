package com.remotejobplatform.authservice.dto;

import java.time.Instant;

public record AdminUserResponse(
        Long id,
        String name,
        String email,
        String companyName,
        String status,
        Long jobCount,
        long profileVersion,
        String projectionSync,
        Instant createdAt
) {
}
