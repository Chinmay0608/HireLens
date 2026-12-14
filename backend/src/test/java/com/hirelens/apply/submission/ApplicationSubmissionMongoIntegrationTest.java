package com.hirelens.apply.submission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.draft.dto.AnalyzeQuestionsRequest;
import com.hirelens.apply.draft.dto.AnalyzeQuestionsRequest.IncomingQuestionDto;
import com.hirelens.apply.draft.dto.CreateApplicationDraftRequest;
import com.hirelens.apply.draft.dto.UpdateDraftAnswersRequest;
import com.hirelens.apply.draft.dto.UpdateDraftAnswersRequest.AnswerPatchDto;
import com.hirelens.apply.draft.model.ApplicationDraft;
import com.hirelens.apply.draft.model.DraftResumeSourceType;
import com.hirelens.apply.draft.model.QuestionInputType;
import com.hirelens.apply.draft.repository.ApplicationDraftRepository;
import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionFormSchemaRequest;
import com.hirelens.apply.submission.dto.SubmissionDtos.ApproveDraftRequest;
import com.hirelens.apply.submission.dto.SubmissionDtos.ConfirmSubmissionRequest;
import com.hirelens.apply.submission.dto.SubmissionDtos.StartSubmissionRequest;
import com.hirelens.apply.submission.model.ApplicationAuditEvent;
import com.hirelens.apply.submission.model.ApprovedDraftSnapshot;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "hirelens.auth.enabled=true",
    "hirelens.auth.jwt.secret=hirelens-submission-mongo-jwt-secret-key-32bytes!",
    "hirelens.auth.jwt.issuer=hirelens-submission-mongo-test",
    "hirelens.auth.jwt.expiration-minutes=60"
})
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class ApplicationSubmissionMongoIntegrationTest {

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
    private ResumeRepository resumeRepository;

    @Autowired
    private DiscoveredJobRepository discoveredJobRepository;

    @Autowired
    private ApplicationDraftRepository draftRepository;

    @Autowired
    private ApprovedDraftSnapshotRepository snapshotRepository;

    @Autowired
    private SubmissionReceiptRepository receiptRepository;

    @Autowired
    private ApplicationAuditEventRepository auditRepository;

    @Test
    void fullApprovalInvalidationConcurrentCasLockReceiptAndAuditLifecycleAgainstRealMongo() throws Exception {
        mongoIndexInitializer.ensureIndexes();

        // Verify Phase 8 MongoDB indexes exist
        List<IndexInfo> snapIndexes = mongoTemplate.indexOps(ApprovedDraftSnapshot.class).getIndexInfo();
        assertThat(snapIndexes)
                .extracting(IndexInfo::getName)
                .contains("idx_approved_snapshots_token_unique", "idx_approved_snapshots_owner_draft_version");

        List<IndexInfo> receiptIndexes = mongoTemplate.indexOps(SubmissionReceipt.class).getIndexInfo();
        assertThat(receiptIndexes)
                .extracting(IndexInfo::getName)
                .contains("idx_submission_receipts_owner_draft_unique", "idx_submission_receipts_owner_submitted");

        List<IndexInfo> auditIndexes = mongoTemplate.indexOps(ApplicationAuditEvent.class).getIndexInfo();
        assertThat(auditIndexes)
                .extracting(IndexInfo::getName)
                .contains("idx_application_audit_owner_draft_created");

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String email = "phase8-user-" + suffix + "@example.com";
        String userId = null;
        String resumeId = null;
        String jobId = null;
        String draftId = null;

        try {
            // 1. Register user & seed resume + job
            MvcResult regRes = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new RegisterRequest(email, "StrongPass#2026!", "Phase 8 Candidate"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regJson = objectMapper.readTree(regRes.getResponse().getContentAsString());
            String userToken = regJson.get("accessToken").asText();
            userId = regJson.get("user").get("id").asText();

            byte[] pdfBytes = ("%PDF-1.7 Phase 8 immutable bytes " + suffix).getBytes(StandardCharsets.UTF_8);
            StructuralAtsReport atsReport = new StructuralAtsReport(
                    92, 1, 350, List.of("EXPERIENCE", "SKILLS"), List.of(), List.of(),
                    true, true, List.of(), false, List.of(), "FRESHER",
                    "disclaimer", List.of(), List.of(), List.of(), List.of());
            Resume resume = new Resume();
            resume.setOwnerId(userId);
            resume.setOriginalFileName("phase8_resume_" + suffix + ".pdf");
            resume.setMimeType("application/pdf");
            resume.setDocumentType("PDF");
            resume.setFileSizeBytes(pdfBytes.length);
            resume.setContentHash(HashUtils.sha256Hex(pdfBytes));
            resume.setOriginalFileBytes(pdfBytes);
            resume.setExtractedText("Built distributed Spring Boot microservices with MongoDB Atlas.");
            resume.setStructuralAtsReport(atsReport);
            resume.setCreatedAt(Instant.now());
            resumeId = resumeRepository.save(resume).getId();

            DiscoveredJob job = new DiscoveredJob();
            job.setCanonicalJobFingerprint("fp-phase8-" + suffix);
            job.setExternalId("ext-phase8-" + suffix);
            job.setProvider("GREENHOUSE");
            job.setCompany("Atlassian India");
            job.setCompanyLower("atlassian india");
            job.setTitle("Software Engineer 2027");
            job.setCanonicalApplyUrl("https://boards.greenhouse.io/atlassian/jobs/" + suffix);
            job.setActive(true);
            job.setIngestedAt(Instant.now());
            jobId = discoveredJobRepository.save(job).getId();

            // 2. Create draft -> v1
            MvcResult createRes = mockMvc.perform(post("/api/v1/apply/drafts")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new CreateApplicationDraftRequest(
                                    jobId, resumeId, null, DraftResumeSourceType.ORIGINAL_IMMUTABLE))))
                    .andExpect(status().isCreated())
                    .andReturn();
            draftId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("id").asText();

            // 3. Analyze 1 question -> v2 (NEEDS_CANDIDATE_INPUT), answer + confirm -> v3 (READY_FOR_REVIEW)
            mockMvc.perform(post("/api/v1/apply/drafts/" + draftId + "/questions/analyze")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AnalyzeQuestionsRequest(List.of(
                                    new IncomingQuestionDto(
                                            "why_atlassian",
                                            "Why do you want to join Atlassian?",
                                            QuestionInputType.TEXTAREA,
                                            true,
                                            List.of()))))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.workflowStatus").value("NEEDS_CANDIDATE_INPUT"));

            MvcResult readyRes = mockMvc.perform(patch("/api/v1/apply/drafts/" + draftId + "/answers")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateDraftAnswersRequest(
                                    List.of(new AnswerPatchDto(
                                            "why_atlassian",
                                            "Excited about developer productivity platforms.",
                                            true)),
                                    false))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.workflowStatus").value("READY_FOR_REVIEW"))
                    .andReturn();
            JsonNode readyJson = objectMapper.readTree(readyRes.getResponse().getContentAsString());
            int v3 = readyJson.get("version").asInt();
            String hashV3 = readyJson.get("contentHash").asText();

            // 4. Scoped extension JWT MUST receive 403 Forbidden on POST /approve
            String extToken = jwtTokenService.issueExtensionToken(userId, email).token();
            mockMvc.perform(post("/api/v1/apply/drafts/" + draftId + "/approve")
                            .header("Authorization", "Bearer " + extToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new ApproveDraftRequest(v3, hashV3, true))))
                    .andExpect(status().isForbidden());

            // 5. Candidate web JWT approves v3 -> APPROVED
            MvcResult approveRes1 = mockMvc.perform(post("/api/v1/apply/drafts/" + draftId + "/approve")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new ApproveDraftRequest(v3, hashV3, true))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.workflowStatus").value("APPROVED"))
                    .andExpect(jsonPath("$.approvedVersion").value(v3))
                    .andExpect(jsonPath("$.activeApprovalTokenId").isNotEmpty())
                    .andReturn();
            String firstTokenId = objectMapper.readTree(approveRes1.getResponse().getContentAsString())
                    .get("activeApprovalTokenId").asText();

            // 6. Edit answer after approval -> automatically invalidates approval & revokes snapshot!
            MvcResult editedRes = mockMvc.perform(patch("/api/v1/apply/drafts/" + draftId + "/answers")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateDraftAnswersRequest(
                                    List.of(new AnswerPatchDto(
                                            "why_atlassian",
                                            "Updated motivation: love Jira & developer tooling.",
                                            true)),
                                    false))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.workflowStatus").value("READY_FOR_REVIEW"))
                    .andExpect(jsonPath("$.activeApprovalTokenId").isEmpty())
                    .andReturn();
            JsonNode editedJson = objectMapper.readTree(editedRes.getResponse().getContentAsString());
            int v4 = editedJson.get("version").asInt();
            String hashV4 = editedJson.get("contentHash").asText();

            assertThat(snapshotRepository.findByApprovalTokenIdAndOwnerId(firstTokenId, userId))
                    .isPresent()
                    .get()
                    .extracting(ApprovedDraftSnapshot::isRevoked)
                    .isEqualTo(true);

            // 7. Re-approve v4 -> APPROVED
            MvcResult approveRes2 = mockMvc.perform(post("/api/v1/apply/drafts/" + draftId + "/approve")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new ApproveDraftRequest(v4, hashV4, true))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.workflowStatus").value("APPROVED"))
                    .andReturn();
            String activeTokenId = objectMapper.readTree(approveRes2.getResponse().getContentAsString())
                    .get("activeApprovalTokenId").asText();

            // 8. Extension form-schema now reflects isApproved=true + approvedVersion + approvalTokenId
            mockMvc.perform(post("/api/v1/apply/extension/form-schema")
                            .header("Authorization", "Bearer " + extToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ExtensionFormSchemaRequest(
                                    draftId,
                                    v4,
                                    "https://boards.greenhouse.io/atlassian/jobs/" + suffix,
                                    false,
                                    List.of()))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.isApproved").value(true))
                    .andExpect(jsonPath("$.approvedVersion").value(v4))
                    .andExpect(jsonPath("$.approvalTokenId").value(activeTokenId));

            // 9. Concurrent POST /submission/start -> EXACTLY 1 succeeds (200) and 1 gets 409 Conflict
            final String finalDraftId = draftId;
            String startBody = objectMapper.writeValueAsString(
                    new StartSubmissionRequest(v4, activeTokenId));
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Callable<Integer> startCall = () -> mockMvc.perform(
                                post("/api/v1/apply/drafts/" + finalDraftId + "/submission/start")
                                        .header("Authorization", "Bearer " + userToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(startBody))
                        .andReturn()
                        .getResponse()
                        .getStatus();
                List<Future<Integer>> futures = pool.invokeAll(List.of(startCall, startCall));
                List<Integer> statuses = new ArrayList<>();
                for (Future<Integer> f : futures) {
                    statuses.add(f.get());
                }
                assertThat(statuses).containsExactlyInAnyOrder(200, 409);
            } finally {
                pool.shutdownNow();
            }

            // 10. Confirm submission: blank snippet rejected (400), valid snippet succeeds (201)
            mockMvc.perform(post("/api/v1/apply/drafts/" + draftId + "/submission/confirm")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ConfirmSubmissionRequest(
                                    activeTokenId,
                                    SubmissionChannel.MANUAL_PORTAL_CONFIRMED,
                                    "https://boards.greenhouse.io/atlassian/jobs/" + suffix + "/confirmation",
                                    "ATL-2027-01",
                                    "   "))))
                    .andExpect(status().isBadRequest());

            mockMvc.perform(post("/api/v1/apply/drafts/" + draftId + "/submission/confirm")
                            .header("Authorization", "Bearer " + userToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ConfirmSubmissionRequest(
                                    activeTokenId,
                                    SubmissionChannel.MANUAL_PORTAL_CONFIRMED,
                                    "https://boards.greenhouse.io/atlassian/jobs/" + suffix + "/confirmation",
                                    "ATL-2027-01",
                                    "Thank you for applying to Software Engineer 2027 at Atlassian India."))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.channel").value("MANUAL_PORTAL_CONFIRMED"))
                    .andExpect(jsonPath("$.confirmationCode").value("ATL-2027-01"))
                    .andExpect(jsonPath("$.approvedVersion").value(v4));

            // 11. GET /receipt returns immutable receipt & GET /draft shows SUBMITTED_CONFIRMED
            mockMvc.perform(get("/api/v1/apply/drafts/" + draftId + "/receipt")
                            .header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.confirmationCode").value("ATL-2027-01"));

            mockMvc.perform(get("/api/v1/apply/drafts/" + draftId)
                            .header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.workflowStatus").value("SUBMITTED_CONFIRMED"));

            // 12. GET /audit verifies complete chronological append-only event sequence
            MvcResult auditRes = mockMvc.perform(get("/api/v1/apply/drafts/" + draftId + "/audit")
                            .header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode auditItems = objectMapper.readTree(auditRes.getResponse().getContentAsString()).get("items");
            List<String> eventTypes = new ArrayList<>();
            for (JsonNode item : auditItems) {
                eventTypes.add(item.get("eventType").asText());
            }
            assertThat(eventTypes).containsSubsequence(
                    "DRAFT_CREATED",
                    "QUESTIONS_ANALYZED",
                    "ANSWERS_UPDATED",
                    "APPROVAL_GRANTED",
                    "APPROVAL_INVALIDATED",
                    "ANSWERS_UPDATED",
                    "APPROVAL_GRANTED",
                    "SUBMISSION_STARTED",
                    "SUBMISSION_CONFIRMED");
        } finally {
            if (draftId != null) {
                if (userId != null) {
                    receiptRepository.findByOwnerIdAndDraftId(userId, draftId)
                            .ifPresent(r -> receiptRepository.deleteById(r.getId()));
                    snapshotRepository.findByOwnerIdAndDraftIdOrderByVersionDesc(userId, draftId)
                            .forEach(s -> snapshotRepository.deleteById(s.getId()));
                    auditRepository.findByOwnerIdAndDraftIdOrderByCreatedAtAsc(userId, draftId)
                            .forEach(e -> auditRepository.deleteById(e.getId()));
                }
                draftRepository.deleteById(draftId);
            }
            if (jobId != null) discoveredJobRepository.deleteById(jobId);
            if (resumeId != null) resumeRepository.deleteById(resumeId);
            if (userId != null) userRepository.deleteById(userId);
        }
    }
}
