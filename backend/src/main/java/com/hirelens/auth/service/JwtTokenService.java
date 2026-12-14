package com.hirelens.auth.service;

import com.hirelens.auth.config.AuthProperties;
import com.hirelens.auth.model.User;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Issues and validates HS256 JWT access tokens with strict signature, issuer, audience, expiry,
 * and server-side {@code jti} revocation checks. Fails fast on startup when authentication is
 * enabled without a >= 256-bit {@code JWT_SECRET}.
 */
@Service
public class JwtTokenService {

    private static final int MIN_SECRET_BYTES = 32;
    public static final String EXTENSION_SCOPE = "apply:extension";

    private final AuthProperties authProperties;
    private final TokenRevocationService tokenRevocationService;
    private final JwtEncoder jwtEncoder;
    private final JwtDecoder jwtDecoder;

    public JwtTokenService(AuthProperties authProperties) {
        this(authProperties, TokenRevocationService.inMemoryOnly());
    }

    @Autowired
    public JwtTokenService(
            AuthProperties authProperties,
            TokenRevocationService tokenRevocationService) {
        this.authProperties = authProperties;
        this.tokenRevocationService = tokenRevocationService != null
                ? tokenRevocationService
                : TokenRevocationService.inMemoryOnly();
        if (authProperties.isEnabled()) {
            SecretKey key = buildValidatedKey(authProperties.getJwt().getSecret());
            this.jwtEncoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key)
                    .macAlgorithm(MacAlgorithm.HS256)
                    .build();

            String expectedAudience = resolveAudience();
            String expectedExtensionAudience = resolveExtensionAudience();
            OAuth2TokenValidator<Jwt> audienceValidator = new JwtClaimValidator<List<String>>(
                    JwtClaimNames.AUD,
                    aud -> aud != null
                            && (aud.contains(expectedAudience) || aud.contains(expectedExtensionAudience)));

            OAuth2TokenValidator<Jwt> revocationValidator = jwt -> {
                String jti = jwt.getId();
                if (!StringUtils.hasText(jti) || this.tokenRevocationService.isRevoked(jti)) {
                    return OAuth2TokenValidatorResult.failure(
                            new OAuth2Error("invalid_token", "Access token has been revoked.", null));
                }
                return OAuth2TokenValidatorResult.success();
            };

            OAuth2TokenValidator<Jwt> validator = new DelegatingOAuth2TokenValidator<>(
                    JwtValidators.createDefaultWithIssuer(authProperties.getJwt().getIssuer()),
                    new JwtTimestampValidator(),
                    audienceValidator,
                    revocationValidator);
            decoder.setJwtValidator(validator);
            this.jwtDecoder = decoder;
        } else {
            this.jwtEncoder = null;
            this.jwtDecoder = null;
        }
    }

    public record IssuedToken(String token, long expiresInSeconds, Instant expiresAt) {
    }

    public record IssuedExtensionToken(
            String token,
            String jti,
            String audience,
            String scope,
            Instant issuedAt,
            Instant expiresAt,
            long expiresInSeconds) {
    }

    public IssuedToken issueAccessToken(User user) {
        if (jwtEncoder == null) {
            throw new IllegalStateException("JWT issuance is disabled when hirelens.auth.enabled=false.");
        }
        Instant now = Instant.now();
        long expirationMinutes = Math.max(1L, authProperties.getJwt().getExpirationMinutes());
        Instant expiresAt = now.plus(expirationMinutes, ChronoUnit.MINUTES);

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(authProperties.getJwt().getIssuer())
                .audience(List.of(resolveAudience()))
                .issuedAt(now)
                .expiresAt(expiresAt)
                .id(UUID.randomUUID().toString())
                .subject(user.getId())
                .claim("email", user.getEmail())
                .build();

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String tokenValue = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(tokenValue, expirationMinutes * 60L, expiresAt);
    }

    /**
     * Mints a short-lived, revocable JWT scoped strictly to the HireLens Apply browser extension
     * ({@code aud = "hirelens-extension"}, {@code scope = "apply:extension"}).
     */
    public IssuedExtensionToken issueExtensionToken(String ownerId, String email) {
        if (jwtEncoder == null) {
            throw new IllegalStateException("JWT issuance is disabled when hirelens.auth.enabled=false.");
        }
        Instant now = Instant.now();
        long expirationMinutes = Math.max(1L, authProperties.getJwt().getExtensionExpirationMinutes());
        Instant expiresAt = now.plus(expirationMinutes, ChronoUnit.MINUTES);
        String jti = UUID.randomUUID().toString();
        String extAudience = resolveExtensionAudience();

        JwtClaimsSet.Builder claimsBuilder = JwtClaimsSet.builder()
                .issuer(authProperties.getJwt().getIssuer())
                .audience(List.of(extAudience))
                .issuedAt(now)
                .expiresAt(expiresAt)
                .id(jti)
                .subject(ownerId)
                .claim("scope", EXTENSION_SCOPE);
        if (StringUtils.hasText(email)) {
            claimsBuilder.claim("email", email);
        }

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String tokenValue = jwtEncoder
                .encode(JwtEncoderParameters.from(header, claimsBuilder.build()))
                .getTokenValue();
        return new IssuedExtensionToken(
                tokenValue, jti, extAudience, EXTENSION_SCOPE, now, expiresAt, expirationMinutes * 60L);
    }

    public JwtDecoder getJwtDecoder() {
        if (jwtDecoder == null) {
            throw new IllegalStateException("JwtDecoder is unavailable when hirelens.auth.enabled=false.");
        }
        return jwtDecoder;
    }

    public String resolveAudience() {
        String configured = authProperties.getJwt().getAudience();
        return StringUtils.hasText(configured) ? configured.trim() : "hirelens-api";
    }

    public String resolveExtensionAudience() {
        String configured = authProperties.getJwt().getExtensionAudience();
        return StringUtils.hasText(configured) ? configured.trim() : "hirelens-extension";
    }

    private SecretKey buildValidatedKey(String rawSecret) {
        if (!StringUtils.hasText(rawSecret)) {
            throw new IllegalStateException(
                    "JWT_SECRET must be configured (at least 32 bytes / 256 bits) when hirelens.auth.enabled=true.");
        }
        byte[] keyBytes = rawSecret.trim().getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "JWT_SECRET is too short (" + keyBytes.length
                            + " bytes). Provide at least 32 bytes (256 bits) for HS256 signing.");
        }
        return new SecretKeySpec(keyBytes, "HmacSHA256");
    }
}
