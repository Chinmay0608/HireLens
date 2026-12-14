package com.hirelens.apply.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.draft.dto.CreateApplicationDraftRequest;
import com.hirelens.apply.draft.model.DraftResumeSourceType;
import com.hirelens.apply.draft.repository.ApplicationDraftRepository;
import com.hirelens.apply.evaluation.repository.UserJobEvaluationRepository;
import com.hirelens.apply.evaluation.service.UserJobEvaluationService;
import com.hirelens.apply.events.model.ApplyStreamEvent;
import com.hirelens.apply.events.model.ApplyStreamEventType;
import com.hirelens.apply.events.repository.ApplyStreamEventRepository;
import com.hirelens.apply.events.service.ApplyEventBroker;
import com.hirelens.apply.notification.model.ApplyNotification;
import com.hirelens.apply.notification.repository.ApplyNotificationRepository;
import com.hirelens.apply.profile.dto.EligibilityPolicyDto;
import com.hirelens.apply.profile.dto.NotificationPreferencesDto;
import com.hirelens.apply.profile.dto.UpsertCandidateProfileRequest;
import com.hirelens.apply.profile.repository.CandidateProfileRepository;
import com.hirelens.apply.submission.dto.ApplyTrackerDtos.UpdateOutcomeRequest;
import com.hirelens.apply.submission.dto.SubmissionDtos.ApproveDraftRequest;
import com.hirelens.apply.submission.dto.SubmissionDtos.ConfirmSubmissionRequest;
import com.hirelens.apply.submission.dto.SubmissionDtos.StartSubmissionRequest;
import com.hirelens.apply.submission.model.ApplicationOutcomeStatus;
import com.hirelens.apply.submission.model.SubmissionChannel;
import com.hirelens.apply.submission.model.SubmissionReceipt;
import com.hirelens.apply.submission.repository.ApplicationAuditEventRepository;
import com.hirelens.apply.submission.repository.ApprovedDraftSnapshotRepository;
import com.hirelens.apply.submission.repository.SubmissionReceiptRepository;
import com.hirelens.auth.dto.RegisterRequest;
import com.hirelens.auth.repository.UserRepository;
import com.hirelens.auth.service.JwtTokenService;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "hirelens.auth.enabled=true",
    "hirelens.auth.jwt.secret=hirelens-phase9-mongo-jwt-secret-key-32bytes-min!",
    "hirelens.auth.jwt.issuer=hirelens-phase9-mongo-test",
    "hirelens.auth.jwt.expiration-minutes=60"
})
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class ApplyPhase9MongoIntegrationTest {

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
    private UserRepository userRepository;

    @Autowired
    private CandidateProfileRepository profileRepository;

    @Autowired
    private DiscoveredJobRepository discoveredJobRepository;

    @Autowired
    private UserJobEvaluationRepository evaluationRepository;

    @Autowired
    private UserJobEvaluationService evaluationService;

    @Autowired
    private ApplyNotificationRepository notificationRepository;

    @Autowired
    private ApplyStreamEventRepository streamEventRepository;

    @Autowired
    private ApplyEventBroker eventBroker;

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

    @Test
    void verifiesIndexesSseLastEventIdReplayDigestDeduplicationAndOutcomeTrackerWithAudit() throws Exception {
        mongoIndexInitializer.ensureIndexes();

        // 1. Verify Phase 9 MongoDB indexes (unique + TTL)
        List<IndexInfo> streamIndexes = mongoTemplate.indexOps(ApplyStreamEvent.class).getIndexInfo();
        assertThat(streamIndexes)
                .extracting(IndexInfo::getName)
                .contains(
                        "idx_apply_stream_events_event_id_unique",
                        "idx_apply_stream_events_owner_seq",
                        "idx_apply_stream_events_ttl");

        List<IndexInfo> notifIndexes = mongoTemplate.indexOps(ApplyNotification.class).getIndexInfo();
        assertThat(notifIndexes)
                .extracting(IndexInfo::getName)
                .contains(
                        "idx_apply_notifications_owner_dedup_unique",
                        "idx_apply_notifications_owner_created",
                        "idx_apply_notifications_ttl");
        assertThat(notifIndexes)
                .filteredOn(i -> "idx_apply_notifications_owner_dedup_unique".equals(i.getName()))
                .singleElement()
                .extracting(IndexInfo::isUnique)
                .isEqualTo(true);

        List<IndexInfo> receiptIndexes = mongoTemplate.indexOps(SubmissionReceipt.class).getIndexInfo();
        assertThat(receiptIndexes)
                .extracting(IndexInfo::getName)
                .contains("idx_submission_receipts_owner_outcome_submitted");

        String tag = UUID.randomUUID().toString().substring(0, 8);
        String email = "phase9-user-" + tag + "@example.com";
        String userId = null;
        String resumeId = null;
        String draftId = null;
        List<String> createdJobIds = new ArrayList<>();

        try {
            // 2. Register user & save CandidateProfile with NotificationPreferences
            MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new RegisterRequest(email, "Phase9Pass#2026!", "Phase 9 User"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regJson = objectMapper.readTree(reg.getResponse().getContentAsString());
            String userToken = regJson.get("accessToken").asText();
            userId = regJson.get("user").get("id").asText();

            UpsertCandidateProfileRequest profileReq = new UpsertCandidateProfileRequest(
                    "Phase 9 Candidate",
                    email,
                    "+919999999999",
                    "Bengaluru",
                    "India",
                    null,
                    null,
                    null,
                    null,
                    "B.Tech",
                    "CSE",
                    "Test Institute",
                    2027,
                    "8.8",
                    new EligibilityPolicyDto(
                            List.of("Software Engineer", "Backend Engineer"),
                            List.of("Senior", "Staff"),
                            List.of("Java", "Spring Boot", "MongoDB"),
                            List.of("Docker"),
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
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(profileReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.notificationPreferences.inAppDigestEnabled").value(true))
                    .andExpect(jsonPath("$.notificationPreferences.minFitScoreForDigest").value(40))
                    .andExpect(jsonPath("$.notificationPreferences.includeUndisclosedInDigest").value(true));

            // 3. Extension JWT MUST receive 403 Forbidden on SSE stream, notifications, and tracker
            String extToken = jwtTokenService.issueExtensionToken(userId, email).token();
            mockMvc.perform(get("/api/v1/apply/events/stream")
                            .header("Authorization", "Bearer " + extToken))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/apply/notifications")
                            .header("Authorization", "Bearer " + extToken))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/apply/tracker")
                            .header("Authorization", "Bearer " + extToken))
                    .andExpect(status().isForbidden());

            // 4. Test persisted SSE Last-Event-ID replay without race conditions
            ApplyStreamEvent ev1 = eventBroker.publish(
                    userId, ApplyStreamEventType.DISCOVERY_BATCH_INGESTED, "Batch 1 ingested", Map.of("batchId", "b1"));
            ApplyStreamEvent ev2 = eventBroker.publish(
                    userId, ApplyStreamEventType.EVALUATIONS_UPDATED, "Evaluations updated", Map.of("batchId", "b1"));
            assertThat(ev2.getSequence()).isGreaterThan(ev1.getSequence());

            // Querying replay strictly after ev1 returns ONLY ev2
            List<ApplyStreamEvent> replayedAfterEv1 =
                    streamEventRepository.findTop100ByOwnerIdAndSequenceGreaterThanOrderBySequenceAsc(
                            userId, ev1.getSequence());
            assertThat(replayedAfterEv1)
                    .extracting(ApplyStreamEvent::getEventId)
                    .containsExactly(ev2.getEventId());

            // HTTP SSE endpoint responds with 200 text/event-stream and replays ev2 when Last-Event-ID = ev1
            MvcResult sseRes = mockMvc.perform(get("/api/v1/apply/events/stream")
                            .header("Authorization", "Bearer " + userToken)
                            .header("Last-Event-ID", ev1.getEventId()))
                    .andExpect(status().isOk())
                    .andReturn();
            assertThat(sseRes.getResponse().getContentType()).contains("text/event-stream");

            // 5. Evaluate 2 qualifying jobs (1 VERIFIED >= 10 LPA, 1 UNDISCLOSED) -> digest separates counts!
            DiscoveredJob verifiedJob = saveJob(
                    "fp-p9-ver-" + tag,
                    "Stripe India",
                    "Software Engineer (2027 Grad)",
                    "Bengaluru, India",
                    "Java Spring Boot MongoDB Docker fresher role. CTC ₹18 LPA.",
                    List.of("CTC ₹18 LPA"));
            DiscoveredJob undisclosedJob = saveJob(
                    "fp-p9-und-" + tag,
                    "Atlassian India",
                    "Backend Engineer (2027 Grad)",
                    "Bengaluru, India",
                    "Java Spring Boot MongoDB Docker fresher role. Competitive compensation.",
                    List.of());
            createdJobIds.add(verifiedJob.getId());
            createdJobIds.add(undisclosedJob.getId());

            evaluationService.evaluateJobsForAllProfiles(List.of(verifiedJob, undisclosedJob), "batch-p9-" + tag);

            MvcResult notifListRes = mockMvc.perform(get("/api/v1/apply/notifications")
                            .header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.unreadCount").value(1))
                    .andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].verifiedAtOrAboveMinCount").value(1))
                    .andExpect(jsonPath("$.items[0].undisclosedManualReviewCount").value(1))
                    .andReturn();
            String notifId = objectMapper.readTree(notifListRes.getResponse().getContentAsString())
                    .get("items").get(0).get("id").asText();

            // Re-running same jobs on the same UTC date creates ZERO duplicate digest notifications
            evaluationService.evaluateJobsForAllProfiles(List.of(verifiedJob, undisclosedJob), "batch-p9-dup-" + tag);
            mockMvc.perform(get("/api/v1/apply/notifications")
                            .header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(1));

            // Mark notification read
            mockMvc.perform(post("/api/v1/apply/notifications/" + notifId + "/read")
                            .header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.read").value(true));
            mockMvc.perform(get("/api/v1/apply/notifications")
                            .header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.unreadCount").value(0));

            // 6. Create & confirm an application draft -> verify Tracker funnel & outcome audit log
            byte[] pdfBytes = ("%PDF-1.7 phase9 resume " + tag).getBytes(StandardCharsets.UTF_8);
            Resume resume = new Resume();
            resume.setOwnerId(userId);
            resume.setOriginalFileName("phase9_resume_" + tag + ".pdf");
            resume.setMimeType("application/pdf");
            resume.setDocumentType("PDF");
            resume.setFileSizeBytes(pdfBytes.length);
            resume.setContentHash(HashUtils.sha256Hex(pdfBytes));
            resume.setOriginalFileBytes(pdfBytes);
            resume.setExtractedText("Java Spring Boot MongoDB");
            resume.setStructuralAtsReport(new StructuralAtsReport(
                    90, 1, 300, List.of("EXPERIENCE"), List.of(), List.of(),
                    true, true, List.of(), false, List.of(), "FRESHER",
                    "disclaimer", List.of(), List.of(), List.of(), List.of()));
            resume.setCreatedAt(Instant.now());
            resumeId = resumeRepository.save(resume).getId();

            MvcResult draftRes = mockMvc.perform(post("/api/v1/apply/drafts")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateApplicationDraftRequest(
                                    verifiedJob.getId(), resumeId, null, DraftResumeSourceType.ORIGINAL_IMMUTABLE))))
                    .andExpect(status().isCreated())
                    .andReturn();
            draftId = objectMapper.readTree(draftRes.getResponse().getContentAsString()).get("id").asText();

            // Mark draft READY_FOR_REVIEW (via direct repo update for zero-question fast path) & approve + confirm
            var draftDoc = draftRepository.findByIdAndOwnerId(draftId, userId).orElseThrow();
            draftDoc.setWorkflowStatus(com.hirelens.apply.draft.model.DraftWorkflowStatus.READY_FOR_REVIEW);
            draftDoc = draftRepository.save(draftDoc);

            MvcResult approveRes = mockMvc.perform(post("/api/v1/apply/drafts/" + draftId + "/approve")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ApproveDraftRequest(
                                    draftDoc.getVersion(), draftDoc.getContentHash(), true))))
                    .andExpect(status().isOk())
                    .andReturn();
            String approvalTokenId = objectMapper.readTree(approveRes.getResponse().getContentAsString())
                    .get("activeApprovalTokenId").asText();

            mockMvc.perform(post("/api/v1/apply/drafts/" + draftId + "/submission/start")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new StartSubmissionRequest(draftDoc.getVersion(), approvalTokenId))))
                    .andExpect(status().isOk());

            mockMvc.perform(post("/api/v1/apply/drafts/" + draftId + "/submission/confirm")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ConfirmSubmissionRequest(
                                    approvalTokenId,
                                    SubmissionChannel.MANUAL_PORTAL_CONFIRMED,
                                    "https://boards.greenhouse.io/stripe/jobs/1/confirmation",
                                    "STRP-P9-01",
                                    "Thank you for applying to Stripe India."))))
                    .andExpect(status().isOk());

            // Tracker shows 1 confirmed application in SUBMITTED_AWAITING_RESPONSE
            mockMvc.perform(get("/api/v1/apply/tracker")
                            .header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.funnelCounts.totalApplications").value(1))
                    .andExpect(jsonPath("$.funnelCounts.submittedCount").value(1))
                    .andExpect(jsonPath("$.items[0].outcomeStatus").value("SUBMITTED_AWAITING_RESPONSE"));

            // Update outcome stage to ASSESSMENT_OA with nextActionDate & candidateNotes
            mockMvc.perform(patch("/api/v1/apply/tracker/" + draftId + "/outcome")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateOutcomeRequest(
                                    ApplicationOutcomeStatus.ASSESSMENT_OA,
                                    "2026-12-20",
                                    "HackerRank OA link received"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.outcomeStatus").value("ASSESSMENT_OA"))
                    .andExpect(jsonPath("$.nextActionDate").value("2026-12-20"))
                    .andExpect(jsonPath("$.candidateNotes").value("HackerRank OA link received"));

            // Funnel reflects ASSESSMENT_OA = 1 and submittedCount = 0
            mockMvc.perform(get("/api/v1/apply/tracker")
                            .header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.funnelCounts.assessmentCount").value(1))
                    .andExpect(jsonPath("$.funnelCounts.submittedCount").value(0));

            // Append-only audit log includes OUTCOME_UPDATED
            MvcResult auditRes = mockMvc.perform(get("/api/v1/apply/drafts/" + draftId + "/audit")
                            .header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode auditItems = objectMapper.readTree(auditRes.getResponse().getContentAsString()).get("items");
            List<String> types = new ArrayList<>();
            for (JsonNode n : auditItems) {
                types.add(n.get("eventType").asText());
            }
            assertThat(types).contains("SUBMISSION_CONFIRMED", "OUTCOME_UPDATED");
        } finally {
            if (userId != null) {
                streamEventRepository.deleteByOwnerId(userId);
                notificationRepository.deleteByOwnerId(userId);
                receiptRepository.deleteByOwnerId(userId);
                snapshotRepository.deleteByOwnerId(userId);
                auditRepository.deleteByOwnerId(userId);
                draftRepository.deleteByOwnerId(userId);
                evaluationRepository.deleteByOwnerId(userId);
                profileRepository.deleteByOwnerId(userId);
                if (resumeId != null) resumeRepository.deleteById(resumeId);
                userRepository.deleteById(userId);
            }
            for (String jid : createdJobIds) {
                discoveredJobRepository.deleteById(jid);
            }
        }
    }

    private DiscoveredJob saveJob(
            String fp,
            String company,
            String title,
            String location,
            String description,
            List<String> compSnippets) {
        DiscoveredJob job = new DiscoveredJob();
        job.setCanonicalJobFingerprint(fp);
        job.setExternalId(fp);
        job.setProvider("GREENHOUSE");
        job.setCompany(company);
        job.setCompanyLower(company.toLowerCase());
        job.setTitle(title);
        job.setLocations(List.of(location));
        job.setLocationRaw(location);
        job.setWorkplaceType("HYBRID");
        job.setCanonicalApplyUrl("https://boards.greenhouse.io/test/jobs/" + fp);
        job.setDescriptionText(description);
        job.setCompensationRawSnippets(compSnippets);
        job.setActive(true);
        job.setIngestedAt(Instant.now());
        return discoveredJobRepository.save(job);
    }
}
