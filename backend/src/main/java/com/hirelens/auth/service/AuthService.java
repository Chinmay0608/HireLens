package com.hirelens.auth.service;

import com.hirelens.auth.config.AuthProperties;
import com.hirelens.auth.dto.AuthConfigResponse;
import com.hirelens.auth.dto.AuthResponse;
import com.hirelens.auth.dto.AuthResponse.UserProfileResponse;
import com.hirelens.auth.dto.LoginRequest;
import com.hirelens.auth.dto.RegisterRequest;
import com.hirelens.auth.model.User;
import com.hirelens.auth.repository.UserRepository;
import com.hirelens.auth.service.JwtTokenService.IssuedToken;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final String INVALID_CREDENTIALS_MESSAGE = "Invalid email or password.";
    private static final int BCRYPT_MAX_PASSWORD_BYTES = 72;

    // Precomputed valid BCrypt cost-12 hash used strictly to equalize timing on unknown-email logins.
    private static final String DUMMY_BCRYPT_COST12_HASH =
            "$2a$12$R9h/cIPz0gi.URNNX3kh2OPST9/PgBkqquzi.Ss7KIUgO2t0jWMUW";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService jwtTokenService;
    private final AuthProperties authProperties;
    private final OwnerContext ownerContext;
    private final TokenRevocationService tokenRevocationService;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenService jwtTokenService,
            AuthProperties authProperties,
            OwnerContext ownerContext) {
        this(
                userRepository,
                passwordEncoder,
                jwtTokenService,
                authProperties,
                ownerContext,
                TokenRevocationService.inMemoryOnly());
    }

    @Autowired
    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenService jwtTokenService,
            AuthProperties authProperties,
            OwnerContext ownerContext,
            TokenRevocationService tokenRevocationService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenService = jwtTokenService;
        this.authProperties = authProperties;
        this.ownerContext = ownerContext;
        this.tokenRevocationService = tokenRevocationService != null
                ? tokenRevocationService
                : TokenRevocationService.inMemoryOnly();
    }

    public AuthConfigResponse getConfig() {
        return new AuthConfigResponse(
                authProperties.isEnabled(),
                authProperties.isEnabled() ? "JWT" : "LOCAL_SINGLE_USER");
    }

    public AuthResponse register(RegisterRequest request) {
        assertAuthEnabled();
        validatePasswordUtf8ByteLength(request.password());

        String normalizedEmail = normalizeEmail(request.email());
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new HireLensException(
                    ErrorCode.CONFLICT, "An account with this email address already exists.");
        }

        String displayName = StringUtils.hasText(request.displayName())
                ? request.displayName().trim()
                : normalizedEmail.substring(0, normalizedEmail.indexOf('@'));

        Instant now = Instant.now();
        String passwordHash = passwordEncoder.encode(request.password());
        User user = new User(normalizedEmail, displayName, passwordHash, now);

        User saved;
        try {
            saved = userRepository.save(user);
        } catch (DuplicateKeyException ex) {
            throw new HireLensException(
                    ErrorCode.CONFLICT, "An account with this email address already exists.", ex);
        }

        IssuedToken token = jwtTokenService.issueAccessToken(saved);
        log.info("Registered new user account userId={}", saved.getId());
        return new AuthResponse(
                token.token(),
                "Bearer",
                token.expiresInSeconds(),
                token.expiresAt(),
                UserProfileResponse.from(saved));
    }

    public AuthResponse login(LoginRequest request) {
        assertAuthEnabled();
        String normalizedEmail = normalizeEmail(request.email());
        String rawPassword = request.password() != null ? request.password() : "";
        Optional<User> userOpt = userRepository.findByEmail(normalizedEmail);
        if (userOpt.isEmpty()) {
            // Execute BCrypt cost-12 verification against a dummy hash to reduce email-enumeration timing signals.
            passwordEncoder.matches(rawPassword, DUMMY_BCRYPT_COST12_HASH);
            throw new HireLensException(ErrorCode.UNAUTHORIZED, INVALID_CREDENTIALS_MESSAGE);
        }

        User user = userOpt.get();
        if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            throw new HireLensException(ErrorCode.UNAUTHORIZED, INVALID_CREDENTIALS_MESSAGE);
        }

        IssuedToken token = jwtTokenService.issueAccessToken(user);
        log.info("User login succeeded userId={}", user.getId());
        return new AuthResponse(
                token.token(),
                "Bearer",
                token.expiresInSeconds(),
                token.expiresAt(),
                UserProfileResponse.from(user));
    }

    /**
     * Revokes the currently authenticated JWT access token (by {@code jti}) so it cannot be reused
     * after logout. In local single-user mode without JWT auth, completes cleanly as a no-op.
     */
    public void logoutCurrentToken() {
        if (!authProperties.isEnabled()) {
            return;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
            tokenRevocationService.revoke(jwt.getId(), jwt.getSubject(), jwt.getExpiresAt());
            log.info("Revoked JWT access token on logout userId={}", jwt.getSubject());
        }
    }

    public UserProfileResponse getCurrentUser() {
        if (!authProperties.isEnabled()) {
            String localOwner = ownerContext.getCurrentOwnerId();
            return new UserProfileResponse(localOwner, localOwner + "@local.dev", "Local Dev User", null);
        }
        String authenticatedUserId = ownerContext.getCurrentOwnerId();
        User user = userRepository.findById(authenticatedUserId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.UNAUTHORIZED, "Authenticated user account no longer exists."));
        return UserProfileResponse.from(user);
    }

    private void validatePasswordUtf8ByteLength(String password) {
        if (password != null
                && password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_PASSWORD_BYTES) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Password must not exceed 72 UTF-8 bytes.");
        }
    }

    private void assertAuthEnabled() {
        if (!authProperties.isEnabled()) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Authentication endpoints are disabled in local single-user development mode.");
        }
    }

    private String normalizeEmail(String rawEmail) {
        return rawEmail == null ? "" : rawEmail.trim().toLowerCase(Locale.ROOT);
    }
}
