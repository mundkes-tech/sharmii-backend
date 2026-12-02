package com.shramii.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "app.tracking")
public record TrackingProperties(
        Duration pingTtl,
        Double minMoveMeters
) {

    public double effectiveMinMoveMeters() {
        return minMoveMeters != null ? minMoveMeters : 5.0;
    }
}
