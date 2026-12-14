package com.hirelens.limits;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.agent.fixer.FixerChangeType;
import com.hirelens.analysis.event.AnalysisProgressBroker;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisProgressEvent;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.auth.dto.LoginRequest;
import com.hirelens.auth.dto.RegisterRequest;
import com.hirelens.auth.model.User;
import com.hirelens.auth.repository.UserRepository;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.fixer.dto.UpdateSuggestionRequest;
import com.hirelens.fixer.model.FixerSessionStatus;
import com.hirelens.fixer.model.FixerSuggestion;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.repository.ResumeFixerSessionRepository;
import com.hirelens.fixer.service.FixerSessionMutationStore;
import com.hirelens.limits.config.LimitsProperties;
import com.hirelens.limits.service.RateLimitScope;
import com.hirelens.limits.service.RateLimitService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "hirelens.auth.enabled=true",
    "hirelens.auth.jwt.secret=hirelens-hardening-test-hs256-jwt-secret-32bytes!",
    "hirelens.auth.jwt.issuer=hirelens-hardening-test",
    "hirelens.limits.enabled=true",
    "hirelens.limits.trust-forwarded-headers=true",
    "hirelens.limits.trusted-proxy-cidrs=172.18.0.0/16,127.0.0.1/32",
    "hirelens.limits.rate-limit.auth-login.capacity=1",
    "hirelens.limits.rate-limit.auth-login.window-seconds=60",
    "hirelens.limits.rate-limit.fixer-preview.capacity=1",
    "hirelens.limits.rate-limit.fixer-preview.window-seconds=60",
    "hirelens.limits.rate-limit.fixer-export.capacity=1",
    "hirelens.limits.rate-limit.fixer-export.window-seconds=60",
    "hirelens.limits.rate-limit.fixer-mutate.capacity=1",
    "hirelens.limits.rate-limit.fixer-mutate.window-seconds=60",
    "hirelens.limits.rate-limit.health-check.capacity=2",
    "hirelens.limits.rate-limit.health-check.window-seconds=60",
    "hirelens.limits.sse.max-concurrent-per-user=3",
    "hirelens.limits.sse.max-concurrent-per-analysis=2",
    "hirelens.orchestration.stale-reaper.scheduling-enabled=false"
})
class RateLimitHardeningTest {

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

    @MockitoBean
    private ResumeFixerSessionRepository fixerSessionRepository;

    @MockitoBean
    private FixerSessionMutationStore fixerSessionMutationStore;

    private final Map<String, User> usersByEmail = new ConcurrentHashMap<>();
    private final Map<String, User> usersById = new ConcurrentHashMap<>();

    @BeforeEach
    void setUp() {
        rateLimitService.clearAll();
        usersByEmail.clear();
        usersById.clear();

        when(userRepository.existsByEmail(anyString()))
                .thenAnswer(inv -> usersByEmail.containsKey(inv.getArgument(0, String.class)));
        when(userRepository.findByEmail(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(usersByEmail.get(inv.getArgument(0, String.class))));
        when(userRepository.findById(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(usersById.get(inv.getArgument(0, String.class))));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0, User.class);
            if (u.getId() == null) u.setId(new ObjectId().toHexString());
            usersByEmail.put(u.getEmail(), u);
            usersById.put(u.getId(), u);
            return u;
        });
        doReturn(new Document("ok", 1)).when(mongoTemplate).executeCommand(any(Document.class));
    }

    @Test
    void caffeineRateLimitServiceHandlesHighConcurrencyWithoutSortErrorsAndResistsScanEviction() throws Exception {
        LimitsProperties props = new LimitsProperties();
        props.setEnabled(true);
        props.setMaxTrackedBuckets(500);
        props.getRateLimit().getAuthLogin().setCapacity(2);
        props.getRateLimit().getAuthLogin().setWindowSeconds(300);

        RateLimitService service = new RateLimitService(props);

        // Exhaust hot attacker IP first
        assertThat(service.tryConsume(RateLimitScope.AUTH_LOGIN, "203.0.113.99").allowed()).isTrue();
        assertThat(service.tryConsume(RateLimitScope.AUTH_LOGIN, "203.0.113.99").allowed()).isTrue();
        assertThat(service.tryConsume(RateLimitScope.AUTH_LOGIN, "203.0.113.99").allowed()).isFalse();

        // Concurrent flood of unique keys across 16 threads must never throw (no TimSort race)
        int threads = 16;
        int keysPerThread = 250;
        AtomicInteger unexpectedErrors = new AtomicInteger(0);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                final int tid = t;
                futures.add(pool.submit(() -> {
                    for (int i = 0; i < keysPerThread; i++) {
                        try {
                            service.tryConsume(RateLimitScope.AUTH_LOGIN, "198.51." + tid + "." + (i % 250));
                            // Periodically re-hit hot attacker key (simulates ongoing brute force)
                            if (i % 25 == 0) {
                                service.tryConsume(RateLimitScope.AUTH_LOGIN, "203.0.113.99");
                            }
                        } catch (Throwable ex) {
                            unexpectedErrors.incrementAndGet();
                        }
                    }
                }));
            }
            for (Future<?> f : futures) {
                f.get();
            }
        }

        assertThat(unexpectedErrors.get()).isZero();
        assertThat(service.estimatedTrackedBuckets(RateLimitScope.AUTH_LOGIN)).isLessThanOrEqualTo(600L);
        // Active attacker bucket stays throttled under W-TinyLFU
        assertThat(service.tryConsume(RateLimitScope.AUTH_LOGIN, "203.0.113.99").allowed()).isFalse();
    }

    @Test
    void throttlesFixerPreviewExportMutateAndExternalHealthWhileExemptingDirectLoopbackHealthProbes() throws Exception {
        UserSession user = register("limits-m2@example.com");
        String sessionId = new ObjectId().toHexString();
        ResumeFixerSession session = sampleActiveSession(sessionId, user.id());

        when(fixerSessionRepository.findByIdAndOwnerId(sessionId, user.id())).thenReturn(Optional.of(session));
        when(fixerSessionMutationStore.approveSuggestion(any(), any(), any(), any(), any()))
                .thenReturn(Optional.of(session));
        when(fixerSessionMutationStore.editSuggestion(any(), any(), any(), any(), any(Boolean.class), any(), any()))
                .thenReturn(Optional.of(session));

        // 1. Fixer preview rate limit (capacity 1)
        mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId + "/preview")
                        .header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId + "/preview")
                        .header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.scope").value("FIXER_PREVIEW"));

        // 2. Fixer export rate limit (capacity 1 shared across PDF/DOCX)
        mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId + "/export/pdf")
                        .param("mode", "ATS_FRIENDLY_TEMPLATE")
                        .header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId + "/export/docx")
                        .param("mode", "ATS_FRIENDLY_TEMPLATE")
                        .header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.scope").value("FIXER_EXPORT"));

        // 3. Fixer suggestion mutate rate limit (capacity 1 shared across approve/reject/edit)
        mockMvc.perform(post("/api/v1/fixer/sessions/" + sessionId + "/suggestions/sug-1/approve")
                        .header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/v1/fixer/sessions/" + sessionId + "/suggestions/sug-1")
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new UpdateSuggestionRequest("Updated bullet text with Java 21 APIs", true))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.scope").value("FIXER_MUTATE"));

        // 4. Direct loopback Docker health probe (127.0.0.1, no forwarded headers) is NEVER throttled
        for (int i = 0; i < 6; i++) {
            mockMvc.perform(get("/api/v1/health/ready")
                            .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; }))
                    .andExpect(status().isOk());
        }

        // 5. External health probe IS rate limited (capacity 2)
        mockMvc.perform(get("/api/v1/health/ready")
                        .with(req -> { req.setRemoteAddr("198.51.100.77"); return req; }))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/health/ready")
                        .with(req -> { req.setRemoteAddr("198.51.100.77"); return req; }))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/health/ready")
                        .with(req -> { req.setRemoteAddr("198.51.100.77"); return req; }))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.scope").value("HEALTH_CHECK"));
    }

    @Test
    void enforcesProxyCidrBoundaryAndRejectsSpoofedOrMalformedIpHeaders() throws Exception {
        String loginBody = objectMapper.writeValueAsString(new LoginRequest("nobody@example.com", "WrongPass!1"));

        // 1. Private IP OUTSIDE configured trustedProxyCidrs (10.0.0.5 not in 172.18.0.0/16) cannot spoof headers
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("10.0.0.5"); return req; })
                        .header("X-Real-IP", "203.0.113.1")
                        .header("X-Forwarded-For", "203.0.113.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("10.0.0.5"); return req; })
                        .header("X-Real-IP", "203.0.113.2")
                        .header("X-Forwarded-For", "203.0.113.2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isTooManyRequests());

        // 2. Malformed non-IP X-Real-IP / X-Forwarded-For values are rejected (cannot rotate arbitrary strings)
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("172.18.0.4"); return req; })
                        .header("X-Real-IP", "not-an-ip-1")
                        .header("X-Forwarded-For", "evil.example.com")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("172.18.0.4"); return req; })
                        .header("X-Real-IP", "not-an-ip-2")
                        .header("X-Forwarded-For", "another-garbage-value")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isTooManyRequests());

        // 3. Trusted proxy CIDR (172.18.0.4) with valid XFF isolates external clients and takes precedence over forged X-Real-IP
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("172.18.0.4"); return req; })
                        .header("X-Forwarded-For", "1.1.1.1, 203.0.113.50")
                        .header("X-Real-IP", "198.51.100.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("172.18.0.4"); return req; })
                        .header("X-Forwarded-For", "2.2.2.2, 203.0.113.50")
                        .header("X-Real-IP", "198.51.100.2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void enforcesConcurrentSseSubscriberLimitsPerAnalysisAndPerUser() {
        LimitsProperties props = new LimitsProperties();
        props.setEnabled(true);
        props.getSse().setMaxConcurrentPerAnalysis(2);
        props.getSse().setMaxConcurrentPerUser(3);

        AnalysisProgressBroker broker = new AnalysisProgressBroker(props);

        Analysis a1 = processingAnalysis("an-sse-1", "owner-sse");
        Analysis a2 = processingAnalysis("an-sse-2", "owner-sse");

        SseEmitter e1 = broker.subscribe(a1, null);
        SseEmitter e2 = broker.subscribe(a1, null);
        assertThat(e1).isNotNull();
        assertThat(e2).isNotNull();

        // 3rd stream on same analysis exceeds maxConcurrentPerAnalysis=2
        assertThatThrownBy(() -> broker.subscribe(a1, null))
                .isInstanceOf(HireLensException.class)
                .satisfies(ex -> assertThat(((HireLensException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.CONCURRENT_LIMIT_EXCEEDED));

        // 1st stream on second analysis brings owner total to 3 (maxConcurrentPerUser=3)
        assertThat(broker.subscribe(a2, null)).isNotNull();
        assertThat(broker.activeSubscriberCountForOwner("owner-sse")).isEqualTo(3);

        // 4th stream for same user exceeds maxConcurrentPerUser=3
        assertThatThrownBy(() -> broker.subscribe(a2, null))
                .isInstanceOf(HireLensException.class)
                .satisfies(ex -> assertThat(((HireLensException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.CONCURRENT_LIMIT_EXCEEDED));

        // Terminal publish releases subscribers cleanly
        broker.publish(AnalysisProgressEvent.of(
                "an-sse-1", 5, "ANALYSIS_COMPLETED", AnalysisStatus.COMPLETED, null, null, 85, "Done"));
        assertThat(broker.activeSubscriberCount("an-sse-1")).isZero();
        assertThat(broker.activeSubscriberCountForOwner("owner-sse")).isEqualTo(1);
    }

    private Analysis processingAnalysis(String id, String ownerId) {
        Analysis a = new Analysis();
        a.setId(id);
        a.setOwnerId(ownerId);
        a.setAnalysisStatus(AnalysisStatus.PROCESSING);
        a.setProgressEvents(List.of(AnalysisProgressEvent.of(
                id, 1, "ANALYSIS_STARTED", AnalysisStatus.PROCESSING, null, null, null, "Started")));
        return a;
    }

    private ResumeFixerSession sampleActiveSession(String sessionId, String ownerId) {
        ResumeFixerSession s = new ResumeFixerSession();
        s.setId(sessionId);
        s.setOwnerId(ownerId);
        s.setAnalysisId(new ObjectId().toHexString());
        s.setResumeId(new ObjectId().toHexString());
        s.setOriginalFileName("alex_resume.pdf");
        s.setJobTitle("Backend Engineer");
        s.setOriginalResumeText("EXPERIENCE\nBuilt Java 21 REST APIs with Spring Boot and MongoDB.");
        s.setSessionStatus(FixerSessionStatus.ACTIVE);
        s.setResumeDeleted(false);
        s.setSuggestions(List.of(new FixerSuggestion(
                "sug-1",
                "EXPERIENCE",
                "Built Java 21 REST APIs with Spring Boot and MongoDB.",
                "Designed and built Java 21 REST APIs with Spring Boot and MongoDB.",
                "Improves clarity",
                "Backend APIs",
                "Built Java 21 REST APIs with Spring Boot and MongoDB.",
                FixerChangeType.CLARITY_GRAMMAR_READABILITY,
                90,
                true,
                false,
                Instant.now())));
        s.setCreatedAt(Instant.now());
        s.setUpdatedAt(Instant.now());
        return s;
    }

    private record UserSession(String id, String token) {}

    private UserSession register(String email) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest(email, "StrongPass!2026", "User"))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        return new UserSession(json.get("user").get("id").asText(), json.get("accessToken").asText());
    }
}
