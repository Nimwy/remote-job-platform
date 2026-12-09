package com.remotejobplatform.authservice.dto;

public record AdminActionResult(
        AdminUserResponse user,
        boolean syncPending
) {
}
