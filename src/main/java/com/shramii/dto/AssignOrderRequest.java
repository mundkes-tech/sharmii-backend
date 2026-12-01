package com.shramii.dto;

import jakarta.validation.constraints.NotNull;

public record AssignOrderRequest(
        @NotNull(message = "Agent id is required")
        Long agentId
) {
}
