package com.deviceops.dto;

import com.deviceops.model.enums.UserRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class AuthDTOs {
    private AuthDTOs() {}

    public record LoginRequest(
        @NotBlank(message = "Username is required")
        String username,
        @NotBlank(message = "Password is required")
        String password
    ) {}

    public record RegisterRequest(
        @NotBlank(message = "Username is required")
        @Size(min = 3, max = 60, message = "Username must be between 3 and 60 characters")
        String username,
        @NotBlank(message = "Email is required")
        @Email(message = "Valid email is required")
        String email,
        @NotBlank(message = "Full name is required")
        @Size(max = 120)
        String fullName,
        @NotBlank(message = "Password is required")
        @Size(min = 6, max = 100, message = "Password must be at least 6 characters")
        String password
    ) {}

    public record UserResponse(
        Long id,
        String username,
        String email,
        String fullName,
        UserRole role,
        boolean active,
        Instant lastLoginAt
    ) {}

    public record AuthResponse(
        String token,
        String tokenType,
        Instant expiresAt,
        UserResponse user
    ) {}
}
