package com.shramii.dto;

import jakarta.validation.constraints.NotBlank;

public record VerifyPaymentRequest(
        @NotBlank(message = "Session id is required")
        String sessionId
) {
}
