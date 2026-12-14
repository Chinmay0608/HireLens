package com.hirelens.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.auth.config.AuthProperties;
import com.hirelens.auth.dto.LoginRequest;
import com.hirelens.auth.dto.RegisterRequest;
import com.hirelens.auth.model.RevokedToken;
import com.hirelens.auth.repository.UserRepository;
import com.hirelens.auth.service.AuthService;
import com.hirelens.auth.service.JwtTokenService;
import com.hirelens.auth.service.TokenRevocationService;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.limits.service.RateLimitService;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "hirelens.auth.enabled=true",
    "hirelens.auth.jwt.secret=hirelens-revocation-test-hs256-jwt-secret-key-32b",
    "hirelens.auth.jwt.issuer=hirelens-revocation-test",
    "hirelens.auth.jwt.audience=hirelens-api",
    "hirelens.limits.enabled=false",
    "hirelens.orchestration.stale-reaper.scheduling-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class JwtRevocationAndAuthHardeningTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TokenRevocationService tokenRevocationService;

    @Autowired
    private RateLimitService rateLimitService;

    private String createdUserId;

    @BeforeEach
    void setUp() {
        rateLimitService.clearAll();
        tokenRevocationService.clearInMemory();
        createdUserId = null;
    }

    @AfterEach
    void tearDown() {
        if (createdUserId != null) {
            mongoTemplate.remove(Query.query(Criteria.where("ownerId").is(createdUserId)), RevokedToken.class);
            userRepository.deleteById(createdUserId);
        }
        tokenRevocationService.clearInMemory();
    }

    @Test
    void logoutRevokesJwtServerSideInMongoDbAndRejectsSubsequentRequestsAndWrongAudience() throws Exception {
        String email = "logout-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        MvcResult regRes = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest(email, "StrongPass!2026", "Logout User"))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode json = objectMapper.readTree(regRes.getResponse().getContentAsString());
        createdUserId = json.get("user").get("id").asText();
        String token = json.get("accessToken").asText();

        // 1. Token works before logout
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));

        // 2. Authenticated logout returns 204 and persists revoked jti in MongoDB
        mockMvc.perform(post("/api/v1/auth/logout").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        List<RevokedToken> persistedRevocations = mongoTemplate.find(
                Query.query(Criteria.where("ownerId").is(createdUserId)), RevokedToken.class);
        assertThat(persistedRevocations).hasSize(1);
        assertThat(persistedRevocations.getFirst().getExpiresAt()).isAfter(Instant.now());

        // 3. Subsequent API calls with the revoked token are rejected (even after clearing JVM cache)
        tokenRevocationService.clearInMemory();
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/resumes").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());

        // 4. Token signed with same secret & issuer but wrong audience is rejected (401)
        SecretKeySpec key = new SecretKeySpec(
                "hirelens-revocation-test-hs256-jwt-secret-key-32b".getBytes(StandardCharsets.UTF_8),
                "HmacSHA256");
        NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        JwtClaimsSet wrongAudClaims = JwtClaimsSet.builder()
                .issuer("hirelens-revocation-test")
                .audience(List.of("some-other-service"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plus(10, ChronoUnit.MINUTES))
                .id(UUID.randomUUID().toString())
                .subject(createdUserId)
                .build();
        String wrongAudToken = encoder.encode(
                JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), wrongAudClaims))
                .getTokenValue();

        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + wrongAudToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsPasswordsOver72Utf8BytesAndRunsDummyBcryptOnUnknownEmailLogin() throws Exception {
        // 1. Multi-byte UTF-8 password (40 chars x 2 bytes = 80 bytes > 72 byte BCrypt cap) rejected with 400
        String over72BytesPassword = "é".repeat(40);
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("utf8-pw@example.com", over72BytesPassword, "User"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // 2. Unknown email login still invokes passwordEncoder.matches(...) against dummy BCrypt hash
        UserRepository mockRepo = mock(UserRepository.class);
        PasswordEncoder mockEncoder = mock(PasswordEncoder.class);
        when(mockRepo.findByEmail("unknown@example.com")).thenReturn(Optional.empty());
        when(mockEncoder.matches(anyString(), anyString())).thenReturn(false);

        AuthProperties props = new AuthProperties();
        props.setEnabled(true);
        props.getJwt().setSecret("unit-test-secret-key-with-at-least-32-bytes!!");
        AuthService unitAuthService = new AuthService(
                mockRepo, mockEncoder, new JwtTokenService(props), props, () -> "owner");

        assertThatThrownBy(() -> unitAuthService.login(new LoginRequest("unknown@example.com", "AnyPass!2026")))
                .isInstanceOf(HireLensException.class)
                .satisfies(ex -> assertThat(((HireLensException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.UNAUTHORIZED));

        verify(mockEncoder).matches(anyString(), anyString());
    }
}
