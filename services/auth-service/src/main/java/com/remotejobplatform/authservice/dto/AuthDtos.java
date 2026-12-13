package com.remotejobplatform.authservice.dto;

import java.time.Instant;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Size(min = 8, max = 100) String password,
            @NotBlank @Size(max = 150) String companyName
    ) {
    }

    public record LoginRequest(
            @NotBlank @Email String email,
            @NotBlank String password
    ) {
    }

    public record ChangePasswordRequest(
            @NotBlank String currentPassword,
            @NotBlank @Size(min = 8, max = 100) String newPassword
    ) {
    }

    public record LoginResult(
            UserResponse user,
            String accessToken,
            String refreshToken
    ) {
    }

    public record MessageResponse(
            String detail
    ) {
    }

    public record UserResponse(
            Long id,
            String role,
            String name,
            String email,
            String companyName,
            String avatar,
            String status,
            Instant createdAt
    ) {
    }
}
