package com.example.booking.service;

import com.example.booking.common.ApiException;
import com.example.booking.domain.AuthSession;
import com.example.booking.domain.Role;
import com.example.booking.domain.User;
import com.example.booking.repository.AuthSessionRepository;
import com.example.booking.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Accounts and login. Passwords are BCrypt-hashed; tokens are random and stored only as SHA-256 hashes. */
@Service
public class AuthService {

    private static final Duration SESSION_TTL = Duration.ofDays(30);
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final AuthSessionRepository sessions;
    private final PasswordEncoder passwords = new BCryptPasswordEncoder();

    public AuthService(UserRepository users, AuthSessionRepository sessions) {
        this.users = users;
        this.sessions = sessions;
    }

    @Transactional
    public User signup(String rawEmail, String password, String rawRole) {
        String email = normaliseEmail(rawEmail);
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) {
            throw new ApiException(400, "invalid_email", "Enter a valid email address");
        }
        if (password == null || password.length() < 8 || password.length() > 200) {
            throw new ApiException(400, "invalid_password", "Password must be 8 to 200 characters");
        }
        Role role = parseRole(rawRole);
        if (users.findByEmail(email).isPresent()) {
            throw new ApiException(409, "email_taken", "An account with this email already exists");
        }
        try {
            return users.saveAndFlush(new User(email, passwords.encode(password), role));
        } catch (DataIntegrityViolationException e) {
            // Two signups with the same email raced past the check above. The unique index catches it.
            throw new ApiException(409, "email_taken", "An account with this email already exists");
        }
    }

    @Transactional
    public String login(String rawEmail, String password) {
        User user = users.findByEmail(normaliseEmail(rawEmail)).orElse(null);
        if (user == null || password == null || !passwords.matches(password, user.getPasswordHash())) {
            throw new ApiException(401, "invalid_credentials", "Wrong email or password");
        }
        String token = newToken();
        sessions.save(new AuthSession(sha256Hex(token), user.getId(), Instant.now()));
        return token;
    }

    /** Resolves an "Authorization: Bearer <token>" header to the signed-in user, or throws 401. */
    @Transactional(readOnly = true)
    public User authenticate(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw unauthenticated();
        }
        String token = authorization.substring("Bearer ".length()).trim();
        AuthSession session = sessions.findById(sha256Hex(token)).orElseThrow(AuthService::unauthenticated);
        if (session.getCreatedAt().plus(SESSION_TTL).isBefore(Instant.now())) {
            throw unauthenticated();
        }
        return users.findById(session.getUserId()).orElseThrow(AuthService::unauthenticated);
    }

    private static ApiException unauthenticated() {
        return new ApiException(401, "unauthenticated", "Log in first");
    }

    private static String normaliseEmail(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    private static Role parseRole(String raw) {
        String value = raw == null ? "user" : raw.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "user" -> Role.USER;
            case "organiser" -> Role.ORGANISER;
            default -> throw new ApiException(400, "invalid_role", "role must be 'user' or 'organiser'");
        };
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
