package com.hirelens.apply.autopilot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.apply.autopilot.dto.AutopilotDtos.IncomingDomFieldDto;
import com.hirelens.apply.autopilot.dto.AutopilotDtos.ResolveFieldsRequest;
import com.hirelens.apply.autopilot.dto.AutopilotDtos.StartAutopilotRequest;
import com.hirelens.apply.autopilot.dto.AutopilotDtos.SubmitAnswerItemDto;
import com.hirelens.apply.autopilot.dto.AutopilotDtos.SubmitAutopilotAnswersRequest;
import com.hirelens.apply.autopilot.dto.AutopilotDtos.UpdateItemStatusRequest;
import com.hirelens.apply.autopilot.model.AutopilotJobItemStatus;
import com.hirelens.apply.autopilot.model.AutopilotSession;
import com.hirelens.apply.autopilot.repository.AutopilotSessionRepository;
import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.evaluation.repository.UserJobEvaluationRepository;
import com.hirelens.apply.events.repository.ApplyStreamEventRepository;
import com.hirelens.apply.profile.dto.EligibilityPolicyDto;
import com.hirelens.apply.profile.dto.NotificationPreferencesDto;
import com.hirelens.apply.profile.dto.UpsertCandidateProfileRequest;
import com.hirelens.apply.profile.repository.AnswerBankEntryRepository;
import com.hirelens.apply.profile.repository.CandidateProfileRepository;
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
    "hirelens.auth.jwt.secret=hirelens-autopilot-mongo-secret-key-32bytes-minimum!!",
    "hirelens.auth.jwt.issuer=hirelens-autopilot-test",
    "hirelens.auth.jwt.expiration-minutes=60"
})
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class AutopilotServiceAndMongoIntegrationTest {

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
    private AnswerBankEntryRepository answerBankRepository;

    @Autowired
    private DiscoveredJobRepository discoveredJobRepository;

    @Autowired
    private UserJobEvaluationRepository evaluationRepository;

    @Autowired
    private ResumeRepository resumeRepository;

    @Autowired
    private AutopilotSessionRepository autopilotSessionRepository;

    @Autowired
    private SubmissionReceiptRepository receiptRepository;

    @Autowired
    private ApplyStreamEventRepository streamEventRepository;

    @Test
    void runsFullAutopilotSessionLeaseResolveAnswerMemoryResumeAndTrackerReceiptLifecycle() throws Exception {
        mongoIndexInitializer.ensureIndexes();

        List<IndexInfo> indexes = mongoTemplate.indexOps(AutopilotSession.class).getIndexInfo();
        assertThat(indexes)
                .extracting(IndexInfo::getName)
                .contains("idx_autopilot_sessions_owner_status_updated");

        String tag = UUID.randomUUID().toString().substring(0, 8);
        String emailA = "autopilot-a-" + tag + "@example.com";
        String emailB = "autopilot-b-" + tag + "@example.com";
        String userAId = null;
        String userBId = null;
        String resumeId = null;
        String jobId = null;

        try {
            MvcResult regA = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new RegisterRequest(emailA, "PilotPass#2026!", "Pilot A"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regAJson = objectMapper.readTree(regA.getResponse().getContentAsString());
            String tokenA = regAJson.get("accessToken").asText();
            userAId = regAJson.get("user").get("id").asText();

            MvcResult regB = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new RegisterRequest(emailB, "PilotPass#2026!", "Pilot B"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regBJson = objectMapper.readTree(regB.getResponse().getContentAsString());
            String tokenB = regBJson.get("accessToken").asText();
            userBId = regBJson.get("user").get("id").asText();

            // Save User A profile + resume + discovered job
            UpsertCandidateProfileRequest profileReq = new UpsertCandidateProfileRequest(
                    "Aarav Sharma",
                    emailA,
                    "+919876543210",
                    "Bengaluru",
                    "India",
                    "https://linkedin.com/in/aarav",
                    "https://github.com/aarav",
                    null,
                    null,
                    "B.Tech",
                    "CSE",
                    "IIIT Bengaluru",
                    2027,
                    "8.9",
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
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(profileReq)))
                    .andExpect(status().isOk());

            byte[] pdfBytes = ("%PDF-1.7 autopilot resume " + tag).getBytes(StandardCharsets.UTF_8);
            Resume resume = new Resume();
            resume.setOwnerId(userAId);
            resume.setOriginalFileName("aarav_resume_" + tag + ".pdf");
            resume.setMimeType("application/pdf");
            resume.setDocumentType("PDF");
            resume.setFileSizeBytes(pdfBytes.length);
            resume.setContentHash(HashUtils.sha256Hex(pdfBytes));
            resume.setOriginalFileBytes(pdfBytes);
            resume.setExtractedText("Built Spring Boot 3 microservices with MongoDB and Docker.");
            resume.setStructuralAtsReport(new StructuralAtsReport(
                    92, 1, 320, List.of("EXPERIENCE"), List.of(), List.of(),
                    true, true, List.of(), false, List.of(), "FRESHER",
                    "disclaimer", List.of(), List.of(), List.of(), List.of()));
            resume.setCreatedAt(Instant.now());
            resumeId = resumeRepository.save(resume).getId();

            DiscoveredJob job = new DiscoveredJob();
            job.setCanonicalJobFingerprint("fp-autopilot-" + tag);
            job.setExternalId("ext-ap-" + tag);
            job.setProvider("GREENHOUSE");
            job.setCompany("Databricks India");
            job.setCompanyLower("databricks india");
            job.setTitle("Software Engineer (Java Backend 2027)");
            job.setLocations(List.of("Bengaluru, India"));
            job.setLocationRaw("Bengaluru, India");
            job.setWorkplaceType("HYBRID");
            job.setCanonicalApplyUrl("https://boards.greenhouse.io/databricks/jobs/ap-" + tag);
            job.setDescriptionText("Java Spring Boot MongoDB Docker fresher role. CTC ₹18 - 22 LPA.");
            job.setCompensationRawSnippets(List.of("CTC ₹18 - 22 LPA"));
            job.setActive(true);
            job.setIngestedAt(Instant.now());
            jobId = discoveredJobRepository.save(job).getId();

            // 1. Start Autopilot session with single natural-language command
            MvcResult startRes = mockMvc.perform(post("/api/v1/apply/autopilot/start")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new StartAutopilotRequest(
                                    "Start job hunting for Java / Spring Boot 10+ LPA roles",
                                    1,
                                    resumeId,
                                    true))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("RUNNING"))
                    .andExpect(jsonPath("$.dailyTarget").value(1))
                    .andExpect(jsonPath("$.parsedMinCtcLpa").value(10.0))
                    .andExpect(jsonPath("$.activeQueue.length()").value(1))
                    .andExpect(jsonPath("$.activeQueue[0].jobId").value(jobId))
                    .andReturn();
            String sessionId = objectMapper.readTree(startRes.getResponse().getContentAsString()).get("id").asText();

            // User B cannot access User A's Autopilot session (404)
            mockMvc.perform(post("/api/v1/apply/autopilot/" + sessionId + "/pause")
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());

            // 2. Local Playwright runner authenticates with scoped extension/pilot token -> leases next job & downloads resume
            String pilotToken = jwtTokenService.issueExtensionToken(userAId, emailA).token();
            mockMvc.perform(post("/api/v1/apply/autopilot/" + sessionId + "/next-job")
                            .header("Authorization", "Bearer " + pilotToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.hasJob").value(true))
                    .andExpect(jsonPath("$.jobItem.jobId").value(jobId))
                    .andExpect(jsonPath("$.jobItem.itemStatus").value("AUTOFILLING"))
                    .andExpect(jsonPath("$.resumeDownloadUrl").value("/api/v1/apply/autopilot/" + sessionId + "/resume-file"));

            mockMvc.perform(get("/api/v1/apply/autopilot/" + sessionId + "/resume-file")
                            .header("Authorization", "Bearer " + pilotToken))
                    .andExpect(status().isOk())
                    .andExpect(content().bytes(pdfBytes));

            // 3. Pilot sends DOM fields: email (known from profile) + notice period (unknown required) -> PAUSED_FOR_INPUT
            MvcResult resolveRes1 = mockMvc.perform(post("/api/v1/apply/autopilot/" + sessionId + "/items/" + jobId + "/resolve-fields")
                            .header("Authorization", "Bearer " + pilotToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ResolveFieldsRequest(List.of(
                                    new IncomingDomFieldDto("email", "email", "email", "Email Address", "EMAIL", true, List.of()),
                                    new IncomingDomFieldDto("notice_period", "notice_period", "np", "What is your notice period?", "TEXT", true, List.of()))))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.allFieldsResolved").value(false))
                    .andExpect(jsonPath("$.itemStatus").value("NEEDS_USER_INPUT"))
                    .andExpect(jsonPath("$.readyToFill.length()").value(1))
                    .andExpect(jsonPath("$.pendingQuestions.length()").value(1))
                    .andReturn();
            String pendingQuestionId = objectMapper.readTree(resolveRes1.getResponse().getContentAsString())
                    .get("pendingQuestions").get(0).get("questionId").asText();

            // 4. Candidate answers in live Command Feed with saveToMemory=true -> saved to AnswerBank & session resumes RUNNING
            mockMvc.perform(post("/api/v1/apply/autopilot/" + sessionId + "/answer")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new SubmitAutopilotAnswersRequest(
                                    jobId,
                                    List.of(new SubmitAnswerItemDto(
                                            pendingQuestionId,
                                            "notice_period",
                                            "What is your notice period?",
                                            "Immediate / June 2027",
                                            true))))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("RUNNING"))
                    .andExpect(jsonPath("$.activeQueue[0].itemStatus").value("AUTOFILLING"));

            assertThat(answerBankRepository.findByOwnerIdAndQuestionKey(userAId, "notice_period")).isPresent();

            // 5. Pilot re-resolves fields -> allFieldsResolved=true!
            mockMvc.perform(post("/api/v1/apply/autopilot/" + sessionId + "/items/" + jobId + "/resolve-fields")
                            .header("Authorization", "Bearer " + pilotToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ResolveFieldsRequest(List.of(
                                    new IncomingDomFieldDto("email", "email", "email", "Email Address", "EMAIL", true, List.of()),
                                    new IncomingDomFieldDto("notice_period", "notice_period", "np", "What is your notice period?", "TEXT", true, List.of()))))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.allFieldsResolved").value(true))
                    .andExpect(jsonPath("$.readyToFill.length()").value(2));

            // 6. Pilot highlights Submit -> READY_FOR_USER_SUBMIT; Candidate submits -> SUBMITTED + SubmissionReceipt in Tracker!
            mockMvc.perform(post("/api/v1/apply/autopilot/" + sessionId + "/items/" + jobId + "/status")
                            .header("Authorization", "Bearer " + pilotToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateItemStatusRequest(
                                    AutopilotJobItemStatus.READY_FOR_USER_SUBMIT,
                                    "Filled 2 fields + attached PDF — review and click Submit.",
                                    null, null, null))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.stats.readyToSubmitCount").value(1));

            mockMvc.perform(post("/api/v1/apply/autopilot/" + sessionId + "/items/" + jobId + "/status")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateItemStatusRequest(
                                    AutopilotJobItemStatus.SUBMITTED,
                                    "Submitted Databricks India!",
                                    "https://boards.greenhouse.io/databricks/confirmation",
                                    "DBX-2027",
                                    "Thank you for applying to Databricks India."))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.stats.submittedCount").value(1));

            // Tracker immediately displays the confirmed Autopilot submission!
            mockMvc.perform(get("/api/v1/apply/tracker")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.funnelCounts.totalApplications").value(1))
                    .andExpect(jsonPath("$.items[0].company").value("Databricks India"));
        } finally {
            if (userAId != null) {
                autopilotSessionRepository.deleteByOwnerId(userAId);
                streamEventRepository.deleteByOwnerId(userAId);
                receiptRepository.deleteByOwnerId(userAId);
                evaluationRepository.deleteByOwnerId(userAId);
                answerBankRepository.deleteByOwnerId(userAId);
                profileRepository.deleteByOwnerId(userAId);
                if (resumeId != null) resumeRepository.deleteById(resumeId);
                userRepository.deleteById(userAId);
            }
            if (userBId != null) {
                autopilotSessionRepository.deleteByOwnerId(userBId);
                userRepository.deleteById(userBId);
            }
            if (jobId != null) {
                discoveredJobRepository.deleteById(jobId);
            }
        }
    }
}
