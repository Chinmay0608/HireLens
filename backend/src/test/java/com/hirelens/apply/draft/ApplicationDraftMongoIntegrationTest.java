package com.hirelens.apply.draft;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import com.hirelens.apply.draft.dto.UpdateDraftResumeRequest;
import com.hirelens.apply.draft.model.ApplicationDraft;
import com.hirelens.apply.draft.model.DraftResumeSourceType;
import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import com.hirelens.apply.draft.model.QuestionInputType;
import com.hirelens.apply.draft.repository.ApplicationDraftRepository;
import com.hirelens.apply.profile.model.AnswerBankEntry;
import com.hirelens.apply.profile.model.AnswerCategory;
import com.hirelens.apply.profile.model.CandidateProfile;
import com.hirelens.apply.profile.model.SensitivityLevel;
import com.hirelens.apply.profile.repository.AnswerBankEntryRepository;
import com.hirelens.apply.profile.repository.CandidateProfileRepository;
import com.hirelens.apply.evaluation.model.EligibilityStatus;
import com.hirelens.apply.evaluation.model.JobWorkflowStatus;
import com.hirelens.apply.evaluation.model.SalaryClassification;
import com.hirelens.apply.evaluation.model.UserJobEvaluation;
import com.hirelens.apply.evaluation.repository.UserJobEvaluationRepository;
import com.hirelens.auth.dto.RegisterRequest;
import com.hirelens.auth.repository.UserRepository;
import com.hirelens.common.util.HashUtils;
import com.hirelens.config.MongoIndexInitializer;
import com.hirelens.resume.model.ExtractedLink;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.model.StructuralAtsReport;
import com.hirelens.resume.repository.ResumeRepository;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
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
    "hirelens.auth.jwt.secret=hirelens-draft-mongo-jwt-secret-key-32bytes-min!!",
    "hirelens.auth.jwt.issuer=hirelens-draft-mongo-test",
    "hirelens.auth.jwt.expiration-minutes=60"
})
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class ApplicationDraftMongoIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private MongoIndexInitializer mongoIndexInitializer;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ResumeRepository resumeRepository;

    @Autowired
    private DiscoveredJobRepository discoveredJobRepository;

    @Autowired
    private UserJobEvaluationRepository evaluationRepository;

    @Autowired
    private ApplicationDraftRepository draftRepository;

    @Autowired
    private CandidateProfileRepository profileRepository;

    @Autowired
    private AnswerBankEntryRepository answerBankRepository;

    @Test
    void enforcesUniqueIndexBindsImmutableBytesPreventsDuplicatesSwapsResumeAndIsolatesOwners() throws Exception {
        mongoIndexInitializer.ensureIndexes();

        List<IndexInfo> draftIndexes = mongoTemplate.indexOps(ApplicationDraft.class).getIndexInfo();
        assertThat(draftIndexes)
                .extracting(IndexInfo::getName)
                .contains(
                        "idx_application_drafts_owner_fingerprint_unique",
                        "idx_application_drafts_owner_status_updated");
        assertThat(draftIndexes)
                .filteredOn(i -> "idx_application_drafts_owner_fingerprint_unique".equals(i.getName()))
                .singleElement()
                .extracting(IndexInfo::isUnique)
                .isEqualTo(true);

        String tag = UUID.randomUUID().toString().substring(0, 8);
        String emailA = "draft-a-" + tag + "@hirelens-test.local";
        String emailB = "draft-b-" + tag + "@hirelens-test.local";
        String userAId = null;
        String userBId = null;
        String jobId = null;
        String resume1Id = null;
        String resume2Id = null;

        try {
            // 1. Register User A and User B
            MvcResult regA = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RegisterRequest(emailA, "DraftPass!2026", "Draft A"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regAJson = objectMapper.readTree(regA.getResponse().getContentAsString());
            String tokenA = regAJson.get("accessToken").asText();
            userAId = regAJson.get("user").get("id").asText();

            MvcResult regB = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RegisterRequest(emailB, "DraftPass!2026", "Draft B"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regBJson = objectMapper.readTree(regB.getResponse().getContentAsString());
            String tokenB = regBJson.get("accessToken").asText();
            userBId = regBJson.get("user").get("id").asText();

            // 2. Seed two immutable resumes for User A + a discovered job + EVALUATED evaluation
            byte[] pdf1Bytes = ("%PDF-1.7 resume one " + tag).getBytes(StandardCharsets.UTF_8);
            byte[] pdf2Bytes = ("%PDF-1.7 resume two updated " + tag).getBytes(StandardCharsets.UTF_8);
            Resume r1 = persistResume(userAId, "resume_one_" + tag + ".pdf", pdf1Bytes, 91, 3);
            Resume r2 = persistResume(userAId, "resume_two_" + tag + ".pdf", pdf2Bytes, 95, 5);
            resume1Id = r1.getId();
            resume2Id = r2.getId();

            DiscoveredJob job = new DiscoveredJob();
            job.setCanonicalJobFingerprint("fp-mongo-draft-" + tag);
            job.setExternalId("ext-" + tag);
            job.setProvider("GREENHOUSE");
            job.setCompany("Stripe India");
            job.setCompanyLower("stripe india");
            job.setTitle("Software Engineer (2027)");
            job.setCanonicalApplyUrl("https://boards.greenhouse.io/stripe/jobs/" + tag);
            job.setActive(true);
            job.setIngestedAt(Instant.now());
            job = discoveredJobRepository.save(job);
            jobId = job.getId();

            UserJobEvaluation eval = new UserJobEvaluation();
            eval.setOwnerId(userAId);
            eval.setJobId(jobId);
            eval.setCanonicalJobFingerprint(job.getCanonicalJobFingerprint());
            eval.setCompany(job.getCompany());
            eval.setTitle(job.getTitle());
            eval.setWorkflowStatus(JobWorkflowStatus.EVALUATED);
            eval.setEligibilityStatus(EligibilityStatus.ELIGIBLE);
            eval.setSalaryClassification(SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM);
            eval.setFitScore(90);
            eval.setEvaluatedAt(Instant.now());
            eval.setUpdatedAt(Instant.now());
            evaluationRepository.save(eval);

            // 3. Create draft for User A with ORIGINAL_IMMUTABLE
            CreateApplicationDraftRequest createReq = new CreateApplicationDraftRequest(
                    jobId, resume1Id, null, DraftResumeSourceType.ORIGINAL_IMMUTABLE);

            MvcResult createRes = mockMvc.perform(post("/api/v1/apply/drafts")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(createReq)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.version").value(1))
                    .andExpect(jsonPath("$.workflowStatus").value("PREPARING"))
                    .andExpect(jsonPath("$.resumeSnapshot.artifactSha256").value(HashUtils.sha256Hex(pdf1Bytes)))
                    .andExpect(jsonPath("$.resumeSnapshot.structuralAtsScore").value(91))
                    .andExpect(jsonPath("$.resumeSnapshot.detectedLinkCount").value(3))
                    .andExpect(jsonPath("$.resumeSnapshot.preservationSafe").value(true))
                    .andReturn();

            JsonNode createdJson = objectMapper.readTree(createRes.getResponse().getContentAsString());
            String draftId = createdJson.get("id").asText();
            String v1ContentHash = createdJson.get("contentHash").asText();

            // Verify UserJobEvaluation auto-promoted to SHORTLISTED
            assertThat(evaluationRepository.findByOwnerIdAndJobId(userAId, jobId).orElseThrow().getWorkflowStatus())
                    .isEqualTo(JobWorkflowStatus.SHORTLISTED);

            // 4. Duplicate draft creation for same (ownerId, canonicalJobFingerprint) -> 409 Conflict with existing draftId
            mockMvc.perform(post("/api/v1/apply/drafts")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(createReq)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("CONFLICT"))
                    .andExpect(jsonPath("$.draftId").value(draftId))
                    .andExpect(jsonPath("$.existingDraftId").value(draftId));

            // 5. Download bound resume file streams exact bytes
            mockMvc.perform(get("/api/v1/apply/drafts/" + draftId + "/resume-file")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Content-Type", "application/pdf"))
                    .andExpect(header().string("X-Artifact-Sha256", HashUtils.sha256Hex(pdf1Bytes)))
                    .andExpect(content().bytes(pdf1Bytes));

            // 6. Cross-user OwnerContext isolation: User B gets 404 on User A's draft, file, swap, and resume
            mockMvc.perform(get("/api/v1/apply/drafts/" + draftId)
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get("/api/v1/apply/drafts/" + draftId + "/resume-file")
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());
            mockMvc.perform(patch("/api/v1/apply/drafts/" + draftId + "/resume")
                            .header("Authorization", "Bearer " + tokenB)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new UpdateDraftResumeRequest(resume1Id, null, DraftResumeSourceType.ORIGINAL_IMMUTABLE))))
                    .andExpect(status().isNotFound());
            mockMvc.perform(post("/api/v1/apply/drafts")
                            .header("Authorization", "Bearer " + tokenB)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(createReq)))
                    .andExpect(status().isNotFound());

            // 7. Mark draft APPROVED, then swap resume -> increments version=2, updates contentHash, revokes APPROVED -> READY_FOR_REVIEW
            ApplicationDraft stored = draftRepository.findByIdAndOwnerId(draftId, userAId).orElseThrow();
            stored.setWorkflowStatus(DraftWorkflowStatus.APPROVED);
            draftRepository.save(stored);

            MvcResult swapRes = mockMvc.perform(patch("/api/v1/apply/drafts/" + draftId + "/resume")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new UpdateDraftResumeRequest(resume2Id, null, DraftResumeSourceType.ORIGINAL_IMMUTABLE))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.version").value(2))
                    .andExpect(jsonPath("$.workflowStatus").value("READY_FOR_REVIEW"))
                    .andExpect(jsonPath("$.resumeSnapshot.artifactSha256").value(HashUtils.sha256Hex(pdf2Bytes)))
                    .andReturn();

            String v2ContentHash = objectMapper.readTree(swapRes.getResponse().getContentAsString())
                    .get("contentHash").asText();
            assertThat(v2ContentHash).isNotEqualTo(v1ContentHash);

            // Download now streams exact v2 bytes
            mockMvc.perform(get("/api/v1/apply/drafts/" + draftId + "/resume-file")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(content().bytes(pdf2Bytes));

            // List drafts returns User A's draft (and 0 for User B)
            mockMvc.perform(get("/api/v1/apply/drafts")
                            .header("Authorization", "Bearer " + tokenA)
                            .param("status", "READY_FOR_REVIEW"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.items[0].id").value(draftId));

            mockMvc.perform(get("/api/v1/apply/drafts")
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(0));

            // 8. Phase 6: Seed CandidateProfile + LEGAL AnswerBankEntry, analyze questions -> NEEDS_CANDIDATE_INPUT
            CandidateProfile profileA = new CandidateProfile(userAId);
            profileA.setFullName("Draft Candidate A");
            profileA.setLinkedinUrl("https://linkedin.com/in/draft-a");
            profileRepository.save(profileA);

            AnswerBankEntry legalEntry = new AnswerBankEntry();
            legalEntry.setOwnerId(userAId);
            legalEntry.setCategory(AnswerCategory.WORK_AUTHORIZATION);
            legalEntry.setQuestionKey("india_work_auth");
            legalEntry.setQuestionLabel("Are you legally authorized to work in India?");
            legalEntry.setAnswerValue("Yes, legally authorized to work in India.");
            legalEntry.setSensitivityLevel(SensitivityLevel.LEGAL);
            legalEntry.setVerifiedByCandidate(true);
            answerBankRepository.save(legalEntry);

            AnalyzeQuestionsRequest analyzeReq = new AnalyzeQuestionsRequest(List.of(
                    new IncomingQuestionDto("linkedin_url", "LinkedIn URL", QuestionInputType.URL, true, List.of()),
                    new IncomingQuestionDto("india_work_auth", "Are you legally authorized to work in India?", QuestionInputType.RADIO, true, List.of("Yes", "No")),
                    new IncomingQuestionDto("notice_period", "What is your notice period?", QuestionInputType.TEXT, true, List.of())));

            mockMvc.perform(post("/api/v1/apply/drafts/" + draftId + "/questions/analyze")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(analyzeReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.version").value(3))
                    .andExpect(jsonPath("$.workflowStatus").value("NEEDS_CANDIDATE_INPUT"))
                    .andExpect(jsonPath("$.questionAnswers[0].source").value("PROFILE_FACT"))
                    .andExpect(jsonPath("$.questionAnswers[0].confirmedByCandidate").value(true))
                    .andExpect(jsonPath("$.questionAnswers[1].source").value("ANSWER_BANK"))
                    .andExpect(jsonPath("$.questionAnswers[1].confirmedByCandidate").value(false))
                    .andExpect(jsonPath("$.questionAnswers[2].source").value("UNANSWERED"))
                    .andExpect(jsonPath("$.reviewBlockers.length()").value(3));

            // 9. Patch & confirm remaining blockers -> version=4, contentHash updated, READY_FOR_REVIEW
            UpdateDraftAnswersRequest patchReq = new UpdateDraftAnswersRequest(
                    List.of(
                            new AnswerPatchDto("india_work_auth", "Yes, legally authorized to work in India.", true),
                            new AnswerPatchDto("notice_period", "Immediate upon 2027 graduation", true)),
                    false);

            MvcResult patchedRes = mockMvc.perform(patch("/api/v1/apply/drafts/" + draftId + "/answers")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(patchReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.version").value(4))
                    .andExpect(jsonPath("$.workflowStatus").value("READY_FOR_REVIEW"))
                    .andExpect(jsonPath("$.reviewBlockers.length()").value(0))
                    .andReturn();

            String v4Hash = objectMapper.readTree(patchedRes.getResponse().getContentAsString())
                    .get("contentHash").asText();
            assertThat(v4Hash).isNotEqualTo(v2ContentHash);

            // 10. Mark APPROVED in MongoDB, then edit an answer -> revokes APPROVED -> READY_FOR_REVIEW, version=5
            ApplicationDraft approvedDraft = draftRepository.findByIdAndOwnerId(draftId, userAId).orElseThrow();
            approvedDraft.setWorkflowStatus(DraftWorkflowStatus.APPROVED);
            draftRepository.save(approvedDraft);

            mockMvc.perform(patch("/api/v1/apply/drafts/" + draftId + "/answers")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateDraftAnswersRequest(
                                    List.of(new AnswerPatchDto("notice_period", "Available June 2027", true)), false))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.version").value(5))
                    .andExpect(jsonPath("$.workflowStatus").value("READY_FOR_REVIEW"));
        } finally {
            if (userAId != null) {
                draftRepository.deleteByOwnerId(userAId);
                evaluationRepository.deleteByOwnerId(userAId);
                answerBankRepository.deleteByOwnerId(userAId);
                profileRepository.deleteByOwnerId(userAId);
                if (resume1Id != null) resumeRepository.deleteByIdAndOwnerId(resume1Id, userAId);
                if (resume2Id != null) resumeRepository.deleteByIdAndOwnerId(resume2Id, userAId);
                userRepository.deleteById(userAId);
            }
            if (userBId != null) {
                draftRepository.deleteByOwnerId(userBId);
                userRepository.deleteById(userBId);
            }
            if (jobId != null) {
                discoveredJobRepository.deleteById(jobId);
            }
        }
    }

    private Resume persistResume(
            String ownerId, String fileName, byte[] bytes, int atsScore, int linkCount) {
        List<ExtractedLink> links = java.util.stream.IntStream.range(0, linkCount)
                .mapToObj(i -> new ExtractedLink(
                        "https://example.com/u/" + i,
                        "Link " + i,
                        ExtractedLink.LinkSource.PDF_ANNOTATION,
                        1,
                        null))
                .toList();
        StructuralAtsReport report = new StructuralAtsReport(
                atsScore, 1, 400, List.of("EXPERIENCE", "SKILLS"), List.of(), List.of(),
                true, true, List.of(), false, List.of(), "FRESHER",
                "disclaimer", List.of(), List.of(), List.of(), links);

        Resume r = new Resume();
        r.setOwnerId(ownerId);
        r.setOriginalFileName(fileName);
        r.setMimeType("application/pdf");
        r.setDocumentType("PDF");
        r.setFileSizeBytes(bytes.length);
        r.setContentHash(HashUtils.sha256Hex(bytes));
        r.setExtractedText("Candidate Java Spring Boot resume");
        r.setOriginalFileBytes(bytes);
        r.setStructuralAtsReport(report);
        r.setCreatedAt(Instant.now());
        return resumeRepository.save(r);
    }
}
