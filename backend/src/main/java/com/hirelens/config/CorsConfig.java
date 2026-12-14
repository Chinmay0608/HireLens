package com.hirelens.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class CorsConfig implements WebMvcConfigurer {

    private static final Logger log = LoggerFactory.getLogger(CorsConfig.class);

    private static final List<String> ALLOWED_METHODS =
            List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
    private static final List<String> EXPOSED_HEADERS =
            List.of("X-Correlation-Id", "Content-Disposition", "Retry-After", "X-RateLimit-Remaining", "X-Artifact-Sha256");
    private static final Pattern VALID_EXTENSION_ORIGIN =
            Pattern.compile("^chrome-extension://[a-p]{32}$");

    private final List<String> allowedOrigins;

    public CorsConfig(
            @Value("${hirelens.cors.allowed-origins:http://localhost:5173}") String allowedOriginsCsv,
            @Value("${hirelens.cors.allowed-extension-origins:}") String allowedExtensionOriginsCsv) {
        Set<String> combined = new LinkedHashSet<>();
        if (allowedOriginsCsv != null) {
            Arrays.stream(allowedOriginsCsv.split(","))
                    .map(String::trim)
                    .filter(origin -> !origin.isEmpty() && !"*".equals(origin))
                    .forEach(combined::add);
        }
        if (allowedExtensionOriginsCsv != null && !allowedExtensionOriginsCsv.isBlank()) {
            Arrays.stream(allowedExtensionOriginsCsv.split(","))
                    .map(String::trim)
                    .filter(origin -> !origin.isEmpty())
                    .forEach(origin -> {
                        if (origin.contains("*") || !VALID_EXTENSION_ORIGIN.matcher(origin).matches()) {
                            log.warn("Ignoring invalid or wildcard extension CORS origin: '{}'", origin);
                        } else {
                            combined.add(origin);
                        }
                    });
        }
        this.allowedOrigins = new ArrayList<>(combined);
    }

    public List<String> getAllowedOrigins() {
        return List.copyOf(allowedOrigins);
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins(allowedOrigins.toArray(String[]::new))
                .allowedMethods(ALLOWED_METHODS.toArray(String[]::new))
                .allowedHeaders("*")
                .exposedHeaders(EXPOSED_HEADERS.toArray(String[]::new))
                .allowCredentials(false)
                .maxAge(3600);
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins);
        config.setAllowedMethods(ALLOWED_METHODS);
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(EXPOSED_HEADERS);
        config.setAllowCredentials(false);
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
