package com.hirelens.limits;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.agent.fixer.FixerChangeType;
import com.hirelens.agent.fixer.ResumeFixerAgent;
import com.hirelens.agent.fixer.ResumeFixerAgent.FixerExecutionOutput;
import com.hirelens.agent.fixer.ResumeFixerPlan;
import com.hirelens.agent.fixer.ResumeFixerPlan.GeneratedSuggestion;
import com.hirelens.ai.AiExecutionMetadata;
import com.hirelens.analysis.dto.CreateMultiAgentAnalysisRequest;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.orchestrator.MultiAgentOrchestrator;
import com.hirelens.analysis.repository.AnalysisRepository;
import com.hirelens.auth.dto.LoginRequest;
import com.hirelens.auth.dto.RegisterRequest;
import com.hirelens.auth.model.User;
import com.hirelens.auth.repository.UserRepository;
import com.hirelens.fixer.dto.CreateFixerSessionRequest;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.repository.ResumeFixerSessionRepository;
import com.hirelens.limits.service.RateLimitService;
import com.hirelens.resume.TestDocumentFixtures;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.repository.ResumeRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "hirelens.auth.enabled=true",
    "hirelens.auth.jwt.secret=hirelens-limits-test-hs256-jwt-secret-key-32bytes!",
    "hirelens.auth.jwt.issuer=hirelens-limits-test",
    "hirelens.auth.jwt.expiration-minutes=60",
    "hirelens.limits.enabled=true",
    "hirelens.limits.trust-forwarded-headers=false",
    "hirelens.limits.rate-limit.auth-register.capacity=2",
    "hirelens.limits.rate-limit.auth-register.window-seconds=60",
    "hirelens.limits.rate-limit.auth-login.capacity=2",
    "hirelens.limits.rate-limit.auth-login.window-seconds=60",
    "hirelens.limits.rate-limit.resume-upload.capacity=5",
    "hirelens.limits.rate-limit.resume-upload.window-seconds=60",
    "hirelens.limits.rate-limit.analysis-create.capacity=2",
    "hirelens.limits.rate-limit.analysis-create.window-seconds=60",
    "hirelens.limits.rate-limit.fixer-create.capacity=3",
    "hirelens.limits.rate-limit.fixer-create.window-seconds=60",
    "hirelens.limits.quota.max-analyses-per-day=2",
    "hirelens.limits.quota.max-fixer-sessions-per-day=2",
    "hirelens.limits.quota.max-concurrent-analyses-per-user=1",
    "hirelens.limits.quota.prevent-duplicate-in-flight-analysis=true",
    "hirelens.limits.storage.max-active-resumes-per-user=2"
})
class RateLimitAndQuotaIntegrationTest {

    private static final String SAMPLE_JD_A =
            "Seeking a Senior Java 21 and Spring Boot 3 Backend Engineer experienced with MongoDB Atlas and REST APIs.";
    private static final String SAMPLE_JD_B =
            "Hiring a Staff Distributed Systems Java Engineer with Spring Boot, Kafka, and microservices leadership.";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RateLimitService rateLimitService;

    @Autowired
    private com.hirelens.limits.service.UsageQuotaService usageQuotaService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private ResumeRepository resumeRepository;

    @MockitoBean
    private AnalysisRepository analysisRepository;

    @MockitoBean
    private ResumeFixerSessionRepository fixerSessionRepository;

    @MockitoBean
    private MultiAgentOrchestrator multiAgentOrchestrator;

    @MockitoBean
    private ResumeFixerAgent resumeFixerAgent;

    private final Map<String, User> usersById = new ConcurrentHashMap<>();
    private final Map<String, User> usersByEmail = new ConcurrentHashMap<>();
    private final Map<String, Resume> resumesById = new ConcurrentHashMap<>();
    private final Map<String, Analysis> analysesById = new ConcurrentHashMap<>();
    private final Map<String, ResumeFixerSession> sessionsById = new ConcurrentHashMap<>();

    @BeforeEach
    void resetState() {
        rateLimitService.clearAll();
        usageQuotaService.clearRuntimeTracking();
        usersById.clear();
        usersByEmail.clear();
        resumesById.clear();
        analysesById.clear();
        sessionsById.clear();

        when(userRepository.existsByEmail(anyString()))
                .thenAnswer(inv -> usersByEmail.containsKey(inv.getArgument(0, String.class)));
        when(userRepository.findByEmail(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(usersByEmail.get(inv.getArgument(0, String.class))));
        when(userRepository.findById(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(usersById.get(inv.getArgument(0, String.class))));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0, User.class);
            if (u.getId() == null) u.setId(new ObjectId().toHexString());
            usersById.put(u.getId(), u);
            usersByEmail.put(u.getEmail(), u);
            return u;
        });

        when(resumeRepository.existsByOwnerIdAndContentHash(anyString(), anyString())).thenReturn(false);
        when(resumeRepository.countByOwnerId(anyString())).thenAnswer(inv -> {
            String owner = inv.getArgument(0, String.class);
            return resumesById.values().stream().filter(r -> owner.equals(r.getOwnerId())).count();
        });
        when(resumeRepository.findByIdAndOwnerId(anyString(), anyString())).thenAnswer(inv -> {
            Resume r = resumesById.get(inv.getArgument(0, String.class));
            String owner = inv.getArgument(1, String.class);
            return (r != null && owner.equals(r.getOwnerId())) ? Optional.of(r) : Optional.empty();
        });
        when(resumeRepository.save(any(Resume.class))).thenAnswer(inv -> {
            Resume r = inv.getArgument(0, Resume.class);
            if (r.getId() == null) r.setId(new ObjectId().toHexString());
            resumesById.put(r.getId(), r);
            return r;
        });

        when(analysisRepository.save(any(Analysis.class))).thenAnswer(inv -> {
            Analysis a = inv.getArgument(0, Analysis.class);
            if (a.getId() == null) a.setId(new ObjectId().toHexString());
            analysesById.put(a.getId(), a);
            return a;
        });
        when(analysisRepository.findByIdAndOwnerId(anyString(), anyString())).thenAnswer(inv -> {
            Analysis a = analysesById.get(inv.getArgument(0, String.class));
            String owner = inv.getArgument(1, String.class);
            return (a != null && owner.equals(a.getOwnerId())) ? Optional.of(a) : Optional.empty();
        });
        when(analysisRepository.countByOwnerIdAndCreatedAtGreaterThanEqual(anyString(), any(Instant.class)))
                .thenAnswer(inv -> {
                    String owner = inv.getArgument(0, String.class);
                    Instant since = inv.getArgument(1, Instant.class);
                    return analysesById.values().stream()
                            .filter(a -> owner.equals(a.getOwnerId())
                                    && a.getCreatedAt() != null
                                    && !a.getCreatedAt().isBefore(since))
                            .count();
                });
        when(analysisRepository.countByOwnerIdAndAnalysisStatusIn(anyString(), anyCollection()))
                .thenAnswer(inv -> {
                    String owner = inv.getArgument(0, String.class);
                    Collection<AnalysisStatus> statuses = inv.getArgument(1);
                    return analysesById.values().stream()
                            .filter(a -> owner.equals(a.getOwnerId()) && statuses.contains(a.getAnalysisStatus()))
                            .count();
                });
        when(analysisRepository.findFirstByOwnerIdAndResumeIdAndJobDescriptionHashAndAnalysisStatusIn(
                        anyString(), anyString(), anyString(), anyCollection()))
                .thenAnswer(inv -> {
                    String owner = inv.getArgument(0, String.class);
                    String resumeId = inv.getArgument(1, String.class);
                    String jdHash = inv.getArgument(2, String.class);
                    Collection<AnalysisStatus> statuses = inv.getArgument(3);
                    return analysesById.values().stream()
                            .filter(a -> owner.equals(a.getOwnerId())
                                    && resumeId.equals(a.getResumeId())
                                    && jdHash.equals(a.getJobDescriptionHash())
                                    && statuses.contains(a.getAnalysisStatus()))
                            .findFirst();
                });

        when(fixerSessionRepository.save(any(ResumeFixerSession.class))).thenAnswer(inv -> {
            ResumeFixerSession s = inv.getArgument(0, ResumeFixerSession.class);
            if (s.getId() == null) s.setId(new ObjectId().toHexString());
            sessionsById.put(s.getId(), s);
            return s;
        });
        when(fixerSessionRepository.countByOwnerIdAndCreatedAtGreaterThanEqual(anyString(), any(Instant.class)))
                .thenAnswer(inv -> {
                    String owner = inv.getArgument(0, String.class);
                    Instant since = inv.getArgument(1, Instant.class);
                    return sessionsById.values().stream()
                            .filter(s -> owner.equals(s.getOwnerId())
                                    && s.getCreatedAt() != null
                                    && !s.getCreatedAt().isBefore(since))
                            .count();
                });

        doNothing().when(multiAgentOrchestrator).launchAsync(any());
        when(resumeFixerAgent.generatePlan(any())).thenReturn(new FixerExecutionOutput(
                new ResumeFixerPlan(
                        "Grounded summary",
                        List.of(new GeneratedSuggestion(
                                "EXPERIENCE",
                                "Built APIs",
                                "Engineered APIs",
                                "Stronger verb",
                                "Backend APIs",
                                "Built APIs",
                                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                                90,
                                true,
                                false)),
                        List.of()),
                0,
                List.of(),
                new AiExecutionMetadata("google-gemini", "gemini-mock", "v1", 25L, 50, 50, 100, 1, "SUCCESS")));
    }

    @Test
    void enforcesIpRateLimitingOnRegisterAndLoginAndIgnoresSpoofedForwardedFor() throws Exception {
        // 2 registrations from IP 10.0.0.1 succeed
        mockMvc.perform(post("/api/v1/auth/register")
                        .with(req -> { req.setRemoteAddr("10.0.0.1"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("ip1-a@example.com", "StrongPass!1", "User 1"))))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-RateLimit-Remaining", "1"));

        mockMvc.perform(post("/api/v1/auth/register")
                        .with(req -> { req.setRemoteAddr("10.0.0.1"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("ip1-b@example.com", "StrongPass!1", "User 2"))))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-RateLimit-Remaining", "0"));

        // 3rd registration from same IP is rejected with 429 ProblemDetail even if X-Forwarded-For is spoofed
        mockMvc.perform(post("/api/v1/auth/register")
                        .with(req -> { req.setRemoteAddr("10.0.0.1"); return req; })
                        .header("X-Forwarded-For", "203.0.113.99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("ip1-c@example.com", "StrongPass!1", "User 3"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string("X-RateLimit-Remaining", "0"))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.scope").value("AUTH_REGISTER"));

        // Different IP 10.0.0.2 is unaffected
        mockMvc.perform(post("/api/v1/auth/register")
                        .with(req -> { req.setRemoteAddr("10.0.0.2"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest("ip2-a@example.com", "StrongPass!1", "User 4"))))
                .andExpect(status().isCreated());

        // Login rate limit: 2 attempts from 10.0.0.1 allowed, 3rd returns 429
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .with(req -> { req.setRemoteAddr("10.0.0.1"); return req; })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new LoginRequest("ip1-a@example.com", "WrongPass"))))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("10.0.0.1"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest("ip1-a@example.com", "StrongPass!1"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.scope").value("AUTH_LOGIN"));

        // Different IP 10.0.0.2 can still log in
        mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> { req.setRemoteAddr("10.0.0.2"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest("ip2-a@example.com", "StrongPass!1"))))
                .andExpect(status().isOk());
    }

    @Test
    void enforcesPerUserRateLimitsConcurrentLimitDuplicatePreventionAndDailyAnalysisQuota() throws Exception {
        UserSession userA = registerUser("user-a@example.com", "10.0.1.1");
        UserSession userB = registerUser("user-b@example.com", "10.0.1.2");

        String resumeA = seedResume(userA.userId());
        String resumeB = seedResume(userB.userId());

        // 1. User A starts analysis #1 -> 202 Accepted (PENDING)
        MvcResult first = mockMvc.perform(post("/api/v1/analyses/multi-agent")
                        .header("Authorization", "Bearer " + userA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateMultiAgentAnalysisRequest(resumeA, "Senior Java", SAMPLE_JD_A, "SENIOR"))))
                .andExpect(status().isAccepted())
                .andExpect(header().string("X-RateLimit-Remaining", "1"))
                .andReturn();
        String analysisA1Id = objectMapper.readTree(first.getResponse().getContentAsString()).get("id").asText();

        // 2. Same user + same resume + same JD while in-flight -> 409 DUPLICATE_IN_FLIGHT_ANALYSIS
        mockMvc.perform(post("/api/v1/analyses/multi-agent")
                        .header("Authorization", "Bearer " + userA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateMultiAgentAnalysisRequest(resumeA, "Senior Java", SAMPLE_JD_A, "SENIOR"))))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.errorCode").value("DUPLICATE_IN_FLIGHT_ANALYSIS"));

        // 3. User A has now exhausted analysis-create rate limit (2/60s) -> 3rd call returns 429 RATE_LIMIT_EXCEEDED
        mockMvc.perform(post("/api/v1/analyses/multi-agent")
                        .header("Authorization", "Bearer " + userA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateMultiAgentAnalysisRequest(resumeA, "Staff Java", SAMPLE_JD_B, "SENIOR"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.scope").value("ANALYSIS_CREATE"));

        // 4. User B's rate-limit counter is completely isolated -> succeeds!
        mockMvc.perform(post("/api/v1/analyses/multi-agent")
                        .header("Authorization", "Bearer " + userB.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateMultiAgentAnalysisRequest(resumeB, "Senior Java", SAMPLE_JD_A, "SENIOR"))))
                .andExpect(status().isAccepted())
                .andExpect(header().string("X-RateLimit-Remaining", "1"));

        // 5. Reset rate limit buckets to isolate concurrent limit & daily quota checks for User A
        rateLimitService.clearAll();

        // Analysis A1 is still PENDING -> different JD hits max-concurrent-analyses-per-user=1 -> 429 CONCURRENT_LIMIT_EXCEEDED
        mockMvc.perform(post("/api/v1/analyses/multi-agent")
                        .header("Authorization", "Bearer " + userA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateMultiAgentAnalysisRequest(resumeA, "Staff Java", SAMPLE_JD_B, "SENIOR"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.errorCode").value("CONCURRENT_LIMIT_EXCEEDED"));

        // Mark A1 COMPLETED -> User A creates analysis #2 -> 202 Accepted
        analysesById.get(analysisA1Id).setAnalysisStatus(AnalysisStatus.COMPLETED);
        MvcResult second = mockMvc.perform(post("/api/v1/analyses/multi-agent")
                        .header("Authorization", "Bearer " + userA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateMultiAgentAnalysisRequest(resumeA, "Staff Java", SAMPLE_JD_B, "SENIOR"))))
                .andExpect(status().isAccepted())
                .andReturn();
        String analysisA2Id = objectMapper.readTree(second.getResponse().getContentAsString()).get("id").asText();
        analysesById.get(analysisA2Id).setAnalysisStatus(AnalysisStatus.COMPLETED);

        // Reset buckets and attempt analysis #3 on same UTC day -> hits max-analyses-per-day=2 -> 429 QUOTA_EXCEEDED
        rateLimitService.clearAll();
        mockMvc.perform(post("/api/v1/analyses/multi-agent")
                        .header("Authorization", "Bearer " + userA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateMultiAgentAnalysisRequest(resumeA, "Senior Java", SAMPLE_JD_A, "SENIOR"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.errorCode").value("QUOTA_EXCEEDED"));
    }

    @Test
    void enforcesDailyFixerQuotaAndPerUserRateLimitIsolation() throws Exception {
        UserSession userA = registerUser("fixer-a@example.com", "10.0.2.1");
        UserSession userB = registerUser("fixer-b@example.com", "10.0.2.2");

        String resumeA = seedResume(userA.userId());
        String analysisA = seedCompletedAnalysis(userA.userId(), resumeA);
        String resumeB = seedResume(userB.userId());
        String analysisB = seedCompletedAnalysis(userB.userId(), resumeB);

        // User A creates 2 fixer sessions (hits daily quota = 2)
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/fixer/sessions")
                            .header("Authorization", "Bearer " + userA.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateFixerSessionRequest(analysisA))))
                    .andExpect(status().isCreated());
        }

        // 3rd session for User A hits daily quota -> 429 QUOTA_EXCEEDED
        mockMvc.perform(post("/api/v1/fixer/sessions")
                        .header("Authorization", "Bearer " + userA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateFixerSessionRequest(analysisA))))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.errorCode").value("QUOTA_EXCEEDED"));

        // 4th session for User A hits fixer-create rate limit (3/60s) -> 429 RATE_LIMIT_EXCEEDED
        mockMvc.perform(post("/api/v1/fixer/sessions")
                        .header("Authorization", "Bearer " + userA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateFixerSessionRequest(analysisA))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.scope").value("FIXER_CREATE"));

        // User B is unaffected
        mockMvc.perform(post("/api/v1/fixer/sessions")
                        .header("Authorization", "Bearer " + userB.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateFixerSessionRequest(analysisB))))
                .andExpect(status().isCreated());
    }

    @Test
    void concurrentResumeUploadsEnforceMaxActiveResumesPerUserAndReturn429() throws Exception {
        UserSession userA = registerUser("storage-a@example.com", "10.0.3.1");
        byte[] samplePdf = TestDocumentFixtures.createSampleResumePdf();

        // Storage limit = 2, rate limit = 5 -> fire 5 simultaneous multipart uploads
        int concurrency = 5;
        CyclicBarrier barrier = new CyclicBarrier(concurrency);
        AtomicInteger createdCount = new AtomicInteger();
        AtomicInteger storageLimitCount = new AtomicInteger();

        try (ExecutorService pool = Executors.newFixedThreadPool(concurrency)) {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int i = 0; i < concurrency; i++) {
                final int idx = i;
                tasks.add(() -> {
                    barrier.await();
                    MockMultipartFile file = new MockMultipartFile(
                            "file", "resume_" + idx + ".pdf", "application/pdf", samplePdf);
                    MvcResult result = mockMvc.perform(multipart("/api/v1/resumes")
                                    .file(file)
                                    .header("Authorization", "Bearer " + userA.token()))
                            .andReturn();
                    int code = result.getResponse().getStatus();
                    if (code == 201) {
                        createdCount.incrementAndGet();
                    } else if (code == 429) {
                        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
                        assertThat(body.get("errorCode").asText()).isEqualTo("STORAGE_LIMIT_EXCEEDED");
                        storageLimitCount.incrementAndGet();
                    } else {
                        throw new AssertionError("Unexpected HTTP status: " + code);
                    }
                    return null;
                });
            }
            for (Future<Void> f : pool.invokeAll(tasks)) {
                f.get();
            }
        }

        assertThat(createdCount.get()).isEqualTo(2);
        assertThat(storageLimitCount.get()).isEqualTo(3);
        assertThat(resumesById.values().stream()
                .filter(r -> userA.userId().equals(r.getOwnerId())).count()).isEqualTo(2L);

        // 6th upload exceeds resume-upload rate limit (5/60s) -> 429 RATE_LIMIT_EXCEEDED
        MockMultipartFile extraFile = new MockMultipartFile(
                "file", "resume_extra.pdf", "application/pdf", samplePdf);
        mockMvc.perform(multipart("/api/v1/resumes")
                        .file(extraFile)
                        .header("Authorization", "Bearer " + userA.token()))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.scope").value("RESUME_UPLOAD"));
    }

    private record UserSession(String userId, String token) {
    }

    private UserSession registerUser(String email, String ip) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/register")
                        .with(req -> { req.setRemoteAddr(ip); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RegisterRequest(email, "StrongPass!2026", "Test User"))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        return new UserSession(json.get("user").get("id").asText(), json.get("accessToken").asText());
    }

    private String seedResume(String ownerId) {
        Resume r = new Resume(
                ownerId,
                "alex.pdf",
                "application/pdf",
                "PDF",
                2048L,
                "hash-" + ownerId,
                "Alex Mercer\nSUMMARY\nSenior Java 21 backend developer.\nEXPERIENCE\n- Built APIs.",
                null);
        r.setId(new ObjectId().toHexString());
        r.setCreatedAt(Instant.now());
        resumesById.put(r.getId(), r);
        return r.getId();
    }

    private String seedCompletedAnalysis(String ownerId, String resumeId) {
        Analysis a = new Analysis();
        a.setId(new ObjectId().toHexString());
        a.setOwnerId(ownerId);
        a.setResumeId(resumeId);
        a.setResumeFileName("alex.pdf");
        a.setJobTitle("Senior Java Engineer");
        a.setJobDescription(SAMPLE_JD_A);
        a.setAnalysisStatus(AnalysisStatus.COMPLETED);
        a.setCreatedAt(Instant.now());
        a.setCompletedAt(Instant.now());
        analysesById.put(a.getId(), a);
        return a.getId();
    }
}
