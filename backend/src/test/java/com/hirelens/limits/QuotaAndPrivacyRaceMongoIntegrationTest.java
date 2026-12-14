package com.hirelens.limits;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.agent.core.AgentType;
import com.hirelens.agent.core.FitVerdict;
import com.hirelens.agent.fixer.FixerChangeType;
import com.hirelens.agent.fixer.ResumeFixerAgent;
import com.hirelens.agent.fixer.ResumeFixerAgent.FixerExecutionOutput;
import com.hirelens.agent.fixer.ResumeFixerPlan;
import com.hirelens.agent.fixer.ResumeFixerPlan.GeneratedSuggestion;
import com.hirelens.ai.AiExecutionMetadata;
import com.hirelens.ai.AiUsageLog;
import com.hirelens.ai.AiUsageLogRepository;
import com.hirelens.analysis.dto.CreateMultiAgentAnalysisRequest;
import com.hirelens.analysis.model.AgentExecutionRecord;
import com.hirelens.analysis.model.AgentExecutionStatus;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisProgressEvent;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.orchestrator.AnalysisProgressStore;
import com.hirelens.analysis.orchestrator.MultiAgentOrchestrator;
import com.hirelens.analysis.repository.AnalysisRepository;
import com.hirelens.resume.service.ResumeDeletionPolicyHandler;
import java.util.Map;
import org.bson.Document;
import org.springframework.data.mongodb.core.query.Update;
import com.hirelens.auth.dto.RegisterRequest;
import com.hirelens.auth.repository.UserRepository;
import com.hirelens.fixer.dto.CreateFixerSessionRequest;
import com.hirelens.fixer.model.FixerSessionStatus;
import com.hirelens.fixer.model.FixerSuggestion;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.model.SuggestionRevision;
import com.hirelens.fixer.repository.ResumeFixerSessionRepository;
import com.hirelens.fixer.service.FixerSessionMutationStore;
import com.hirelens.limits.model.DailyUsageCounter;
import com.hirelens.limits.service.RateLimitService;
import com.hirelens.limits.service.UsageQuotaService;
import com.hirelens.resume.TestDocumentFixtures;
import com.hirelens.resume.repository.ResumeRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.bson.types.ObjectId;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "hirelens.auth.enabled=true",
    "hirelens.auth.jwt.secret=hirelens-race-mongo-test-hs256-jwt-secret-32bytes",
    "hirelens.auth.jwt.issuer=hirelens-race-test",
    "hirelens.limits.enabled=true",
    "hirelens.limits.rate-limit.auth-register.capacity=20",
    "hirelens.limits.rate-limit.resume-upload.capacity=20",
    "hirelens.limits.rate-limit.analysis-create.capacity=20",
    "hirelens.limits.rate-limit.fixer-create.capacity=20",
    "hirelens.limits.quota.max-analyses-per-day=1",
    "hirelens.limits.quota.max-fixer-sessions-per-day=1",
    "hirelens.limits.quota.max-concurrent-analyses-per-user=1",
    "hirelens.limits.storage.max-active-resumes-per-user=10",
    "hirelens.orchestration.stale-reaper.scheduling-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class QuotaAndPrivacyRaceMongoIntegrationTest {

    private static final String SAMPLE_JD =
            "Seeking a Senior Java 21 and Spring Boot 3 Backend Engineer experienced with MongoDB Atlas and distributed APIs.";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ResumeRepository resumeRepository;

    @Autowired
    private AnalysisRepository analysisRepository;

    @Autowired
    private ResumeFixerSessionRepository fixerSessionRepository;

    @Autowired
    private FixerSessionMutationStore mutationStore;

    @Autowired
    private AnalysisProgressStore analysisProgressStore;

    @Autowired
    private AiUsageLogRepository aiUsageLogRepository;

    @Autowired
    private RateLimitService rateLimitService;

    @Autowired
    private UsageQuotaService usageQuotaService;

    @MockitoBean
    private MultiAgentOrchestrator multiAgentOrchestrator;

    @MockitoBean
    private ResumeFixerAgent fixerAgent;

    private String createdUserId;

    @BeforeEach
    void setUp() {
        rateLimitService.clearAll();
        usageQuotaService.clearRuntimeTracking();
        doNothing().when(multiAgentOrchestrator).launchAsync(any());
        createdUserId = null;
    }

    @AfterEach
    void tearDown() {
        if (createdUserId != null) {
            mongoTemplate.remove(Query.query(Criteria.where("ownerId").is(createdUserId)), "resumes");
            mongoTemplate.remove(Query.query(Criteria.where("ownerId").is(createdUserId)), "analyses");
            mongoTemplate.remove(Query.query(Criteria.where("ownerId").is(createdUserId)), "resume_fixer_sessions");
            mongoTemplate.remove(Query.query(Criteria.where("ownerId").is(createdUserId)), "ai_usage_logs");
            mongoTemplate.remove(Query.query(Criteria.where("ownerId").is(createdUserId)), DailyUsageCounter.class);
            userRepository.deleteById(createdUserId);
        }
        usageQuotaService.clearRuntimeTracking();
    }

    @Test
    void cascadeDeleteCannotResetDailyAnalysisOrFixerQuotaNorBypassActiveConcurrentTracking() throws Exception {
        UserSession user = register("quota-cascade-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com");
        createdUserId = user.id();

        String resumeId1 = uploadResume(user.token(), "cv1.pdf");

        // 1. Launch 1st multi-agent analysis (hits both maxConcurrent=1 and maxAnalysesPerDay=1)
        MvcResult createdRes = mockMvc.perform(post("/api/v1/analyses/multi-agent")
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateMultiAgentAnalysisRequest(resumeId1, "Senior Java", SAMPLE_JD, "SENIOR"))))
                .andExpect(status().isAccepted())
                .andReturn();
        String analysisId1 = objectMapper.readTree(createdRes.getResponse().getContentAsString()).get("id").asText();

        // Mark completed in DB to test fixer creation, then cascade-delete
        Analysis a1 = analysisRepository.findById(analysisId1).orElseThrow();
        a1.setAnalysisStatus(AnalysisStatus.COMPLETED);
        analysisRepository.save(a1);

        when(fixerAgent.generatePlan(any())).thenReturn(sampleFixerOutput());
        mockMvc.perform(post("/api/v1/fixer/sessions")
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateFixerSessionRequest(analysisId1))))
                .andExpect(status().isCreated());

        // Cascade delete resume (hard-deletes analyses & fixer sessions)
        mockMvc.perform(delete("/api/v1/resumes/" + resumeId1 + "?cascade=true")
                        .header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deletionMode").value("CASCADE"));

        // Verify live analyses & fixer collections are empty for this user
        assertThat(analysisRepository.countByOwnerId(user.id())).isZero();
        assertThat(fixerSessionRepository.countByOwnerId(user.id())).isZero();

        // Upload a fresh resume
        String resumeId2 = uploadResume(user.token(), "cv2.pdf");

        // 2. While analysisId1 is still tracked as an active execution, launching another analysis fails with CONCURRENT_LIMIT_EXCEEDED
        mockMvc.perform(post("/api/v1/analyses/multi-agent")
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateMultiAgentAnalysisRequest(resumeId2, "Staff Java", SAMPLE_JD + " Extra", "SENIOR"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("CONCURRENT_LIMIT_EXCEEDED"));

        // 3. Even after active execution finishes, daily quota MUST STILL block a 2nd analysis today (QUOTA_EXCEEDED)
        usageQuotaService.releaseActiveMultiAgentExecution(user.id(), analysisId1);
        mockMvc.perform(post("/api/v1/analyses/multi-agent")
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateMultiAgentAnalysisRequest(resumeId2, "Staff Java", SAMPLE_JD + " Extra", "SENIOR"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("QUOTA_EXCEEDED"));

        // 4. Daily Fixer quota MUST STILL block a 2nd Fixer session today even after cascade deletion
        Analysis completed2 = new Analysis();
        completed2.setId(new ObjectId().toHexString());
        completed2.setOwnerId(user.id());
        completed2.setResumeId(resumeId2);
        completed2.setJobTitle("Staff Java");
        completed2.setJobDescription(SAMPLE_JD);
        completed2.setAnalysisStatus(AnalysisStatus.COMPLETED);
        completed2.setCreatedAt(Instant.now());
        analysisRepository.save(completed2);

        mockMvc.perform(post("/api/v1/fixer/sessions")
                        .header("Authorization", "Bearer " + user.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateFixerSessionRequest(completed2.getId()))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("QUOTA_EXCEEDED"));
    }

    @Test
    void fixerCreationAbortsWithoutPersistingResumeTextWhenResumeDeletedMidFlightNonCascadeAndCascade() throws Exception {
        for (boolean cascade : List.of(false, true)) {
            rateLimitService.clearAll();
            usageQuotaService.clearRuntimeTracking();

            UserSession user = register("privacy-race-" + cascade + "-" + UUID.randomUUID().toString().substring(0, 6) + "@example.com");
            createdUserId = user.id();

            String resumeId = uploadResume(user.token(), "race-" + cascade + ".pdf");
            Analysis completed = new Analysis();
            completed.setId(new ObjectId().toHexString());
            completed.setOwnerId(user.id());
            completed.setResumeId(resumeId);
            completed.setResumeFileName("race-" + cascade + ".pdf");
            completed.setJobTitle("Backend Engineer");
            completed.setJobDescription(SAMPLE_JD);
            completed.setAnalysisStatus(AnalysisStatus.COMPLETED);
            completed.setCreatedAt(Instant.now());
            analysisRepository.save(completed);

            CountDownLatch enteredAiCall = new CountDownLatch(1);
            CountDownLatch allowAiReturn = new CountDownLatch(1);

            when(fixerAgent.generatePlan(any())).thenAnswer(inv -> {
                enteredAiCall.countDown();
                assertThat(allowAiReturn.await(5, TimeUnit.SECONDS)).isTrue();
                return sampleFixerOutput();
            });

            try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
                Future<MvcResult> createFuture = pool.submit(() -> mockMvc.perform(post("/api/v1/fixer/sessions")
                                .header("Authorization", "Bearer " + user.token())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new CreateFixerSessionRequest(completed.getId()))))
                        .andReturn());

                assertThat(enteredAiCall.await(5, TimeUnit.SECONDS)).isTrue();

                // Delete resume while Fixer AI call is in-flight
                mockMvc.perform(delete("/api/v1/resumes/" + resumeId + "?cascade=" + cascade)
                                .header("Authorization", "Bearer " + user.token()))
                        .andExpect(status().isOk());

                // Allow Fixer AI call to return and attempt persistence
                allowAiReturn.countDown();

                MvcResult fixerRes = createFuture.get(10, TimeUnit.SECONDS);
                assertThat(fixerRes.getResponse().getStatus()).isEqualTo(409);

                // ZERO Fixer sessions may have been persisted with the deleted resume's text!
                assertThat(fixerSessionRepository.countByOwnerId(user.id())).isZero();
            }

            // Cleanup before next loop iteration
            tearDown();
            createdUserId = null;
        }
    }

    @Test
    void boundsFixerSuggestionRevisionHistoryToLatestFiftyRevisions() {
        String ownerId = "rev-owner-" + UUID.randomUUID().toString().substring(0, 8);
        createdUserId = ownerId;

        ResumeFixerSession session = new ResumeFixerSession();
        session.setId(new ObjectId().toHexString());
        session.setOwnerId(ownerId);
        session.setAnalysisId(new ObjectId().toHexString());
        session.setResumeId(new ObjectId().toHexString());
        session.setOriginalFileName("cv.pdf");
        session.setOriginalResumeText("Built Java 21 APIs.");
        session.setSessionStatus(FixerSessionStatus.ACTIVE);
        session.setResumeDeleted(false);
        session.setSuggestions(List.of(new FixerSuggestion(
                "sug-1",
                "EXPERIENCE",
                "Built Java 21 APIs.",
                "Built scalable Java 21 APIs.",
                "Clarity",
                "Java",
                "Built Java 21 APIs.",
                FixerChangeType.CLARITY_GRAMMAR_READABILITY,
                90,
                true,
                false,
                Instant.now())));
        session.setCreatedAt(Instant.now());
        session.setUpdatedAt(Instant.now());
        fixerSessionRepository.save(session);

        // Apply 60 consecutive mutations; revisionHistory must remain capped at 50 latest entries
        for (int i = 1; i <= 60; i++) {
            SuggestionRevision rev = new SuggestionRevision(
                    i,
                    "EDITED",
                    "prev-" + i,
                    "rev-" + i,
                    Instant.now().plusMillis(i));
            mutationStore.editSuggestion(
                    session.getId(),
                    ownerId,
                    "sug-1",
                    "rev-" + i,
                    false,
                    List.of(rev),
                    Instant.now().plusMillis(i));
        }

        ResumeFixerSession reloaded = fixerSessionRepository.findById(session.getId()).orElseThrow();
        List<SuggestionRevision> history = reloaded.getSuggestions().get(0).getRevisionHistory();
        assertThat(history).hasSize(FixerSessionMutationStore.MAX_REVISION_HISTORY);
        assertThat(history.get(0).updatedText()).isEqualTo("rev-11");
        assertThat(history.get(history.size() - 1).updatedText()).isEqualTo("rev-60");
    }

    @Test
    void nonCascadeScrubsPersonalLinksAndHaltsInFlightAnalysisAndCascadeDeletesResumeUsageLogs() throws Exception {
        UserSession user = register("pii-delete-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com");
        createdUserId = user.id();

        // --- Part 1: Non-cascade deletion (cascade=false) ---
        String resumeId1 = uploadResume(user.token(), "personal_links_cv.pdf");
        // Guarantee personal links are present on the resume's structural report before deletion
        mongoTemplate.updateFirst(
                Query.query(Criteria.where("_id").is(resumeId1)),
                new Update().set(
                        "structuralAtsReport.detectedLinks",
                        List.of("https://linkedin.com/in/candidate-private", "https://github.com/candidate-private")),
                "resumes");

        Analysis completedAnalysis = new Analysis();
        completedAnalysis.setId(new ObjectId().toHexString());
        completedAnalysis.setOwnerId(user.id());
        completedAnalysis.setResumeId(resumeId1);
        completedAnalysis.setResumeFileName("personal_links_cv.pdf");
        completedAnalysis.setJobTitle("Backend Engineer");
        completedAnalysis.setJobDescription(SAMPLE_JD);
        completedAnalysis.setAnalysisStatus(AnalysisStatus.COMPLETED);
        completedAnalysis.setCreatedAt(Instant.now());
        analysisRepository.save(completedAnalysis);

        Analysis inFlightAnalysis = new Analysis();
        inFlightAnalysis.setId(new ObjectId().toHexString());
        inFlightAnalysis.setOwnerId(user.id());
        inFlightAnalysis.setResumeId(resumeId1);
        inFlightAnalysis.setResumeFileName("personal_links_cv.pdf");
        inFlightAnalysis.setJobTitle("Staff Engineer");
        inFlightAnalysis.setJobDescription(SAMPLE_JD);
        inFlightAnalysis.setAnalysisStatus(AnalysisStatus.PROCESSING);
        inFlightAnalysis.setCreatedAt(Instant.now());
        analysisRepository.save(inFlightAnalysis);

        mockMvc.perform(delete("/api/v1/resumes/" + resumeId1 + "?cascade=false")
                        .header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deletionMode").value("PRESERVE_ANALYSES"));

        // Inspect persisted MongoDB document for completed analysis: personal links MUST be scrubbed
        Document rawCompleted = mongoTemplate.findById(completedAnalysis.getId(), Document.class, "analyses");
        assertThat(rawCompleted).isNotNull();
        assertThat(rawCompleted.getBoolean("resumeDeleted")).isTrue();
        Document snapshot = rawCompleted.get("resumeSnapshot", Document.class);
        assertThat(snapshot).isNotNull();
        assertThat(snapshot.getString("originalFileName")).isEqualTo("personal_links_cv.pdf");
        Document atsSnapshot = snapshot.get("structuralAtsReport", Document.class);
        assertThat(atsSnapshot).isNotNull();
        assertThat(atsSnapshot.getList("detectedLinks", String.class)).isEmpty();
        assertThat(rawCompleted.toJson()).doesNotContain("candidate-private");

        // Inspect persisted MongoDB document for in-flight analysis: MUST be halted to FAILED
        Analysis halted = analysisRepository.findById(inFlightAnalysis.getId()).orElseThrow();
        assertThat(halted.getAnalysisStatus()).isEqualTo(AnalysisStatus.FAILED);
        assertThat(halted.getFailureReason()).isEqualTo(ResumeDeletionPolicyHandler.IN_FLIGHT_DELETED_REASON);
        assertThat(halted.getCompletedAt()).isNotNull();

        // A late background agent thread attempting to persist resume-derived report MUST be rejected
        AgentExecutionRecord lateRecord = AgentExecutionRecord.completed(
                AgentType.RECRUITER,
                false,
                Instant.now().minusSeconds(2),
                Instant.now(),
                2000L,
                82,
                FitVerdict.GOOD_MATCH,
                85,
                null);
        AnalysisProgressEvent lateEvent = AnalysisProgressEvent.of(
                inFlightAnalysis.getId(),
                5,
                "AGENT_COMPLETED",
                AnalysisStatus.PROCESSING,
                AgentType.RECRUITER,
                AgentExecutionStatus.COMPLETED,
                82,
                "Late agent finished");
        boolean persistedLate = analysisProgressStore.recordAgentCompleted(
                inFlightAnalysis.getId(),
                lateRecord,
                Map.of("summary", "Should never be persisted after deletion"),
                null,
                lateEvent);
        assertThat(persistedLate).isFalse();
        Analysis reloadedHalted = analysisRepository.findById(inFlightAnalysis.getId()).orElseThrow();
        assertThat(reloadedHalted.getAgentReports()).isEmpty();

        // --- Part 2: Cascade deletion (cascade=true) deletes resume-linked ai_usage_logs ---
        String resumeId2 = uploadResume(user.token(), "cascade_usage_cv.pdf");
        String otherResumeId = new ObjectId().toHexString();

        aiUsageLogRepository.save(new AiUsageLog(
                user.id(), resumeId2, "ATS_GATEKEEPER", "google-gemini", "gemini-test",
                "v1", 100L, 50, 20, 70, 1, "SUCCESS", null));
        aiUsageLogRepository.save(new AiUsageLog(
                user.id(), otherResumeId, "ATS_GATEKEEPER", "google-gemini", "gemini-test",
                "v1", 100L, 50, 20, 70, 1, "SUCCESS", null));
        mongoTemplate.save(new DailyUsageCounter(
                user.id() + ":2026-12-04", user.id(), "2026-12-04", 1L, 0L, Instant.now()));

        mockMvc.perform(delete("/api/v1/resumes/" + resumeId2 + "?cascade=true")
                        .header("Authorization", "Bearer " + user.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deletionMode").value("CASCADE"));

        // Usage log for resumeId2 deleted; usage log for otherResumeId preserved; daily quota preserved
        long deletedResumeLogs = mongoTemplate.count(
                Query.query(Criteria.where("ownerId").is(user.id()).and("resumeId").is(resumeId2)),
                "ai_usage_logs");
        long otherResumeLogs = mongoTemplate.count(
                Query.query(Criteria.where("ownerId").is(user.id()).and("resumeId").is(otherResumeId)),
                "ai_usage_logs");
        long dailyQuotaDocs = mongoTemplate.count(
                Query.query(Criteria.where("ownerId").is(user.id())),
                DailyUsageCounter.class);
        assertThat(deletedResumeLogs).isZero();
        assertThat(otherResumeLogs).isEqualTo(1L);
        assertThat(dailyQuotaDocs).isGreaterThanOrEqualTo(1L);
    }

    private String uploadResume(String token, String filename) throws Exception {
        byte[] pdfBytes = TestDocumentFixtures.createSampleResumePdf();
        MockMultipartFile file = new MockMultipartFile("file", filename, "application/pdf", pdfBytes);
        MvcResult res = mockMvc.perform(multipart("/api/v1/resumes")
                        .file(file)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText();
    }

    private FixerExecutionOutput sampleFixerOutput() {
        GeneratedSuggestion sug = new GeneratedSuggestion(
                "EXPERIENCE",
                "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB serving high throughput.",
                "Architected and designed distributed REST APIs using Java 21, Spring Boot, and MongoDB serving high throughput.",
                "Improves clarity",
                "Java 21 backend",
                "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB serving high throughput.",
                FixerChangeType.CLARITY_GRAMMAR_READABILITY,
                90,
                true,
                false);
        return new FixerExecutionOutput(
                new ResumeFixerPlan("Summary", List.of(sug), List.of()),
                0,
                List.of(),
                new AiExecutionMetadata("google-gemini", "gemini-3.1-flash-lite", "v1", 120L, 50, 50, 100, 1, "SUCCESS"));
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
