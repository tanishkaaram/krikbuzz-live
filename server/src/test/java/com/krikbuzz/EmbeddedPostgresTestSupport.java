package com.krikbuzz;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;

/**
 * Shared test base starting one embedded PostgreSQL instance per test JVM.
 * Runs the real Flyway migrations without requiring Docker to be running.
 */
public abstract class EmbeddedPostgresTestSupport {

    private static final EmbeddedPostgres POSTGRES;

    static {
        try {
            POSTGRES = EmbeddedPostgres.builder().start();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    POSTGRES.close();
                } catch (IOException ignored) {
                }
            }));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to start embedded PostgreSQL", e);
        }
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
        registry.add("app.simulator.enabled", () -> "false");
        registry.add("app.jwt.secret", () -> "test-secret-key-that-is-longer-than-32-characters-12345");
        registry.add("app.admin.email", () -> "admin@krikbuzz.test");
        registry.add("app.admin.password", () -> "StrongAdminPass123!");
        registry.add("app.admin.name", () -> "Test Admin");
    }
}
