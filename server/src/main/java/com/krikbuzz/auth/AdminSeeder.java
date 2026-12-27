package com.krikbuzz.auth;

import com.krikbuzz.config.AppProps;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Seeds a single ADMIN user on startup using environment-configured credentials.
 * Safe to run repeatedly because it skips creation if the email already exists.
 */
@Component
public class AdminSeeder implements ApplicationRunner {

    private final AuthService authService;
    private final AppProps props;

    public AdminSeeder(AuthService authService, AppProps props) {
        this.authService = authService;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        authService.seedAdminIfMissing(
                props.admin().email(),
                props.admin().password(),
                props.admin().name()
        );
    }
}
