package com.krikbuzz.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DataSourceConfigTest {

    @Test
    void convertsPostgresqlUriToJdbcWithCredentialsAndQuery() {
        var resolved = DataSourceConfig.resolveJdbcSettings(
                "postgresql://demo_user:p%40ss%3A123@ep-test.ap-southeast-1.aws.neon.tech/neondb?sslmode=require",
                "",
                ""
        );
        assertThat(resolved.url())
                .isEqualTo("jdbc:postgresql://ep-test.ap-southeast-1.aws.neon.tech:5432/neondb?sslmode=require");
        assertThat(resolved.username()).isEqualTo("demo_user");
        assertThat(resolved.password()).isEqualTo("p@ss:123");
    }

    @Test
    void convertsShortPostgresSchemeAndRespectsExplicitPort() {
        var resolved = DataSourceConfig.resolveJdbcSettings(
                "postgres://u:secret@db.example.com:6432/krikbuzz",
                "",
                ""
        );
        assertThat(resolved.url()).isEqualTo("jdbc:postgresql://db.example.com:6432/krikbuzz");
        assertThat(resolved.username()).isEqualTo("u");
        assertThat(resolved.password()).isEqualTo("secret");
    }

    @Test
    void passesStandardJdbcUrlsThroughUnchanged() {
        var resolved = DataSourceConfig.resolveJdbcSettings(
                "jdbc:postgresql://localhost:5432/krikbuzz",
                "krikbuzz",
                "devpass"
        );
        assertThat(resolved.url()).isEqualTo("jdbc:postgresql://localhost:5432/krikbuzz");
        assertThat(resolved.username()).isEqualTo("krikbuzz");
        assertThat(resolved.password()).isEqualTo("devpass");
    }
}
