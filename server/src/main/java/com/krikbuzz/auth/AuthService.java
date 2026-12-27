package com.krikbuzz.auth;

import com.krikbuzz.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Handles user registration, login verification with BCrypt, and JWT creation.
 * Always forces role = FAN on public signup regardless of client payload.
 */
@Service
public class AuthService {

    public record UserView(Long id, String email, String name, String role) {
        public static UserView from(User user) {
            return new UserView(user.getId(), user.getEmail(), user.getName(), user.getRole().name().toLowerCase());
        }
    }

    public record AuthResponse(String token, UserView user) {}

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthResponse signup(String email, String password, String name) {
        String normalized = email.trim().toLowerCase();
        if (users.existsByEmailIgnoreCase(normalized)) {
            throw new ApiException(HttpStatus.CONFLICT, "An account with this email already exists");
        }
        // Public signup always assigns FAN; any role sent by a client is never accepted.
        User user = new User(normalized, passwordEncoder.encode(password), name.trim(), User.Role.FAN);
        user = users.save(user);
        return new AuthResponse(jwtService.createToken(user), UserView.from(user));
    }

    @Transactional(readOnly = true)
    public AuthResponse login(String email, String password) {
        String normalized = email.trim().toLowerCase();
        User user = users.findByEmailIgnoreCase(normalized)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Invalid email or password"));
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }
        return new AuthResponse(jwtService.createToken(user), UserView.from(user));
    }

    @Transactional
    public void seedAdminIfMissing(String email, String password, String name) {
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            return;
        }
        String normalized = email.trim().toLowerCase();
        if (users.existsByEmailIgnoreCase(normalized)) {
            return;
        }
        String adminName = (name == null || name.isBlank()) ? "Admin" : name.trim();
        users.save(new User(normalized, passwordEncoder.encode(password), adminName, User.Role.ADMIN));
    }
}
