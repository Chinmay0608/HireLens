package com.hirelens.auth.service;

import com.hirelens.auth.config.AuthProperties;
import com.hirelens.auth.dto.ExtensionTokenDtos.ExtensionSessionDto;
import com.hirelens.auth.dto.ExtensionTokenDtos.ExtensionSessionListResponse;
import com.hirelens.auth.dto.ExtensionTokenDtos.MintExtensionTokenResponse;
import com.hirelens.auth.model.ExtensionSession;
import com.hirelens.auth.model.User;
import com.hirelens.auth.repository.ExtensionSessionRepository;
import com.hirelens.auth.repository.UserRepository;
import com.hirelens.auth.service.JwtTokenService.IssuedExtensionToken;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.TextSanitizer;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Mints, lists, and revokes short-lived scoped extension JWT sessions for the authenticated user.
 */
@Service
public class ExtensionAuthService {

    private static final String DEFAULT_LABEL = "Chrome Extension";
    private static final int MAX_LABEL_LENGTH = 80;

    private final AuthProperties authProperties;
    private final JwtTokenService jwtTokenService;
    private final TokenRevocationService tokenRevocationService;
    private final ExtensionSessionRepository extensionSessionRepository;
    private final UserRepository userRepository;
    private final OwnerContext ownerContext;

    public ExtensionAuthService(
            AuthProperties authProperties,
            JwtTokenService jwtTokenService,
            TokenRevocationService tokenRevocationService,
            ExtensionSessionRepository extensionSessionRepository,
            UserRepository userRepository,
            OwnerContext ownerContext) {
        this.authProperties = authProperties;
        this.jwtTokenService = jwtTokenService;
        this.tokenRevocationService = tokenRevocationService;
        this.extensionSessionRepository = extensionSessionRepository;
        this.userRepository = userRepository;
        this.ownerContext = ownerContext;
    }

    public MintExtensionTokenResponse mintExtensionToken(String rawLabel) {
        if (!authProperties.isEnabled()) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Extension tokens require authentication (hirelens.auth.enabled=true).");
        }
        String ownerId = ownerContext.getCurrentOwnerId();
        String email = userRepository.findById(ownerId).map(User::getEmail).orElse(null);
        String label = sanitizeLabel(rawLabel);

        IssuedExtensionToken issued = jwtTokenService.issueExtensionToken(ownerId, email);
        ExtensionSession session = new ExtensionSession(
                issued.jti(), ownerId, label, issued.issuedAt(), issued.expiresAt());
        extensionSessionRepository.save(session);

        return new MintExtensionTokenResponse(
                issued.token(),
                issued.jti(),
                label,
                issued.audience(),
                issued.scope(),
                issued.issuedAt(),
                issued.expiresAt(),
                issued.expiresInSeconds());
    }

    public ExtensionSessionListResponse listExtensionTokens() {
        String ownerId = ownerContext.getCurrentOwnerId();
        Instant now = Instant.now();
        List<ExtensionSessionDto> items = extensionSessionRepository
                .findByOwnerIdOrderByIssuedAtDesc(ownerId)
                .stream()
                .map(s -> ExtensionSessionDto.from(s, now))
                .toList();
        return new ExtensionSessionListResponse(items);
    }

    public void revokeExtensionToken(String jti) {
        if (!StringUtils.hasText(jti)) {
            throw new HireLensException(ErrorCode.VALIDATION_FAILED, "Token jti is required.");
        }
        String normalizedJti = jti.trim();
        String ownerId = ownerContext.getCurrentOwnerId();

        ExtensionSession session = extensionSessionRepository
                .findByJtiAndOwnerId(normalizedJti, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Extension session not found for jti: " + normalizedJti));

        if (!session.isRevoked()) {
            session.setRevoked(true);
            session.setRevokedAt(Instant.now());
            extensionSessionRepository.save(session);
        }
        tokenRevocationService.revoke(normalizedJti, ownerId, session.getExpiresAt());
    }

    private static String sanitizeLabel(String rawLabel) {
        if (!StringUtils.hasText(rawLabel)) {
            return DEFAULT_LABEL;
        }
        String cleaned = TextSanitizer.normalizeExtractedText(rawLabel).replaceAll("\\s+", " ").trim();
        if (cleaned.isEmpty()) {
            return DEFAULT_LABEL;
        }
        return cleaned.length() > MAX_LABEL_LENGTH ? cleaned.substring(0, MAX_LABEL_LENGTH) : cleaned;
    }
}
