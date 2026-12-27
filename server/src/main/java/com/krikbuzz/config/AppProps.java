package com.krikbuzz.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Holds typed application settings loaded from application.yml and env vars.
 * Keeps CORS, JWT, admin seed, simulator, and Gemini options in one place.
 */
@ConfigurationProperties(prefix = "app")
public record AppProps(
        Cors cors,
        Jwt jwt,
        Admin admin,
        Simulator simulator,
        Ai ai
) {
    public record Cors(String allowedOrigins) {}
    public record Jwt(String secret, long expirationSeconds) {}
    public record Admin(String email, String password, String name) {}
    public record Simulator(boolean enabled, long intervalMs) {}
    public record Ai(
            String geminiApiKey,
            String geminiModel,
            long commentaryMinIntervalMs,
            int commentaryCacheSize
    ) {}
}
