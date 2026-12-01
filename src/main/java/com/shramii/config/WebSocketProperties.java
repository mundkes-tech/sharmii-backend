package com.shramii.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "app.ws")
public record WebSocketProperties(
        List<String> allowedOrigins
) {

    public String[] allowedOriginPatterns() {
        if (allowedOrigins == null || allowedOrigins.isEmpty()) {
            return new String[]{"http://localhost:*"};
        }
        return allowedOrigins.toArray(String[]::new);
    }
}
