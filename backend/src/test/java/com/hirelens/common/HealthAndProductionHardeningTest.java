package com.hirelens.common;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.auth.dto.LoginRequest;
import com.hirelens.auth.repository.UserRepository;
import com.hirelens.limits.service.RateLimitService;
import java.util.Optional;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("prod")
@TestPropertySource(properties = {
    "MONGODB_URI=mongodb://localhost:27017/hirelens_prod_test",
    "JWT_SECRET=hirelens-prod-profile-test-jwt-secret-key-32bytes!",
    "HIRELENS_INTERNAL_INGEST_SECRET=hirelens-prod-profile-test-ingest-secret-32bytes!",
    "GEMINI_API_KEY=test-placeholder-gemini-key",
    "CORS_ALLOWED_ORIGINS=https://hirelens.example.com",
    "hirelens.limits.rate-limit.auth-login.capacity=1",
    "hirelens.limits.rate-limit.auth-login.window-seconds=60"
})
class HealthAndProductionHardeningTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RateLimitService rateLimitService;

    @MockitoSpyBean
    private MongoTemplate mongoTemplate;

    @MockitoBean
    private UserRepository userRepository;

    @BeforeEach
    void setUp() {
        rateLimitService.clearAll();
        when(userRepository.findByEmail(anyString())).thenReturn(Optional.empty());
    }

    @Test
    void livenessReportsUpAndReadinessReturns503WhenMongoUnavailableAndHidesSensitiveDetails() throws Exception {
        // 1. Liveness always reports 200 UP
        mockMvc.perform(get("/api/v1/health/live"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.javaVersion").doesNotExist());

        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        // 2. Readiness returns 200 UP when Mongo ping succeeds, without exposing javaVersion
        doReturn(new Document("ok", 1)).when(mongoTemplate).executeCommand(any(Document.class));

        mockMvc.perform(get("/api/v1/health/ready"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.databaseStatus").value("UP"));

        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.javaVersion").doesNotExist())
                .andExpect(jsonPath("$.version").doesNotExist())
                .andExpect(jsonPath("$.handledOnVirtualThread").doesNotExist())
                .andExpect(jsonPath("$.database.status").value("UP"))
                .andExpect(jsonPath("$.database.detail").doesNotExist());

        // 3. Readiness & main health return HTTP 503 when MongoDB is unavailable
        doThrow(new RuntimeException("Simulated MongoDB Atlas timeout"))
                .when(mongoTemplate).executeCommand(any(Document.class));

        mockMvc.perform(get("/api/v1/health/ready"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("DOWN"))
                .andExpect(jsonPath("$.databaseStatus").value("DOWN"));

        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("DOWN"))
                .andExpect(jsonPath("$.javaVersion").doesNotExist())
                .andExpect(jsonPath("$.database.status").value("DOWN"));
    }

    @Test
    void forwardedIpHandlingBlocksClientSpoofingWhileHonoringTrustedNginxProxyHeaders() throws Exception {
        String loginBody = objectMapper.writeValueAsString(new LoginRequest("nobody@example.com", "WrongPass!1"));

        // 1. Direct non-proxy public IP cannot bypass rate limits by spoofing X-Forwarded-For / X-Real-IP
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("198.51.100.10"); return req; })
                        .header("X-Forwarded-For", "1.1.1.1")
                        .header("X-Real-IP", "1.1.1.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("198.51.100.10"); return req; })
                        .header("X-Forwarded-For", "2.2.2.2")
                        .header("X-Real-IP", "2.2.2.2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));

        // 2. Trusted Docker/Nginx internal proxy (172.18.0.3) setting X-Real-IP isolates distinct end-users
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("172.18.0.3"); return req; })
                        .header("X-Real-IP", "203.0.113.5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("172.18.0.3"); return req; })
                        .header("X-Real-IP", "203.0.113.5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isTooManyRequests());

        // Different end-user behind same Nginx proxy is unaffected
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("172.18.0.3"); return req; })
                        .header("X-Real-IP", "203.0.113.6")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isUnauthorized());

        // 3. Even if X-Real-IP is absent and a client prepended a spoofed X-Forwarded-For entry,
        // rightmost non-private IP is used so spoofing the leftmost entry cannot bypass throttling
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("172.18.0.3"); return req; })
                        .header("X-Forwarded-For", "9.9.9.1, 203.0.113.7")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("172.18.0.3"); return req; })
                        .header("X-Forwarded-For", "9.9.9.2, 203.0.113.7")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void malformedJsonPayloadReturnsRfc7807BadRequestInsteadOf500() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("198.51.100.99"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{malformed-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.detail").value("Malformed or unreadable JSON request payload."));
    }
}
