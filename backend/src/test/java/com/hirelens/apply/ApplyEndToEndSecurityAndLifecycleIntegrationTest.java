package com.hirelens.apply;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiRequest;
import com.hirelens.ai.AiResponse;
import com.hirelens.apply.discovery.dto.NormalizedJobBatchV1Request;
import com.hirelens.apply.discovery.dto.NormalizedJobBatchV1Request.BatchStatsDto;
import com.hirelens.apply.discovery.dto.NormalizedJobBatchV1Request.NormalizedJobV1Dto;
import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.model.DiscoveryBatchRun;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.discovery.repository.DiscoveryBatchRunRepository;
import com.hirelens.apply.discovery.security.InternalIngestionAuthFilter;
import com.hirelens.apply.draft.dto.AnalyzeQuestionsRequest;
import com.hirelens.apply.draft.dto.AnalyzeQuestionsRequest.IncomingQuestionDto;
import com.hirelens.apply.draft.dto.CreateApplicationDraftRequest;
import com.hirelens.apply.draft.dto.UpdateDraftAnswersRequest;
import com.hirelens.apply.draft.dto.UpdateDraftAnswersRequest.AnswerPatchDto;
import com.hirelens.apply.draft.model.ApplicationDraft;
import com.hirelens.apply.draft.model.DraftResumeSourceType;
import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import com.hirelens.apply.draft.model.QuestionInputType;
import com.hirelens.apply.draft.repository.ApplicationDraftRepository;
import com.hirelens.apply.draft.service.GroundedAnswerDrafter.AiDraftedAnswerItem;
import com.hirelens.apply.draft.service.GroundedAnswerDrafter.AiDraftedAnswersPayload;
import com.hirelens.apply.evaluation.model.UserJobEvaluation;
import com.hirelens.apply.evaluation.repository.UserJobEvaluationRepository;
import com.hirelens.apply.events.model.ApplyStreamEvent;
import com.hirelens.apply.events.repository.ApplyStreamEventRepository;
import com.hirelens.apply.notification.model.ApplyNotification;
import com.hirelens.apply.notification.repository.ApplyNotificationRepository;
import com.hirelens.apply.profile.dto.CreateAnswerBankEntryRequest;
import com.hirelens.apply.profile.dto.EligibilityPolicyDto;
import com.hirelens.apply.profile.dto.NotificationPreferencesDto;
import com.hirelens.apply.profile.dto.UpsertCandidateProfileRequest;
import com.hirelens.apply.profile.model.AnswerBankEntry;
import com.hirelens.apply.profile.model.AnswerCategory;
import com.hirelens.apply.profile.model.CandidateProfile;
import com.hirelens.apply.profile.model.SensitivityLevel;
import com.hirelens.apply.profile.repository.AnswerBankEntryRepository;
import com.hirelens.apply.profile.repository.CandidateProfileRepository;
import com.hirelens.apply.submission.dto.ApplyTrackerDtos.UpdateOutcomeRequest;
import com.hirelens.apply.submission.dto.SubmissionDtos.ApproveDraftRequest;
import com.hirelens.apply.submission.dto.SubmissionDtos.ConfirmSubmissionRequest;
import com.hirelens.apply.submission.dto.SubmissionDtos.StartSubmissionRequest;
import com.hirelens.apply.submission.model.ApplicationAuditEvent;
import com.hirelens.apply.submission.model.ApplicationOutcomeStatus;
import com.hirelens.apply.submission.model.ApprovedDraftSnapshot;
import com.hirelens.apply.submission.model.SubmissionChannel;
import com.hirelens.apply.submission.model.SubmissionReceipt;
import com.hirelens.apply.submission.repository.ApplicationAuditEventRepository;
import com.hirelens.apply.submission.repository.ApprovedDraftSnapshotRepository;
import com.hirelens.apply.submission.repository.SubmissionReceiptRepository;
import com.hirelens.auth.dto.RegisterRequest;
import com.hirelens.auth.model.ExtensionSession;
import com.hirelens.auth.repository.ExtensionSessionRepository;
import com.hirelens.auth.repository.UserRepository;
import com.hirelens.auth.service.JwtTokenService;
import com.hirelens.auth.service.JwtTokenService.IssuedExtensionToken;
import com.hirelens.auth.service.TokenRevocationService;
import com.hirelens.common.util.HashUtils;
import com.hirelens.config.MongoIndexInitializer;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.model.StructuralAtsReport;
import com.hirelens.resume.repository.ResumeRepository;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Phase 10 comprehensive cross-tenant security, HMAC/extension token boundary, full happy-path
 * end-to-end lifecycle, MongoDB index completeness, and resume-deletion hygiene integration test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "hirelens.auth.enabled=true",
    "hirelens.auth.jwt.secret=hirelens-phase10-e2e-security-secret-key-32bytes!",
    "hirelens.auth.jwt.issuer=hirelens-phase10-e2e",
    "hirelens.auth.jwt.expiration-minutes=60",
    "hirelens.apply.internal.ingest-secret=phase10-internal-hmac-ingest-secret-32bytes-min!!",
    "hirelens.apply.internal.max-timestamp-skew-seconds=300"
})
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class ApplyEndToEndSecurityAndLifecycleIntegrationTest {

    private static final String INGEST_SECRET = "phase10-internal-hmac-ingest-secret-32bytes-min!!";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private MongoIndexInitializer mongoIndexInitializer;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private TokenRevocationService tokenRevocationService;

    @MockitoBean
    private AiGateway aiGateway;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CandidateProfileRepository profileRepository;

    @Autowired
    private AnswerBankEntryRepository answerBankRepository;

    @Autowired
    private DiscoveredJobRepository discoveredJobRepository;

    @Autowired
    private DiscoveryBatchRunRepository batchRunRepository;

    @Autowired
    private UserJobEvaluationRepository evaluationRepository;

    @Autowired
    private ResumeRepository resumeRepository;

    @Autowired
    private ApplicationDraftRepository draftRepository;

    @Autowired
    private ApprovedDraftSnapshotRepository snapshotRepository;

    @Autowired
    private SubmissionReceiptRepository receiptRepository;

    @Autowired
    private ApplicationAuditEventRepository auditRepository;

    @Autowired
    private ApplyStreamEventRepository streamEventRepository;

    @Autowired
    private ApplyNotificationRepository notificationRepository;

    @Autowired
    private ExtensionSessionRepository extensionSessionRepository;

    @Test
    void verifiesAllIndexesCrossTenantIdorHmacExtensionBoundariesFullLifecycleAndResumeDeletionPolicy()
            throws Exception {
        mongoIndexInitializer.ensureIndexes();

        // 0. Verify all 12 HireLens Apply collections have registered MongoDB indexes
        assertHasIndex(CandidateProfile.class, "idx_candidate_profiles_owner_unique");
        assertHasIndex(AnswerBankEntry.class, "idx_answer_bank_owner_key_unique");
        assertHasIndex(DiscoveredJob.class, "idx_discovered_jobs_fingerprint_unique");
        assertHasIndex(DiscoveryBatchRun.class, "idx_discovery_batch_runs_batch_id_unique");
        assertHasIndex(UserJobEvaluation.class, "idx_user_job_eval_owner_job_unique");
        assertHasIndex(ApplicationDraft.class, "idx_application_drafts_owner_fingerprint_unique");
        assertHasIndex(ApplicationDraft.class, "idx_application_drafts_owner_resume");
        assertHasIndex(ExtensionSession.class, "idx_extension_sessions_owner_issued");
        assertHasIndex(ApprovedDraftSnapshot.class, "idx_approved_snapshots_token_unique");
        assertHasIndex(SubmissionReceipt.class, "idx_submission_receipts_owner_draft_unique");
        assertHasIndex(ApplicationAuditEvent.class, "idx_application_audit_owner_draft_created");
        assertHasIndex(ApplyStreamEvent.class, "idx_apply_stream_events_ttl");
        assertHasIndex(ApplyNotification.class, "idx_apply_notifications_owner_dedup_unique");

        String tag = UUID.randomUUID().toString().substring(0, 8);
        String emailA = "p10-user-a-" + tag + "@example.com";
        String emailB = "p10-user-b-" + tag + "@example.com";
        String userAId = null;
        String userBId = null;
        String resume1Id = null;
        String resume2Id = null;
        String batchId = "batch-p10-" + tag;
        List<String> createdJobIds = new ArrayList<>();

        try {
            // 1. Register User A & User B
            JsonNode regA = registerUser(emailA, "StrongPass#2026!", "User A");
            String tokenA = regA.get("accessToken").asText();
            userAId = regA.get("user").get("id").asText();

            JsonNode regB = registerUser(emailB, "StrongPass#2026!", "User B");
            String tokenB = regB.get("accessToken").asText();
            userBId = regB.get("user").get("id").asText();

            // 2. Configure User A Profile + Answer Bank
            UpsertCandidateProfileRequest profileReq = new UpsertCandidateProfileRequest(
                    "User A Candidate",
                    emailA,
                    "+919876543210",
                    "Bengaluru",
                    "India",
                    "https://linkedin.com/in/user-a",
                    "https://github.com/user-a",
                    null,
                    null,
                    "B.Tech",
                    "CSE",
                    "NIT Bengaluru",
                    2027,
                    "8.9",
                    new EligibilityPolicyDto(
                            List.of("Software Engineer", "Backend Engineer"),
                            List.of("Senior", "Staff"),
                            List.of("Java", "Spring Boot", "MongoDB"),
                            List.of("Docker", "Kafka"),
                            2027,
                            0.0,
                            1.0,
                            true,
                            true,
                            true,
                            List.of("Bengaluru"),
                            true,
                            10.0,
                            true),
                    new NotificationPreferencesDto(true, 40, true));

            mockMvc.perform(put("/api/v1/apply/profile")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(profileReq)))
                    .andExpect(status().isOk());

            MvcResult bankRes = mockMvc.perform(post("/api/v1/apply/answers")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateAnswerBankEntryRequest(
                                    AnswerCategory.WORK_AUTHORIZATION,
                                    "work_auth_india",
                                    "Are you legally authorized to work in India?",
                                    List.of("Work authorization India"),
                                    "Yes",
                                    SensitivityLevel.LEGAL,
                                    true,
                                    true))))
                    .andExpect(status().isCreated())
                    .andReturn();
            String answerBankId = objectMapper.readTree(bankRes.getResponse().getContentAsString()).get("id").asText();

            // 3. HMAC Boundary Defense: Forged signature -> 401; Expired timestamp replay -> 401
            NormalizedJobBatchV1Request batchReq = new NormalizedJobBatchV1Request(
                    "1.0",
                    batchId,
                    "gcc-job-radar",
                    "abc1234",
                    Instant.now().minusSeconds(30).toString(),
                    Instant.now().toString(),
                    new BatchStatsDto(2, 0, 2, 2, 0),
                    List.of(
                            new NormalizedJobV1Dto(
                                    "ext-ver-" + tag,
                                    "GREENHOUSE",
                                    "stripe",
                                    "Stripe India",
                                    "Software Engineer (2027 Grad)",
                                    List.of("Bengaluru, India"),
                                    "Bengaluru, India",
                                    "HYBRID",
                                    false,
                                    "https://boards.greenhouse.io/stripe/jobs/p10-ver-" + tag,
                                    "https://boards.greenhouse.io/stripe/jobs/p10-ver-" + tag,
                                    "2026-12-08",
                                    null,
                                    "Java Spring Boot MongoDB Docker fresher role. CTC ₹14 LPA.",
                                    "OK",
                                    List.of("CTC ₹14 LPA"),
                                    Map.of("discoveredVia", "ATS_PUBLIC_API")),
                            new NormalizedJobV1Dto(
                                    "ext-und-" + tag,
                                    "LEVER",
                                    "atlassian",
                                    "Atlassian India",
                                    "Backend Engineer (2027 Grad)",
                                    List.of("Bengaluru, India"),
                                    "Bengaluru, India",
                                    "HYBRID",
                                    false,
                                    "https://jobs.lever.co/atlassian/p10-und-" + tag,
                                    "https://jobs.lever.co/atlassian/p10-und-" + tag,
                                    "2026-12-08",
                                    null,
                                    "Java Spring Boot MongoDB Kafka fresher role. Competitive package.",
                                    "OK",
                                    List.of(),
                                    Map.of("discoveredVia", "ATS_PUBLIC_API"))));

            byte[] batchBody = objectMapper.writeValueAsBytes(batchReq);
            String nowTs = String.valueOf(Instant.now().getEpochSecond());
            String validSig = InternalIngestionAuthFilter.computeHmacSha256Hex(nowTs, batchBody, INGEST_SECRET);

            // 3a. Forged signature -> 401
            mockMvc.perform(post("/api/internal/v1/apply/discovery/batches")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("X-HireLens-Worker-Id", "p10-worker")
                            .header("X-HireLens-Timestamp", nowTs)
                            .header("X-HireLens-Signature", "0".repeat(64))
                            .header("Idempotency-Key", batchId)
                            .content(batchBody))
                    .andExpect(status().isUnauthorized());

            // 3b. Expired/skewed timestamp replay -> 401
            String staleTs = String.valueOf(Instant.now().minusSeconds(900).getEpochSecond());
            String staleSig = InternalIngestionAuthFilter.computeHmacSha256Hex(staleTs, batchBody, INGEST_SECRET);
            mockMvc.perform(post("/api/internal/v1/apply/discovery/batches")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("X-HireLens-Worker-Id", "p10-worker")
                            .header("X-HireLens-Timestamp", staleTs)
                            .header("X-HireLens-Signature", staleSig)
                            .header("Idempotency-Key", batchId)
                            .content(batchBody))
                    .andExpect(status().isUnauthorized());

            // 3c. Valid HMAC batch ingestion -> 200 OK & triggers evaluation + separated digest notification
            mockMvc.perform(post("/api/internal/v1/apply/discovery/batches")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("X-HireLens-Worker-Id", "p10-worker")
                            .header("X-HireLens-Timestamp", nowTs)
                            .header("X-HireLens-Signature", validSig)
                            .header("Idempotency-Key", batchId)
                            .content(batchBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.insertedCount").value(2));

            List<DiscoveredJob> jobs = discoveredJobRepository.findAll().stream()
                    .filter(j -> batchId.equals(j.getLastBatchId()))
                    .toList();
            assertThat(jobs).hasSize(2);
            jobs.forEach(j -> createdJobIds.add(j.getId()));
            DiscoveredJob verifiedJob = jobs.stream()
                    .filter(j -> j.getCompany().equals("Stripe India"))
                    .findFirst()
                    .orElseThrow();
            DiscoveredJob undisclosedJob = jobs.stream()
                    .filter(j -> j.getCompany().equals("Atlassian India"))
                    .findFirst()
                    .orElseThrow();

            // Verify digest notification separates VERIFIED >= 10 LPA (1) vs UNDISCLOSED (1)
            mockMvc.perform(get("/api/v1/apply/notifications")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.unreadCount").value(1))
                    .andExpect(jsonPath("$.items[0].verifiedAtOrAboveMinCount").value(1))
                    .andExpect(jsonPath("$.items[0].undisclosedManualReviewCount").value(1));

            // 4. Persist 2 Resumes for User A & create Draft 1 (for Stripe India) with immutable SHA-256
            byte[] pdf1 = ("%PDF-1.7 Phase 10 Resume One " + tag).getBytes(StandardCharsets.UTF_8);
            byte[] pdf2 = ("%PDF-1.7 Phase 10 Resume Two " + tag).getBytes(StandardCharsets.UTF_8);
            Resume r1 = saveResume(userAId, "p10_r1_" + tag + ".pdf", pdf1);
            Resume r2 = saveResume(userAId, "p10_r2_" + tag + ".pdf", pdf2);
            resume1Id = r1.getId();
            resume2Id = r2.getId();

            MvcResult draft1Res = mockMvc.perform(post("/api/v1/apply/drafts")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateApplicationDraftRequest(
                                    verifiedJob.getId(), resume1Id, null, DraftResumeSourceType.ORIGINAL_IMMUTABLE))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.resumeSnapshot.artifactSha256").value(HashUtils.sha256Hex(pdf1)))
                    .andReturn();
            String draft1Id = objectMapper.readTree(draft1Res.getResponse().getContentAsString()).get("id").asText();

            // 5. Question analysis + Grounded AI draft + Sensitive/AI confirmation -> READY_FOR_REVIEW
            mockMvc.perform(post("/api/v1/apply/drafts/" + draft1Id + "/questions/analyze")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AnalyzeQuestionsRequest(List.of(
                                    new IncomingQuestionDto(
                                            "why_stripe",
                                            "Why do you want to join Stripe India?",
                                            QuestionInputType.TEXTAREA,
                                            true,
                                            List.of()),
                                    new IncomingQuestionDto(
                                            "work_auth_india",
                                            "Are you legally authorized to work in India?",
                                            QuestionInputType.RADIO,
                                            true,
                                            List.of("Yes", "No")))))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.workflowStatus").value("NEEDS_CANDIDATE_INPUT"));

            when(aiGateway.executeStructured(any(AiRequest.class), eq(AiDraftedAnswersPayload.class)))
                    .thenReturn(new AiResponse<>(
                            new AiDraftedAnswersPayload(List.of(new AiDraftedAnswerItem(
                                    "why_stripe",
                                    "I built Spring Boot 3 microservices with MongoDB Atlas and Kafka.",
                                    List.of("Built Spring Boot 3 microservices with MongoDB Atlas and Kafka")))),
                            null));

            mockMvc.perform(post("/api/v1/apply/drafts/" + draft1Id + "/questions/draft-ai")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.workflowStatus").value("NEEDS_CANDIDATE_INPUT"));

            MvcResult readyRes = mockMvc.perform(patch("/api/v1/apply/drafts/" + draft1Id + "/answers")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateDraftAnswersRequest(
                                    List.of(
                                            new AnswerPatchDto("why_stripe", null, true),
                                            new AnswerPatchDto("work_auth_india", null, true)),
                                    false))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.workflowStatus").value("READY_FOR_REVIEW"))
                    .andReturn();
            JsonNode readyJson = objectMapper.readTree(readyRes.getResponse().getContentAsString());
            int vReady = readyJson.get("version").asInt();
            String hashReady = readyJson.get("contentHash").asText();

            // 6. Extension Token Boundary Defense: 403 on approve/profile/tracker, 401 after revocation
            IssuedExtensionToken extA = jwtTokenService.issueExtensionToken(userAId, emailA);
            mockMvc.perform(post("/api/v1/apply/drafts/" + draft1Id + "/approve")
                            .header("Authorization", "Bearer " + extA.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ApproveDraftRequest(vReady, hashReady, true))))
                    .andExpect(status().isForbidden());
            mockMvc.perform(put("/api/v1/apply/profile")
                            .header("Authorization", "Bearer " + extA.token())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/apply/tracker")
                            .header("Authorization", "Bearer " + extA.token()))
                    .andExpect(status().isForbidden());

            tokenRevocationService.revoke(extA.jti(), userAId, extA.expiresAt());
            mockMvc.perform(get("/api/v1/apply/extension/drafts")
                            .header("Authorization", "Bearer " + extA.token()))
                    .andExpect(status().isUnauthorized());

            // 7. Approve -> Edit Auto-Invalidation -> Re-Approve -> 2-Thread Concurrent CAS -> Confirm Receipt
            mockMvc.perform(post("/api/v1/apply/drafts/" + draft1Id + "/approve")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ApproveDraftRequest(vReady, hashReady, true))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.workflowStatus").value("APPROVED"));

            MvcResult editedRes = mockMvc.perform(patch("/api/v1/apply/drafts/" + draft1Id + "/answers")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateDraftAnswersRequest(
                                    List.of(new AnswerPatchDto("why_stripe", "Refined Stripe payments answer.", true)),
                                    false))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.workflowStatus").value("READY_FOR_REVIEW"))
                    .andExpect(jsonPath("$.activeApprovalTokenId").isEmpty())
                    .andReturn();
            JsonNode editedJson = objectMapper.readTree(editedRes.getResponse().getContentAsString());
            int vReapprove = editedJson.get("version").asInt();
            String hashReapprove = editedJson.get("contentHash").asText();

            MvcResult reapproveRes = mockMvc.perform(post("/api/v1/apply/drafts/" + draft1Id + "/approve")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new ApproveDraftRequest(vReapprove, hashReapprove, true))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.workflowStatus").value("APPROVED"))
                    .andReturn();
            String approvalTokenId = objectMapper.readTree(reapproveRes.getResponse().getContentAsString())
                    .get("activeApprovalTokenId").asText();

            // 8. Cross-Tenant IDOR Attack Defense (User B targeting User A's answer bank, eval, draft)
            mockMvc.perform(get("/api/v1/apply/profile").header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.initialized").value(false));
            mockMvc.perform(delete("/api/v1/apply/answers/" + answerBankId)
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get("/api/v1/apply/jobs/" + verifiedJob.getId())
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get("/api/v1/apply/drafts/" + draft1Id)
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());
            mockMvc.perform(post("/api/v1/apply/drafts/" + draft1Id + "/approve")
                            .header("Authorization", "Bearer " + tokenB)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new ApproveDraftRequest(vReapprove, hashReapprove, true))))
                    .andExpect(status().isNotFound());
            mockMvc.perform(post("/api/v1/apply/drafts/" + draft1Id + "/submission/start")
                            .header("Authorization", "Bearer " + tokenB)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new StartSubmissionRequest(vReapprove, approvalTokenId))))
                    .andExpect(status().isNotFound());

            // 9. 2-Thread Concurrent CAS Lock -> exactly one 200 and one 409
            String startBody = objectMapper.writeValueAsString(
                    new StartSubmissionRequest(vReapprove, approvalTokenId));
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Callable<Integer> startCall = () -> mockMvc.perform(
                                post("/api/v1/apply/drafts/" + draft1Id + "/submission/start")
                                        .header("Authorization", "Bearer " + tokenA)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(startBody))
                        .andReturn().getResponse().getStatus();
                List<Future<Integer>> futures = pool.invokeAll(List.of(startCall, startCall));
                List<Integer> codes = List.of(futures.get(0).get(), futures.get(1).get());
                assertThat(codes).containsExactlyInAnyOrder(200, 409);
            } finally {
                pool.shutdownNow();
            }

            // Confirm submission receipt -> SUBMITTED_CONFIRMED
            mockMvc.perform(post("/api/v1/apply/drafts/" + draft1Id + "/submission/confirm")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ConfirmSubmissionRequest(
                                    approvalTokenId,
                                    SubmissionChannel.MANUAL_PORTAL_CONFIRMED,
                                    "https://boards.greenhouse.io/stripe/jobs/p10/confirmation",
                                    "STRP-P10-99",
                                    "Thank you for applying to Stripe India. Application received."))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.outcomeStatus").value("SUBMITTED_AWAITING_RESPONSE"));

            // User B IDOR check on confirmed receipt, audit log, and tracker outcome -> 404
            mockMvc.perform(get("/api/v1/apply/drafts/" + draft1Id + "/receipt")
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get("/api/v1/apply/drafts/" + draft1Id + "/audit")
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());
            mockMvc.perform(patch("/api/v1/apply/tracker/" + draft1Id + "/outcome")
                            .header("Authorization", "Bearer " + tokenB)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new UpdateOutcomeRequest(ApplicationOutcomeStatus.REJECTED, null, "IDOR"))))
                    .andExpect(status().isNotFound());

            // 10. Tracker Outcome Progression: INTERVIEWING -> OFFER_RECEIVED + full audit trail check
            mockMvc.perform(patch("/api/v1/apply/tracker/" + draft1Id + "/outcome")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateOutcomeRequest(
                                    ApplicationOutcomeStatus.INTERVIEWING, "2026-12-18", "Tech loop"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.outcomeStatus").value("INTERVIEWING"));

            mockMvc.perform(patch("/api/v1/apply/tracker/" + draft1Id + "/outcome")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateOutcomeRequest(
                                    ApplicationOutcomeStatus.OFFER_RECEIVED, "2026-12-24", "Final offer received"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.outcomeStatus").value("OFFER_RECEIVED"));

            MvcResult auditRes = mockMvc.perform(get("/api/v1/apply/drafts/" + draft1Id + "/audit")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andReturn();
            List<String> auditTypes = new ArrayList<>();
            for (JsonNode n : objectMapper.readTree(auditRes.getResponse().getContentAsString()).get("items")) {
                auditTypes.add(n.get("eventType").asText());
            }
            assertThat(auditTypes).containsSubsequence(
                    "DRAFT_CREATED",
                    "QUESTIONS_ANALYZED",
                    "AI_ANSWERS_DRAFTED",
                    "ANSWERS_UPDATED",
                    "APPROVAL_GRANTED",
                    "APPROVAL_INVALIDATED",
                    "ANSWERS_UPDATED",
                    "APPROVAL_GRANTED",
                    "SUBMISSION_STARTED",
                    "SUBMISSION_CONFIRMED",
                    "OUTCOME_UPDATED",
                    "OUTCOME_UPDATED");

            // 11. Resume Deletion Policy — Non-Cascade (cascade = false)
            // Create Draft 2 bound to resume 2 (Atlassian), approve it, then delete resume 2 with cascade=false
            MvcResult draft2Res = mockMvc.perform(post("/api/v1/apply/drafts")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateApplicationDraftRequest(
                                    undisclosedJob.getId(), resume2Id, null, DraftResumeSourceType.ORIGINAL_IMMUTABLE))))
                    .andExpect(status().isCreated())
                    .andReturn();
            String draft2Id = objectMapper.readTree(draft2Res.getResponse().getContentAsString()).get("id").asText();

            ApplicationDraft d2Doc = draftRepository.findByIdAndOwnerId(draft2Id, userAId).orElseThrow();
            d2Doc.setWorkflowStatus(DraftWorkflowStatus.READY_FOR_REVIEW);
            d2Doc = draftRepository.save(d2Doc);

            MvcResult d2ApproveRes = mockMvc.perform(post("/api/v1/apply/drafts/" + draft2Id + "/approve")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new ApproveDraftRequest(d2Doc.getVersion(), d2Doc.getContentHash(), true))))
                    .andExpect(status().isOk())
                    .andReturn();
            String d2Token = objectMapper.readTree(d2ApproveRes.getResponse().getContentAsString())
                    .get("activeApprovalTokenId").asText();

            mockMvc.perform(delete("/api/v1/resumes/" + resume2Id)
                            .param("cascade", "false")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.affectedApplyDraftsCount").value(1));
            resume2Id = null;

            ApplicationDraft d2After = draftRepository.findByIdAndOwnerId(draft2Id, userAId).orElseThrow();
            assertThat(d2After.getResumeArtifactBytes()).isNull();
            assertThat(d2After.getWorkflowStatus()).isEqualTo(DraftWorkflowStatus.MANUAL_ACTION_REQUIRED);
            assertThat(d2After.getManualActionReason()).isEqualTo("BOUND_RESUME_DELETED");
            assertThat(d2After.getActiveApprovalTokenId()).isNull();
            assertThat(snapshotRepository.findByApprovalTokenIdAndOwnerId(d2Token, userAId))
                    .isPresent().get().extracting(ApprovedDraftSnapshot::isRevoked).isEqualTo(true);

            // 12. Resume Deletion Policy — Cascade (cascade = true)
            // Re-bind draft 2 to resume 1 (still unsubmitted) AND resume 1 is bound to SUBMITTED_CONFIRMED draft 1!
            mockMvc.perform(patch("/api/v1/apply/drafts/" + draft2Id + "/resume")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"resumeId\":\"" + resume1Id + "\",\"sourceType\":\"ORIGINAL_IMMUTABLE\"}"))
                    .andExpect(status().isOk());

            mockMvc.perform(delete("/api/v1/resumes/" + resume1Id)
                            .param("cascade", "true")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.deletionMode").value("CASCADE"))
                    .andExpect(jsonPath("$.affectedApplyDraftsCount").value(1));
            resume1Id = null;

            // Unsubmitted draft 2 + its unsubmitted snapshots/audit events hard-deleted
            assertThat(draftRepository.findByIdAndOwnerId(draft2Id, userAId)).isEmpty();
            assertThat(snapshotRepository.findByOwnerIdAndDraftIdOrderByVersionDesc(userAId, draft2Id)).isEmpty();
            assertThat(auditRepository.findByOwnerIdAndDraftIdOrderByCreatedAtAsc(userAId, draft2Id)).isEmpty();

            // Submitted draft 1 binary bytes & resumeId scrubbed, while immutable SubmissionReceipt proof preserved!
            ApplicationDraft d1AfterCascade = draftRepository.findByIdAndOwnerId(draft1Id, userAId).orElseThrow();
            assertThat(d1AfterCascade.getResumeArtifactBytes()).isNull();
            assertThat(d1AfterCascade.getResumeSnapshot().getResumeId()).isNull();

            mockMvc.perform(get("/api/v1/apply/drafts/" + draft1Id + "/receipt")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.company").value("Stripe India"))
                    .andExpect(jsonPath("$.confirmationCode").value("STRP-P10-99"))
                    .andExpect(jsonPath("$.outcomeStatus").value("OFFER_RECEIVED"));
        } finally {
            if (userAId != null) {
                streamEventRepository.deleteByOwnerId(userAId);
                notificationRepository.deleteByOwnerId(userAId);
                receiptRepository.deleteByOwnerId(userAId);
                snapshotRepository.deleteByOwnerId(userAId);
                auditRepository.deleteByOwnerId(userAId);
                draftRepository.deleteByOwnerId(userAId);
                evaluationRepository.deleteByOwnerId(userAId);
                answerBankRepository.deleteByOwnerId(userAId);
                profileRepository.deleteByOwnerId(userAId);
                extensionSessionRepository.deleteByOwnerId(userAId);
                if (resume1Id != null) resumeRepository.deleteById(resume1Id);
                if (resume2Id != null) resumeRepository.deleteById(resume2Id);
                userRepository.deleteById(userAId);
            }
            if (userBId != null) {
                profileRepository.deleteByOwnerId(userBId);
                userRepository.deleteById(userBId);
            }
            batchRunRepository.findByBatchId(batchId).ifPresent(r -> batchRunRepository.deleteById(r.getId()));
            for (String jid : createdJobIds) {
                discoveredJobRepository.deleteById(jid);
            }
        }
    }

    private void assertHasIndex(Class<?> docClass, String indexName) {
        List<IndexInfo> indexes = mongoTemplate.indexOps(docClass).getIndexInfo();
        assertThat(indexes).extracting(IndexInfo::getName).contains(indexName);
    }

    private JsonNode registerUser(String email, String password, String name) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest(email, password, name))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private Resume saveResume(String ownerId, String fileName, byte[] bytes) {
        Resume r = new Resume();
        r.setOwnerId(ownerId);
        r.setOriginalFileName(fileName);
        r.setMimeType("application/pdf");
        r.setDocumentType("PDF");
        r.setFileSizeBytes(bytes.length);
        r.setContentHash(HashUtils.sha256Hex(bytes));
        r.setOriginalFileBytes(bytes);
        r.setExtractedText("Built Spring Boot 3 microservices with MongoDB Atlas and Kafka.");
        r.setStructuralAtsReport(new StructuralAtsReport(
                93, 1, 380, List.of("EXPERIENCE", "SKILLS"), List.of(), List.of(),
                true, true, List.of(), false, List.of(), "FRESHER",
                "disclaimer", List.of(), List.of(), List.of(), List.of()));
        r.setCreatedAt(Instant.now());
        return resumeRepository.save(r);
    }
}
