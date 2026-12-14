package com.hirelens.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.auth.config.AuthProperties;
import com.hirelens.auth.dto.LoginRequest;
import com.hirelens.auth.dto.RegisterRequest;
import com.hirelens.auth.model.User;
import com.hirelens.auth.repository.UserRepository;
import com.hirelens.auth.service.JwtTokenService;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "hirelens.auth.enabled=true",
    "hirelens.auth.jwt.secret=" + AuthControllerIntegrationTest.TEST_JWT_SECRET,
    "hirelens.auth.jwt.issuer=" + AuthControllerIntegrationTest.TEST_JWT_ISSUER,
    "hirelens.auth.jwt.expiration-minutes=60"
})
class AuthControllerIntegrationTest {

    static final String TEST_JWT_SECRET = "hirelens-test-hs256-jwt-secret-key-at-least-32-bytes!";
    static final String TEST_JWT_ISSUER = "hirelens-test";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private UserRepository userRepository;

    private final Map<String, User> usersById = new ConcurrentHashMap<>();
    private final Map<String, User> usersByEmail = new ConcurrentHashMap<>();

    @BeforeEach
    void setUpInMemoryUserRepository() {
        usersById.clear();
        usersByEmail.clear();

        when(userRepository.existsByEmail(anyString()))
                .thenAnswer(inv -> usersByEmail.containsKey(inv.getArgument(0, String.class)));
        when(userRepository.findByEmail(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(usersByEmail.get(inv.getArgument(0, String.class))));
        when(userRepository.findById(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(usersById.get(inv.getArgument(0, String.class))));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0, User.class);
            if (u.getId() == null) {
                u.setId(new ObjectId().toHexString());
            }
            usersById.put(u.getId(), u);
            usersByEmail.put(u.getEmail(), u);
            return u;
        });
    }

    @Test
    void publicConfigAndHealthAreAccessibleWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/auth/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authEnabled").value(true))
                .andExpect(jsonPath("$.mode").value("JWT"));

        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void protectedEndpointsRejectUnauthenticatedRequestsWithRfc7807Unauthorized() throws Exception {
        for (String path : new String[] {"/api/v1/auth/me", "/api/v1/resumes", "/api/v1/analyses", "/api/v1/fixer/sessions"}) {
            mockMvc.perform(get(path))
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                    .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));
        }
    }

    @Test
    void registerHashesPasswordIssuesValidJwtAndPreventsCaseInsensitiveDuplicates() throws Exception {
        MvcResult registerResult = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("Alice.Dev@Example.com", "StrongPass!2026", "Alice Dev"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.expiresInSeconds").value(3600))
                .andExpect(jsonPath("$.user.email").value("alice.dev@example.com"))
                .andExpect(jsonPath("$.user.displayName").value("Alice Dev"))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                .andReturn();

        JsonNode registerJson = objectMapper.readTree(registerResult.getResponse().getContentAsString());
        String token = registerJson.get("accessToken").asText();
        String userId = registerJson.get("user").get("id").asText();

        User persisted = usersById.get(userId);
        assertThat(persisted).isNotNull();
        assertThat(persisted.getPasswordHash()).isNotEqualTo("StrongPass!2026");
        assertThat(persisted.getPasswordHash()).startsWith("$2");
        assertThat(passwordEncoder.matches("StrongPass!2026", persisted.getPasswordHash())).isTrue();

        // Duplicate email with different casing returns 409 CONFLICT
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("alice.dev@example.com", "AnotherPass!2026", "Alice Two"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICT"));

        // Issued JWT authenticates /api/v1/auth/me
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(userId))
                .andExpect(jsonPath("$.email").value("alice.dev@example.com"));
    }

    @Test
    void registerRejectsInvalidEmailOrShortPassword() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("not-an-email", "short", "Bad User"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
    }

    @Test
    void loginSucceedsWithValidCredentialsAndReturnsIdenticalUnauthorizedForWrongPasswordOrUnknownEmail()
            throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("bob@example.com", "BobSecret#99", "Bob"))))
                .andExpect(status().isCreated());

        // Valid login
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("BOB@example.com", "BobSecret#99"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.user.email").value("bob@example.com"));

        // Wrong password
        MvcResult wrongPassword = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("bob@example.com", "WrongPass#99"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"))
                .andReturn();

        // Unknown email -> same generic detail (no account enumeration)
        MvcResult unknownEmail = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest("nobody@example.com", "WrongPass#99"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"))
                .andReturn();

        String wrongPassDetail = objectMapper.readTree(wrongPassword.getResponse().getContentAsString())
                .get("detail").asText();
        String unknownEmailDetail = objectMapper.readTree(unknownEmail.getResponse().getContentAsString())
                .get("detail").asText();
        assertThat(wrongPassDetail).isEqualTo(unknownEmailDetail);
    }

    @Test
    void rejectsExpiredTamperedAndWrongIssuerJwtTokens() throws Exception {
        // 1. Expired JWT (expired 10 minutes ago, beyond default clock skew)
        String expiredToken = signCustomToken(
                TEST_JWT_SECRET,
                TEST_JWT_ISSUER,
                new ObjectId().toHexString(),
                Instant.now().minus(15, ChronoUnit.MINUTES),
                Instant.now().minus(10, ChronoUnit.MINUTES));

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        // 2. Signed with wrong secret (invalid signature)
        String wrongSecretToken = signCustomToken(
                "different-attacker-secret-key-at-least-32-bytes-long!",
                TEST_JWT_ISSUER,
                new ObjectId().toHexString(),
                Instant.now(),
                Instant.now().plus(30, ChronoUnit.MINUTES));

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + wrongSecretToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        // 3. Wrong issuer
        String wrongIssuerToken = signCustomToken(
                TEST_JWT_SECRET,
                "untrusted-issuer",
                new ObjectId().toHexString(),
                Instant.now(),
                Instant.now().plus(30, ChronoUnit.MINUTES));

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + wrongIssuerToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        // 4. Malformed garbage token
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer not.a.valid.jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));
    }

    @Test
    void jwtTokenServiceFailsFastWhenSecretIsMissingOrTooShort() {
        AuthProperties missingSecret = new AuthProperties();
        missingSecret.setEnabled(true);
        missingSecret.getJwt().setSecret("");
        assertThatThrownBy(() -> new JwtTokenService(missingSecret))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");

        AuthProperties shortSecret = new AuthProperties();
        shortSecret.setEnabled(true);
        shortSecret.getJwt().setSecret("too-short-secret");
        assertThatThrownBy(() -> new JwtTokenService(shortSecret))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32 bytes");
    }

    private static String signCustomToken(
            String secret, String issuer, String subject, Instant issuedAt, Instant expiresAt) {
        SecretKey key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(subject)
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }
}
