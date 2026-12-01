package com.shramii.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "app.tracking")
public record TrackingProperties(
        Duration pingTtl
) {
}
