package com.hirelens.apply.outreach;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.events.repository.ApplyStreamEventRepository;
import com.hirelens.apply.outreach.dto.OutreachDtos.AutoPrepareOutreachRequest;
import com.hirelens.apply.outreach.dto.OutreachDtos.ExtractContactRequest;
import com.hirelens.apply.outreach.dto.OutreachDtos.GenerateOutreachRequest;
import com.hirelens.apply.outreach.dto.OutreachDtos.UpdateOutreachDraftRequest;
import com.hirelens.apply.outreach.dto.OutreachDtos.UpdateOutreachStatusRequest;
import com.hirelens.apply.outreach.model.OutreachDraft;
import com.hirelens.apply.outreach.model.OutreachStatus;
import com.hirelens.apply.outreach.model.OutreachType;
import com.hirelens.apply.outreach.repository.OutreachDraftRepository;
import com.hirelens.apply.profile.dto.EligibilityPolicyDto;
import com.hirelens.apply.profile.dto.NotificationPreferencesDto;
import com.hirelens.apply.profile.dto.UpsertCandidateProfileRequest;
import com.hirelens.apply.profile.repository.CandidateProfileRepository;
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
    "hirelens.auth.jwt.secret=hirelens-outreach-mongo-secret-key-32bytes-minimum!!",
    "hirelens.auth.jwt.issuer=hirelens-outreach-test",
    "hirelens.auth.jwt.expiration-minutes=60"
})
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class OutreachServiceAndMongoIntegrationTest {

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
    private ResumeRepository resumeRepository;

    @Autowired
    private DiscoveredJobRepository discoveredJobRepository;

    @Autowired
    private OutreachDraftRepository outreachRepository;

    @Autowired
    private ApplyStreamEventRepository streamEventRepository;

    @Test
    void extractsContactsGeneratesGroundedDraftSupportsGmailLifecycleAndEnforcesIdorIsolation() throws Exception {
        mongoIndexInitializer.ensureIndexes();

        List<IndexInfo> indexes = mongoTemplate.indexOps(OutreachDraft.class).getIndexInfo();
        assertThat(indexes)
                .extracting(IndexInfo::getName)
                .contains("idx_outreach_drafts_owner_updated", "idx_outreach_drafts_owner_status_updated");

        String tag = UUID.randomUUID().toString().substring(0, 8);
        String emailA = "outreach-a-" + tag + "@example.com";
        String emailB = "outreach-b-" + tag + "@example.com";
        String userAId = null;
        String userBId = null;
        String resumeId = null;
        String jobId = null;

        try {
            MvcResult regA = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new RegisterRequest(emailA, "OutreachPass#2026!", "Outreach A"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regAJson = objectMapper.readTree(regA.getResponse().getContentAsString());
            String tokenA = regAJson.get("accessToken").asText();
            userAId = regAJson.get("user").get("id").asText();

            MvcResult regB = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new RegisterRequest(emailB, "OutreachPass#2026!", "Outreach B"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regBJson = objectMapper.readTree(regB.getResponse().getContentAsString());
            String tokenB = regBJson.get("accessToken").asText();
            userBId = regBJson.get("user").get("id").asText();

            UpsertCandidateProfileRequest profileReq = new UpsertCandidateProfileRequest(
                    "Rohan Verma",
                    emailA,
                    "+919811112233",
                    "Jaipur",
                    "India",
                    "https://www.linkedin.com/in/rohan-verma",
                    "https://github.com/rohanverma",
                    null,
                    null,
                    "B.Tech",
                    "IT",
                    "IIIT Jaipur",
                    2027,
                    "8.8",
                    new EligibilityPolicyDto(
                            List.of("Backend Engineer"),
                            List.of("Senior"),
                            List.of("Java", "Spring Boot"),
                            List.of("Docker"),
                            2027,
                            0.0,
                            1.0,
                            true,
                            true,
                            true,
                            List.of("Jaipur", "Bengaluru"),
                            true,
                            10.0,
                            true),
                    new NotificationPreferencesDto(true, 40, true));

            mockMvc.perform(put("/api/v1/apply/profile")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(profileReq)))
                    .andExpect(status().isOk());

            byte[] pdfBytes = ("%PDF-1.7 outreach resume " + tag).getBytes(StandardCharsets.UTF_8);
            Resume resume = new Resume();
            resume.setOwnerId(userAId);
            resume.setOriginalFileName("Chinmay_Maheshwari_Resume.pdf");
            resume.setMimeType("application/pdf");
            resume.setDocumentType("PDF");
            resume.setFileSizeBytes(pdfBytes.length);
            resume.setContentHash(HashUtils.sha256Hex(pdfBytes));
            resume.setOriginalFileBytes(pdfBytes);
            resume.setExtractedText("• Built 2 Spring Boot microservices with Kafka and Redis.\n• Shipped 238 Vitest tests.");
            resume.setStructuralAtsReport(new StructuralAtsReport(
                    94, 1, 320, List.of("PROJECTS"), List.of(), List.of(),
                    true, true, List.of(), false, List.of(), "FRESHER",
                    "disclaimer", List.of(), List.of(), List.of(), List.of()));
            resume.setCreatedAt(Instant.now());
            resumeId = resumeRepository.save(resume).getId();

            DiscoveredJob job = new DiscoveredJob();
            job.setCanonicalJobFingerprint("fp-outreach-" + tag);
            job.setExternalId("ext-out-" + tag);
            job.setProvider("ASHBY");
            job.setCompany("FinScale Labs");
            job.setCompanyLower("finscale labs");
            job.setTitle("Backend Engineering Intern");
            job.setLocations(List.of("Bengaluru"));
            job.setCanonicalApplyUrl("https://jobs.ashbyhq.com/finscale/" + tag);
            job.setDescriptionText("Hiring Backend Intern! Email careers@finscale.in with your resume.");
            job.setActive(true);
            job.setFirstSeenAt(Instant.now());
            job.setLastSeenAt(Instant.now());
            job.setIngestedAt(Instant.now());
            jobId = discoveredJobRepository.save(job).getId();

            // 0. One-click Auto-Prepare batch discovers email from JD, prepares DRAFT for approval, and skips duplicates cleanly
            mockMvc.perform(post("/api/v1/apply/outreach/auto-prepare")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new AutoPrepareOutreachRequest(
                                    "Find contacts and prepare cold emails",
                                    OutreachType.COLD_EMAIL,
                                    10,
                                    resumeId))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.createdCount").value(1))
                    .andExpect(jsonPath("$.createdDrafts[0].recipientEmail").value("careers@finscale.in"))
                    .andExpect(jsonPath("$.createdDrafts[0].contactSource").value("EXTRACTED_FROM_JD"))
                    .andExpect(jsonPath("$.createdDrafts[0].status").value("DRAFT"));

            // Re-running auto-prepare skips existing role cleanly without duplicates
            mockMvc.perform(post("/api/v1/apply/outreach/auto-prepare")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.createdCount").value(0))
                    .andExpect(jsonPath("$.skippedExistingCount").value(1));

            // 1. Extract email + company + type from pasted social post
            String post = "Hiring Software Engineering Intern at FinScale! Send your resume to hiring@finscale.dev or apply via https://www.linkedin.com/posts/finscale-123 — happy to refer strong 2027 grads.";
            mockMvc.perform(post("/api/v1/apply/outreach/extract")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ExtractContactRequest(post))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.primaryEmail").value("hiring@finscale.dev"))
                    .andExpect(jsonPath("$.postUrl").value("https://www.linkedin.com/posts/finscale-123"))
                    .andExpect(jsonPath("$.suggestedType").value("REFERRAL_REQUEST"));

            // 2. Generate grounded draft extracting email automatically from linked job / pasted post
            MvcResult genRes = mockMvc.perform(post("/api/v1/apply/outreach/generate")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new GenerateOutreachRequest(
                                    OutreachType.REFERRAL_REQUEST,
                                    jobId,
                                    "Priya",
                                    null,
                                    null,
                                    null,
                                    null,
                                    post,
                                    resumeId,
                                    "Excited about your distributed backend work."))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("DRAFT"))
                    .andExpect(jsonPath("$.company").value("FinScale Labs"))
                    .andExpect(jsonPath("$.recipientEmail").value("hiring@finscale.dev"))
                    .andExpect(jsonPath("$.gmailComposeUrl").value(org.hamcrest.Matchers.containsString("https://mail.google.com/mail/?view=cm&fs=1")))
                    .andReturn();

            String draftId = objectMapper.readTree(genRes.getResponse().getContentAsString()).get("id").asText();

            // 3. Edit draft & mark SENT -> REPLIED
            mockMvc.perform(patch("/api/v1/apply/outreach/" + draftId)
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateOutreachDraftRequest(
                                    "Priya",
                                    "priya@finscale.dev",
                                    "FinScale Labs",
                                    "Backend Engineering Intern",
                                    "Referral Request: Backend Intern at FinScale Labs — Rohan Verma",
                                    "Hi Priya, attaching my resume for the Backend Intern role."))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.recipientEmail").value("priya@finscale.dev"));

            mockMvc.perform(get("/api/v1/apply/outreach/" + draftId + "/resume-file")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(header().exists("X-Artifact-Sha256"))
                    .andExpect(content().bytes(pdfBytes));

            mockMvc.perform(post("/api/v1/apply/outreach/" + draftId + "/status")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateOutreachStatusRequest(OutreachStatus.SENT))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("SENT"))
                    .andExpect(jsonPath("$.sentAt").isNotEmpty());

            // Verify expected summary counts (2 total: auto-prepared FinScale draft + updated FinScale draft where 1 is SENT and 1 is DRAFT)
            mockMvc.perform(get("/api/v1/apply/outreach")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.stats.totalCount").value(2))
                    .andExpect(jsonPath("$.stats.sentCount").value(1));

            // 4. IDOR Isolation: User B & Extension token cannot touch User A's outreach draft
            mockMvc.perform(get("/api/v1/apply/outreach/" + draftId)
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());

            mockMvc.perform(patch("/api/v1/apply/outreach/" + draftId)
                            .header("Authorization", "Bearer " + tokenB)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateOutreachDraftRequest(
                                    null, null, null, null, "Hijack", "Hijack body"))))
                    .andExpect(status().isNotFound());

            String extTokenA = jwtTokenService.issueExtensionToken(userAId, emailA).token();
            mockMvc.perform(get("/api/v1/apply/outreach")
                            .header("Authorization", "Bearer " + extTokenA))
                    .andExpect(status().isForbidden());

            // 5. Delete works cleanly for owner
            mockMvc.perform(delete("/api/v1/apply/outreach/" + draftId)
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isNoContent());
        } finally {
            if (resumeId != null) {
                resumeRepository.deleteById(resumeId);
            }
            if (userAId != null) {
                outreachRepository.deleteByOwnerId(userAId);
                streamEventRepository.deleteByOwnerId(userAId);
                profileRepository.deleteByOwnerId(userAId);
                userRepository.deleteById(userAId);
            }
            if (userBId != null) {
                outreachRepository.deleteByOwnerId(userBId);
                userRepository.deleteById(userBId);
            }
            if (jobId != null) {
                discoveredJobRepository.deleteById(jobId);
            }
        }
    }
}
