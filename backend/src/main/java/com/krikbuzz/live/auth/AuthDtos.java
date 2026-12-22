package com.krikbuzz.live.auth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SignupRequest(
            @NotBlank(message = "Email is required")
            @Email(message = "Email must be valid")
            @Size(max = 255, message = "Email must not exceed 255 characters")
            String email,

            @NotBlank(message = "Password is required")
            String password,

            @NotBlank(message = "Name is required")
            @Size(max = 120, message = "Name must not exceed 120 characters")
            String name
    ) {
        public SignupRequest {
            email = EmailNormalizer.normalize(email);
            name = name == null ? null : name.trim();
        }

        @Override
        public String toString() {
            return "SignupRequest{email='" + email + "', name='" + name + "', password=[REDACTED]}";
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LoginRequest(
            @NotBlank(message = "Email is required")
            @Email(message = "Email must be valid")
            String email,

            @NotBlank(message = "Password is required")
            String password
    ) {
        public LoginRequest {
            email = EmailNormalizer.normalize(email);
        }

        @Override
        public String toString() {
            return "LoginRequest{email='" + email + "', password=[REDACTED]}";
        }
    }

    public record UserDto(
            UUID id,
            String email,
            String name,
            Role role
    ) {
        public static UserDto from(User user) {
            return new UserDto(user.getId(), user.getEmail(), user.getName(), user.getRole());
        }
    }

    public record AuthResponse(
            String token,
            UserDto user
    ) {
        @Override
        public String toString() {
            return "AuthResponse{token=[REDACTED], user=" + user + "}";
        }
    }
}
