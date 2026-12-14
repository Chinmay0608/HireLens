package com.hirelens.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "hirelens.auth")
public class AuthProperties {

    private boolean enabled = true;
    private final Jwt jwt = new Jwt();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Jwt getJwt() {
        return jwt;
    }

    public static class Jwt {
        private String secret = "";
        private String issuer = "hirelens";
        private String audience = "hirelens-api";
        private String extensionAudience = "hirelens-extension";
        private long expirationMinutes = 60;
        private long extensionExpirationMinutes = 60;

        public String getSecret() {
            return secret;
        }

        public void setSecret(String secret) {
            this.secret = secret;
        }

        public String getIssuer() {
            return issuer;
        }

        public void setIssuer(String issuer) {
            this.issuer = issuer;
        }

        public String getAudience() {
            return audience;
        }

        public void setAudience(String audience) {
            this.audience = audience;
        }

        public String getExtensionAudience() {
            return extensionAudience;
        }

        public void setExtensionAudience(String extensionAudience) {
            this.extensionAudience = extensionAudience;
        }

        public long getExpirationMinutes() {
            return expirationMinutes;
        }

        public void setExpirationMinutes(long expirationMinutes) {
            this.expirationMinutes = expirationMinutes;
        }

        public long getExtensionExpirationMinutes() {
            return extensionExpirationMinutes;
        }

        public void setExtensionExpirationMinutes(long extensionExpirationMinutes) {
            this.extensionExpirationMinutes = extensionExpirationMinutes;
        }
    }
}
