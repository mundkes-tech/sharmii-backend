package com.shramii.dto;

import java.time.Instant;

public record TrackingErrorResponse(
        String message,
        Instant timestamp
) {
}
