package com.hirelens.auth.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.apply.discovery.config.ApplyInternalProperties;
import com.hirelens.apply.discovery.security.InternalIngestionAuthFilter;
import com.hirelens.auth.service.JwtTokenService;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.limits.config.LimitsProperties;
import com.hirelens.limits.filter.RateLimitFilter;
import com.hirelens.limits.service.RateLimitService;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import java.util.ArrayList;
import java.util.List;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final AuthProperties authProperties;
    private final JwtTokenService jwtTokenService;
    private final JwtProblemAuthenticationEntryPoint problemEntryPoint;
    private final RateLimitService rateLimitService;
    private final LimitsProperties limitsProperties;
    private final OwnerContext ownerContext;
    private final ObjectMapper objectMapper;
    private final ApplyInternalProperties applyInternalProperties;

    public SecurityConfig(
            AuthProperties authProperties,
            JwtTokenService jwtTokenService,
            JwtProblemAuthenticationEntryPoint problemEntryPoint,
            RateLimitService rateLimitService,
            LimitsProperties limitsProperties,
            OwnerContext ownerContext,
            ObjectMapper objectMapper,
            ApplyInternalProperties applyInternalProperties) {
        this.authProperties = authProperties;
        this.jwtTokenService = jwtTokenService;
        this.problemEntryPoint = problemEntryPoint;
        this.rateLimitService = rateLimitService;
        this.limitsProperties = limitsProperties;
        this.ownerContext = ownerContext;
        this.objectMapper = objectMapper;
        this.applyInternalProperties = applyInternalProperties;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    /**
     * Dedicated highest-priority filter chain for internal worker ingestion routes
     * ({@code /api/internal/v1/**}). Authenticates strictly via HMAC-SHA256 headers and
     * timestamp replay checks even when user auth is disabled in local dev mode.
     */
    @Bean
    @Order(1)
    public SecurityFilterChain internalApiSecurityFilterChain(HttpSecurity http) throws Exception {
        InternalIngestionAuthFilter internalAuthFilter =
                new InternalIngestionAuthFilter(applyInternalProperties, objectMapper);

        http
                .securityMatcher("/api/internal/v1/**")
                .csrf(AbstractHttpConfigurer::disable)
                .cors(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth
                        .anyRequest().hasRole("INTERNAL_WORKER"))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(problemEntryPoint)
                        .accessDeniedHandler(problemEntryPoint))
                .addFilterBefore(internalAuthFilter, AuthorizationFilter.class);

        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        RateLimitFilter rateLimitFilter =
                new RateLimitFilter(rateLimitService, limitsProperties, ownerContext, objectMapper);

        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable);

        if (!authProperties.isEnabled()) {
            http
                    .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                    .addFilterAfter(rateLimitFilter, AuthorizationFilter.class);
            return http.build();
        }

        http
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/api/v1/health", "/api/v1/health/**", "/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/config").permitAll()
                        .requestMatchers("/api/v1/apply/extension/**").hasAnyRole("USER", "EXTENSION")
                        .requestMatchers("/api/v1/apply/autopilot/**").hasAnyRole("USER", "EXTENSION")
                        .requestMatchers(HttpMethod.GET, "/api/v1/apply/drafts/*/resume-file").hasAnyRole("USER", "EXTENSION")
                        .requestMatchers("/api/**").hasRole("USER")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt
                                .decoder(jwtTokenService.getJwtDecoder())
                                .jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint(problemEntryPoint)
                        .accessDeniedHandler(problemEntryPoint))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(problemEntryPoint)
                        .accessDeniedHandler(problemEntryPoint))
                .addFilterAfter(rateLimitFilter, AuthorizationFilter.class);

        return http.build();
    }

    private JwtAuthenticationConverter jwtAuthenticationConverter() {
        String apiAudience = jwtTokenService.resolveAudience();
        String extensionAudience = jwtTokenService.resolveExtensionAudience();

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            List<GrantedAuthority> authorities = new ArrayList<>();
            List<String> aud = jwt.getAudience();
            if (aud != null && aud.contains(apiAudience)) {
                authorities.add(new SimpleGrantedAuthority("ROLE_USER"));
            } else if (aud != null
                    && aud.contains(extensionAudience)
                    && JwtTokenService.EXTENSION_SCOPE.equals(jwt.getClaimAsString("scope"))) {
                authorities.add(new SimpleGrantedAuthority("ROLE_EXTENSION"));
                authorities.add(new SimpleGrantedAuthority("SCOPE_" + JwtTokenService.EXTENSION_SCOPE));
            }
            return authorities;
        });
        return converter;
    }
}
