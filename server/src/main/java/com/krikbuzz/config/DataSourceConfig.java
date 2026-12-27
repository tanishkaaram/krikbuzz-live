package com.krikbuzz.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/**
 * Configures the JDBC DataSource while accepting either jdbc:postgresql:// or postgresql:// URLs.
 * Lets Neon, Render, and Railway connection strings work directly without manual reformatting.
 */
@Configuration
public class DataSourceConfig {

    public record JdbcSettings(String url, String username, String password) {}

    @Bean
    public DataSource dataSource(
            @Value("${spring.datasource.url}") String rawUrl,
            @Value("${spring.datasource.username:}") String username,
            @Value("${spring.datasource.password:}") String password
    ) {
        JdbcSettings settings = resolveJdbcSettings(rawUrl, username, password);
        HikariDataSource ds = new HikariDataSource();
        ds.setJdbcUrl(settings.url());
        if (settings.username() != null && !settings.username().isBlank()) {
            ds.setUsername(settings.username());
        }
        if (settings.password() != null && !settings.password().isBlank()) {
            ds.setPassword(settings.password());
        }
        // Keep connection pool small for free-tier cloud databases
        ds.setMaximumPoolSize(5);
        ds.setMinimumIdle(1);
        return ds;
    }

    public static JdbcSettings resolveJdbcSettings(String rawUrl, String fallbackUser, String fallbackPass) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalStateException("DATABASE_URL must not be blank");
        }
        String trimmed = rawUrl.trim();
        if (trimmed.startsWith("jdbc:")) {
            return new JdbcSettings(trimmed, fallbackUser, fallbackPass);
        }
        if (trimmed.startsWith("postgresql://") || trimmed.startsWith("postgres://")) {
            String normalized = trimmed.startsWith("postgres://")
                    ? "postgresql://" + trimmed.substring("postgres://".length())
                    : trimmed;
            URI uri = URI.create(normalized);
            String host = uri.getHost();
            int port = uri.getPort() > 0 ? uri.getPort() : 5432;
            String path = uri.getPath() == null ? "" : uri.getPath();
            String query = uri.getRawQuery();
            String jdbcUrl = "jdbc:postgresql://" + host + ":" + port + path
                    + (query != null && !query.isBlank() ? "?" + query : "");

            String user = fallbackUser;
            String pass = fallbackPass;
            String userInfo = uri.getRawUserInfo();
            if (userInfo != null && !userInfo.isBlank()) {
                int colon = userInfo.indexOf(':');
                if (colon >= 0) {
                    user = URLDecoder.decode(userInfo.substring(0, colon), StandardCharsets.UTF_8);
                    pass = URLDecoder.decode(userInfo.substring(colon + 1), StandardCharsets.UTF_8);
                } else {
                    user = URLDecoder.decode(userInfo, StandardCharsets.UTF_8);
                }
            }
            return new JdbcSettings(jdbcUrl, user, pass);
        }
        return new JdbcSettings(trimmed, fallbackUser, fallbackPass);
    }
}
