package com.example.demo.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Тело POST /api/livekit/token.
 */
public record LiveKitTokenRequest(
        @NotBlank
        @Size(max = 64)
        @Pattern(regexp = "^[a-zA-Z0-9\\-]{1,64}$", message = "латиница, цифры, дефис")
        String roomId,
        @NotBlank
        @Size(max = 96)
        @Pattern(regexp = "^[a-zA-Z0-9_-]{4,96}$", message = "латиница, цифры, _ и -")
        String identity,
        @Size(max = 40) String name
) {}
