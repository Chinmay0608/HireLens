package com.hirelens.apply.extension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.draft.dto.CreateApplicationDraftRequest;
import com.hirelens.apply.draft.model.AnswerSourceType;
import com.hirelens.apply.draft.model.ApplicationDraft;
import com.hirelens.apply.draft.model.DraftQuestionAnswer;
import com.hirelens.apply.draft.model.DraftResumeSourceType;
import com.hirelens.apply.draft.model.QuestionInputType;
import com.hirelens.apply.draft.repository.ApplicationDraftRepository;
import com.hirelens.apply.evaluation.repository.UserJobEvaluationRepository;
import com.hirelens.apply.extension.dto.ExtensionDtos.DetectedFormFieldDto;
import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionExtractJobRequest;
import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionFormSchemaRequest;
import com.hirelens.apply.profile.dto.EligibilityPolicyDto;
import com.hirelens.apply.profile.dto.UpsertCandidateProfileRequest;
import com.hirelens.apply.profile.model.SensitivityLevel;
import com.hirelens.apply.profile.repository.CandidateProfileRepository;
import com.hirelens.auth.dto.ExtensionTokenDtos.MintExtensionTokenRequest;
import com.hirelens.auth.dto.RegisterRequest;
import com.hirelens.auth.model.ExtensionSession;
import com.hirelens.auth.repository.ExtensionSessionRepository;
import com.hirelens.auth.repository.UserRepository;
import com.hirelens.common.util.HashUtils;
import com.hirelens.config.MongoIndexInitializer;
import com.hirelens.resume.model.Resume;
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
    "hirelens.auth.jwt.secret=hirelens-ext-mongo-jwt-secret-key-32bytes-minimum!",
    "hirelens.auth.jwt.issuer=hirelens-ext-mongo-test",
    "hirelens.auth.jwt.expiration-minutes=60"
})
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class ApplyExtensionMongoIntegrationTest {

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
    private ExtensionSessionRepository extensionSessionRepository;

    @Autowired
    private CandidateProfileRepository profileRepository;

    @Autowired
    private ResumeRepository resumeRepository;

    @Autowired
    private DiscoveredJobRepository discoveredJobRepository;

    @Autowired
    private UserJobEvaluationRepository evaluationRepository;

    @Autowired
    private ApplicationDraftRepository draftRepository;

    @Test
    void fullExtensionFlowTokenMintExtractEvaluateFormSchemaGuardsAndRevocation() throws Exception {
        mongoIndexInitializer.ensureIndexes();

        List<String> sessionIndexes = mongoTemplate.indexOps(ExtensionSession.class)
                .getIndexInfo().stream().map(IndexInfo::getName).toList();
        assertThat(sessionIndexes).contains(
                "idx_extension_sessions_owner_issued",
                "idx_extension_sessions_expires_at");

        String tag = UUID.randomUUID().toString().substring(0, 8);
        String email = "ext-flow-" + tag + "@hirelens-test.local";
        String userId = null;
        String resumeId = null;
        String jobId = null;

        try {
            // 1. Register user and save profile
            MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RegisterRequest(email, "ExtPass!2026", "Ext Candidate"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regJson = objectMapper.readTree(reg.getResponse().getContentAsString());
            String userJwt = regJson.get("accessToken").asText();
            userId = regJson.get("user").get("id").asText();

            UpsertCandidateProfileRequest profileReq = new UpsertCandidateProfileRequest(
                    "Alex Fixture", "alex@example.com", "+91 9000012345", "Bengaluru", "India",
                    "https://linkedin.com/in/alex-fixture", "https://github.com/alex-fixture",
                    null, null, "B.Tech", "CSE", "Example University", 2027, "8.9",
                    new EligibilityPolicyDto(
                            List.of("Software Engineer", "Java Backend Developer"),
                            List.of("Senior"),
                            List.of("Java", "Spring Boot"),
                            List.of("Docker"),
                            2027, 0.0, 1.0, true, true, true,
                            List.of("Bengaluru"), true, 10.0, true));

            mockMvc.perform(put("/api/v1/apply/profile")
                            .header("Authorization", "Bearer " + userJwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(profileReq)))
                    .andExpect(status().isOk());

            // 2. Mint scoped extension token via authenticated user JWT
            MvcResult mintRes = mockMvc.perform(post("/api/v1/auth/extension-token")
                            .header("Authorization", "Bearer " + userJwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new MintExtensionTokenRequest("Work Laptop Chrome"))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.audience").value("hirelens-extension"))
                    .andExpect(jsonPath("$.scope").value("apply:extension"))
                    .andExpect(jsonPath("$.label").value("Work Laptop Chrome"))
                    .andReturn();
            JsonNode mintJson = objectMapper.readTree(mintRes.getResponse().getContentAsString());
            String extJwt = mintJson.get("token").asText();
            String extJti = mintJson.get("jti").asText();

            // Verify listed under active extension tokens
            mockMvc.perform(get("/api/v1/auth/extension-tokens")
                            .header("Authorization", "Bearer " + userJwt))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].jti").value(extJti))
                    .andExpect(jsonPath("$.items[0].active").value(true));

            // 3. Extension token extracts & evaluates a live job posting
            ExtensionExtractJobRequest extractReq = new ExtensionExtractJobRequest(
                    "https://boards.greenhouse.io/extco-" + tag + "/jobs/999?utm_source=linkedin&gh_src=abc",
                    "ExtCo India",
                    "Java Backend Developer (2027)",
                    "Bengaluru, India",
                    "Class of 2027. 0-1 years. Java, Spring Boot, Docker. CTC ₹15 - 18 LPA.",
                    "GREENHOUSE");

            MvcResult extractRes = mockMvc.perform(post("/api/v1/apply/extension/extract-job")
                            .header("Authorization", "Bearer " + extJwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(extractReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.jobId").isNotEmpty())
                    .andExpect(jsonPath("$.evaluationSummary.eligibilityStatus").value("ELIGIBLE"))
                    .andExpect(jsonPath("$.evaluationSummary.salaryClassification").value("VERIFIED_AT_OR_ABOVE_MINIMUM"))
                    .andReturn();
            jobId = objectMapper.readTree(extractRes.getResponse().getContentAsString()).get("jobId").asText();

            DiscoveredJob persistedJob = discoveredJobRepository.findById(jobId).orElseThrow();
            assertThat(persistedJob.getDiscoveredVia()).isEqualTo("CHROME_EXTENSION");
            assertThat(persistedJob.getCanonicalApplyUrl()).doesNotContain("utm_source").doesNotContain("gh_src");

            // 4. Create immutable resume & draft for the job (with user JWT)
            byte[] pdfBytes = ("%PDF-1.7 ext bound resume " + tag).getBytes(StandardCharsets.UTF_8);
            Resume resume = new Resume();
            resume.setOwnerId(userId);
            resume.setOriginalFileName("alex_resume.pdf");
            resume.setMimeType("application/pdf");
            resume.setDocumentType("PDF");
            resume.setFileSizeBytes(pdfBytes.length);
            resume.setContentHash(HashUtils.sha256Hex(pdfBytes));
            resume.setOriginalFileBytes(pdfBytes);
            resume.setCreatedAt(Instant.now());
            resume = resumeRepository.save(resume);
            resumeId = resume.getId();

            MvcResult draftRes = mockMvc.perform(post("/api/v1/apply/drafts")
                            .header("Authorization", "Bearer " + userJwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new CreateApplicationDraftRequest(jobId, resumeId, null, DraftResumeSourceType.ORIGINAL_IMMUTABLE))))
                    .andExpect(status().isCreated())
                    .andReturn();
            String draftId = objectMapper.readTree(draftRes.getResponse().getContentAsString()).get("id").asText();

            // Attach an unconfirmed LEGAL question and an unconfirmed AI_DRAFTED question on the draft
            ApplicationDraft draft = draftRepository.findByIdAndOwnerId(draftId, userId).orElseThrow();
            DraftQuestionAnswer unconfirmedLegal = new DraftQuestionAnswer();
            unconfirmedLegal.setQuestionId("work_auth");
            unconfirmedLegal.setQuestionKey("work_auth");
            unconfirmedLegal.setLabel("Are you legally authorized to work in India?");
            unconfirmedLegal.setInputType(QuestionInputType.TEXT);
            unconfirmedLegal.setSensitivityLevel(SensitivityLevel.LEGAL);
            unconfirmedLegal.setSource(AnswerSourceType.ANSWER_BANK);
            unconfirmedLegal.setAnswerText("Yes");
            unconfirmedLegal.setConfirmedByCandidate(false);

            DraftQuestionAnswer unconfirmedAi = new DraftQuestionAnswer();
            unconfirmedAi.setQuestionId("why_extco");
            unconfirmedAi.setQuestionKey("why_extco");
            unconfirmedAi.setLabel("Why do you want to join ExtCo?");
            unconfirmedAi.setInputType(QuestionInputType.TEXTAREA);
            unconfirmedAi.setSensitivityLevel(SensitivityLevel.STANDARD);
            unconfirmedAi.setSource(AnswerSourceType.AI_DRAFTED);
            unconfirmedAi.setAnswerText("I build Spring Boot services.");
            unconfirmedAi.setConfirmedByCandidate(false);

            draft.setQuestionAnswers(List.of(unconfirmedLegal, unconfirmedAi));
            draft.setVersion(2);
            draftRepository.save(draft);

            // 5. Extension lists active drafts
            mockMvc.perform(get("/api/v1/apply/extension/drafts")
                            .header("Authorization", "Bearer " + extJwt))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].id").value(draftId))
                    .andExpect(jsonPath("$.items[0].version").value(2));

            // 6. Stale draft version -> 409 Conflict
            ExtensionFormSchemaRequest staleReq = new ExtensionFormSchemaRequest(
                    draftId, 1, persistedJob.getCanonicalApplyUrl(), false, List.of());
            mockMvc.perform(post("/api/v1/apply/extension/form-schema")
                            .header("Authorization", "Bearer " + extJwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(staleReq)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.currentVersion").value(2));

            // 7. CAPTCHA detected -> blocked=true, empty fillableFields
            ExtensionFormSchemaRequest captchaReq = new ExtensionFormSchemaRequest(
                    draftId, 2, persistedJob.getCanonicalApplyUrl(), true,
                    List.of(new DetectedFormFieldDto("email__0", "email", "email", "Email", "TEXT", true, List.of(), false)));
            mockMvc.perform(post("/api/v1/apply/extension/form-schema")
                            .header("Authorization", "Bearer " + extJwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(captchaReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.blocked").value(true))
                    .andExpect(jsonPath("$.blockReason").value("CAPTCHA_OR_BOT_CHALLENGE_DETECTED"))
                    .andExpect(jsonPath("$.fillableFields.length()").value(0));

            // 8. Normal form schema: verified profile fields -> fillableFields; unconfirmed LEGAL & AI -> blockedFieldsRequiringReview; file -> fileUploadFields
            ExtensionFormSchemaRequest normalReq = new ExtensionFormSchemaRequest(
                    draftId, 2, persistedJob.getCanonicalApplyUrl(), false,
                    List.of(
                            new DetectedFormFieldDto("email__0", "email", "email", "Email Address", "TEXT", true, List.of(), false),
                            new DetectedFormFieldDto("linkedin__1", "linkedin", "linkedin", "LinkedIn URL", "URL", false, List.of(), false),
                            new DetectedFormFieldDto("work_auth", "work_auth", "work_auth", "Are you legally authorized to work in India?", "TEXT", true, List.of(), false),
                            new DetectedFormFieldDto("why_extco", "why_extco", "why_extco", "Why do you want to join ExtCo?", "TEXTAREA", true, List.of(), false),
                            new DetectedFormFieldDto("resume__4", "resume", "resume", "Upload Resume", "FILE", true, List.of(), true)));

            mockMvc.perform(post("/api/v1/apply/extension/form-schema")
                            .header("Authorization", "Bearer " + extJwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(normalReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.blocked").value(false))
                    .andExpect(jsonPath("$.fillableFields.length()").value(2))
                    .andExpect(jsonPath("$.fillableFields[0].value").value("alex@example.com"))
                    .andExpect(jsonPath("$.fillableFields[1].value").value("https://linkedin.com/in/alex-fixture"))
                    .andExpect(jsonPath("$.blockedFieldsRequiringReview.length()").value(2))
                    .andExpect(jsonPath("$.fileUploadFields.length()").value(1))
                    .andExpect(jsonPath("$.fileUploadFields[0].resumeFilename").value("alex_resume.pdf"));

            // 9. Extension downloads bound resume bytes
            mockMvc.perform(get("/api/v1/apply/drafts/" + draftId + "/resume-file")
                            .header("Authorization", "Bearer " + extJwt))
                    .andExpect(status().isOk())
                    .andExpect(content().bytes(pdfBytes));

            // 10. Revoke extension token -> immediately rejected with 401
            mockMvc.perform(delete("/api/v1/auth/extension-token/" + extJti)
                            .header("Authorization", "Bearer " + userJwt))
                    .andExpect(status().isNoContent());

            mockMvc.perform(get("/api/v1/apply/extension/drafts")
                            .header("Authorization", "Bearer " + extJwt))
                    .andExpect(status().isUnauthorized());
        } finally {
            if (userId != null) {
                extensionSessionRepository.deleteByOwnerId(userId);
                draftRepository.deleteByOwnerId(userId);
                evaluationRepository.deleteByOwnerId(userId);
                profileRepository.deleteByOwnerId(userId);
                if (resumeId != null) resumeRepository.deleteByIdAndOwnerId(resumeId, userId);
                userRepository.deleteById(userId);
            }
            if (jobId != null) {
                discoveredJobRepository.deleteById(jobId);
            }
        }
    }
}
