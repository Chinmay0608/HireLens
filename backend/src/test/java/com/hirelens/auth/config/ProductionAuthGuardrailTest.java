package com.hirelens.auth.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hirelens.apply.discovery.config.ApplyInternalProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ProductionAuthGuardrailTest {

    private static ApplyInternalProperties validInternalProperties() {
        ApplyInternalProperties internal = new ApplyInternalProperties();
        internal.setIngestSecret("prod-internal-ingest-secret-minimum-32-bytes!");
        return internal;
    }

    @Test
    void allowsProdProfileWhenAuthAndInternalIngestSecretAreConfigured() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        AuthProperties props = new AuthProperties();
        props.setEnabled(true);

        assertThatCode(() -> new ProductionAuthGuardrail(env, props, validInternalProperties()))
                .doesNotThrowAnyException();
    }

    @Test
    void preservesLocalProfileWithAuthDisabledAndEmptyInternalSecret() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("local");
        AuthProperties props = new AuthProperties();
        props.setEnabled(false);
        ApplyInternalProperties internal = new ApplyInternalProperties();
        internal.setIngestSecret("");

        assertThatCode(() -> new ProductionAuthGuardrail(env, props, internal))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsProdCombinedWithLocalProfile() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod", "local");
        AuthProperties props = new AuthProperties();
        props.setEnabled(true);

        assertThatThrownBy(() -> new ProductionAuthGuardrail(env, props, validInternalProperties()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'prod' and 'local'");
    }

    @Test
    void rejectsProdWhenAuthDisabledByEnvironmentOverride() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        AuthProperties props = new AuthProperties();
        props.setEnabled(false);

        assertThatThrownBy(() -> new ProductionAuthGuardrail(env, props, validInternalProperties()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("hirelens.auth.enabled");
    }

    @Test
    void rejectsProdWhenInternalIngestSecretIsMissingOrTooShort() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        AuthProperties props = new AuthProperties();
        props.setEnabled(true);

        ApplyInternalProperties emptySecret = new ApplyInternalProperties();
        emptySecret.setIngestSecret("");
        assertThatThrownBy(() -> new ProductionAuthGuardrail(env, props, emptySecret))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HIRELENS_INTERNAL_INGEST_SECRET");

        ApplyInternalProperties shortSecret = new ApplyInternalProperties();
        shortSecret.setIngestSecret("short-secret-under-32b");
        assertThatThrownBy(() -> new ProductionAuthGuardrail(env, props, shortSecret))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32 bytes");
    }
}
