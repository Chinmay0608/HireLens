package com.hirelens.auth.config;

import com.hirelens.apply.discovery.config.ApplyInternalProperties;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Fail-closed startup guardrail ensuring production deployments can never silently run with
 * authentication disabled, combined with the local single-user development profile, or without
 * a strong (>= 32-byte) {@code HIRELENS_INTERNAL_INGEST_SECRET}.
 */
@Component
public class ProductionAuthGuardrail {

    private static final int MIN_INTERNAL_SECRET_BYTES = 32;

    @Autowired
    public ProductionAuthGuardrail(
            Environment environment,
            AuthProperties authProperties,
            ApplyInternalProperties applyInternalProperties) {
        Set<String> activeProfiles = Arrays.stream(environment.getActiveProfiles())
                .map(p -> p.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());

        if (!activeProfiles.contains("prod")) {
            return;
        }

        if (activeProfiles.contains("local")) {
            throw new IllegalStateException(
                    "Invalid Spring profile configuration: 'prod' and 'local' profiles must not be active simultaneously.");
        }

        if (!authProperties.isEnabled()) {
            throw new IllegalStateException(
                    "Fail-closed production security check failed: 'hirelens.auth.enabled' must be true when the 'prod' profile is active.");
        }

        String ingestSecret = applyInternalProperties == null || applyInternalProperties.getIngestSecret() == null
                ? ""
                : applyInternalProperties.getIngestSecret().trim();
        if (ingestSecret.getBytes(StandardCharsets.UTF_8).length < MIN_INTERNAL_SECRET_BYTES) {
            throw new IllegalStateException(
                    "Fail-closed production security check failed: 'hirelens.apply.internal.ingest-secret' "
                            + "(HIRELENS_INTERNAL_INGEST_SECRET) must be at least 32 bytes when the 'prod' profile is active.");
        }
    }
}
