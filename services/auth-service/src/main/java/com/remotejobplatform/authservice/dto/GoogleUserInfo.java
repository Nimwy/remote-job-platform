package com.remotejobplatform.authservice.dto;

public record GoogleUserInfo(
        String subject,
        String email,
        String name
) {
}
