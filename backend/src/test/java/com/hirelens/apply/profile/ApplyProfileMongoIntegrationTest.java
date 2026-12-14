package com.hirelens.apply.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.apply.profile.dto.CreateAnswerBankEntryRequest;
import com.hirelens.apply.profile.dto.EligibilityPolicyDto;
import com.hirelens.apply.profile.dto.ImportResumeLinksRequest;
import com.hirelens.apply.profile.dto.UpdateAnswerBankEntryRequest;
import com.hirelens.apply.profile.dto.UpsertCandidateProfileRequest;
import com.hirelens.apply.profile.model.AnswerBankEntry;
import com.hirelens.apply.profile.model.AnswerCategory;
import com.hirelens.apply.profile.model.CandidateProfile;
import com.hirelens.apply.profile.model.SensitivityLevel;
import com.hirelens.apply.profile.repository.AnswerBankEntryRepository;
import com.hirelens.apply.profile.repository.CandidateProfileRepository;
import com.hirelens.auth.dto.RegisterRequest;
import com.hirelens.auth.repository.UserRepository;
import com.hirelens.config.MongoIndexInitializer;
import com.hirelens.resume.model.ExtractedLink;
import com.hirelens.resume.model.ExtractedLink.LinkSource;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.model.StructuralAtsReport;
import com.hirelens.resume.repository.ResumeRepository;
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
    "hirelens.auth.jwt.secret=hirelens-apply-mongo-test-secret-key-32bytes-min!",
    "hirelens.auth.jwt.issuer=hirelens-apply-mongo-test",
    "hirelens.auth.jwt.expiration-minutes=60"
})
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class ApplyProfileMongoIntegrationTest {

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
    private CandidateProfileRepository profileRepository;

    @Autowired
    private AnswerBankEntryRepository answerRepository;

    @Autowired
    private ResumeRepository resumeRepository;

    @Test
    void verifiesProfileCrudAnswerBankCrudDuplicateConflictCrossUserIsolationAndIndexes() throws Exception {
        mongoIndexInitializer.ensureIndexes();

        List<String> profileIndexNames = mongoTemplate.indexOps(CandidateProfile.class).getIndexInfo().stream()
                .map(IndexInfo::getName)
                .toList();
        assertThat(profileIndexNames).contains("idx_candidate_profiles_owner_unique");

        List<String> answerIndexNames = mongoTemplate.indexOps(AnswerBankEntry.class).getIndexInfo().stream()
                .map(IndexInfo::getName)
                .toList();
        assertThat(answerIndexNames).contains(
                "idx_answer_bank_owner_category_key",
                "idx_answer_bank_owner_key_unique",
                "idx_answer_bank_owner_updated");

        String tag = UUID.randomUUID().toString().substring(0, 8);
        String emailA = "apply-mongo-a-" + tag + "@hirelens-test.local";
        String emailB = "apply-mongo-b-" + tag + "@hirelens-test.local";
        String userAId = null;
        String userBId = null;
        String userAResumeId = null;

        try {
            // Register User A & User B
            MvcResult regA = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RegisterRequest(emailA, "ApplyPass!2026", "User A"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regAJson = objectMapper.readTree(regA.getResponse().getContentAsString());
            String tokenA = regAJson.get("accessToken").asText();
            userAId = regAJson.get("user").get("id").asText();

            MvcResult regB = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RegisterRequest(emailB, "ApplyPass!2026", "User B"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regBJson = objectMapper.readTree(regB.getResponse().getContentAsString());
            String tokenB = regBJson.get("accessToken").asText();
            userBId = regBJson.get("user").get("id").asText();

            // 1. Uninitialized GET returns 200 with initialized=false
            mockMvc.perform(get("/api/v1/apply/profile")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.initialized").value(false));

            // 2. User A upserts profile + eligibility policy
            UpsertCandidateProfileRequest profileReq = new UpsertCandidateProfileRequest(
                    "Candidate Alpha",
                    "alpha@example.com",
                    "+91 9876543210",
                    "Jaipur",
                    "India",
                    "https://linkedin.com/in/candidate-alpha",
                    null,
                    null,
                    null,
                    "B.Tech",
                    "Information Technology",
                    "Example Engineering College",
                    2027,
                    "8.8",
                    new EligibilityPolicyDto(
                            List.of("Software Engineer", "Java Backend Developer", "Full Stack Developer"),
                            List.of("Senior", "Staff"),
                            List.of("Java", "Spring Boot", "REST", "SQL", "MongoDB", "Kafka", "Docker", "React", "Node.js"),
                            List.of("Redis"),
                            2027,
                            0.0,
                            1.0,
                            true,
                            true,
                            true,
                            List.of("Bengaluru", "Hyderabad", "Pune"),
                            true,
                            10.0,
                            true));

            mockMvc.perform(put("/api/v1/apply/profile")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(profileReq)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.initialized").value(true))
                    .andExpect(jsonPath("$.fullName").value("Candidate Alpha"))
                    .andExpect(jsonPath("$.eligibilityPolicy.minTargetCompensationInrLpa").value(10.0))
                    .andExpect(jsonPath("$.eligibilityPolicy.targetGraduationYear").value(2027));

            // 3. Cross-user isolation: User B still sees uninitialized profile, never User A's
            mockMvc.perform(get("/api/v1/apply/profile")
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.initialized").value(false))
                    .andExpect(jsonPath("$.fullName").doesNotExist());

            // 4. Resume link import for User A works and blocks User B with 404
            StructuralAtsReport atsReport = new StructuralAtsReport(
                    91, 1, 420,
                    List.of("EDUCATION", "SKILLS"),
                    List.of(), List.of(),
                    true, true, List.of(), false, List.of(), "ENTRY_LEVEL", "d",
                    List.of(), List.of(), List.of(),
                    List.of(
                            new ExtractedLink("https://linkedin.com/in/resume-linkedin", "LinkedIn", LinkSource.PDF_ANNOTATION, 1, null),
                            new ExtractedLink("https://github.com/candidate-alpha", "GitHub", LinkSource.PDF_ANNOTATION, 1, null),
                            new ExtractedLink("https://leetcode.com/u/candidate-alpha", "LeetCode", LinkSource.PDF_ANNOTATION, 1, null)));
            Resume resumeA = new Resume(userAId, "alpha.pdf", "application/pdf", "PDF", 2048L, "hash-" + tag, "resume text", atsReport);
            resumeA.setCreatedAt(Instant.now());
            userAResumeId = resumeRepository.save(resumeA).getId();

            mockMvc.perform(post("/api/v1/apply/profile/import-resume-links")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ImportResumeLinksRequest(userAResumeId))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.extracted.githubUrl").value("https://github.com/candidate-alpha"))
                    .andExpect(jsonPath("$.extracted.leetcodeUrl").value("https://leetcode.com/u/candidate-alpha"))
                    // Existing linkedinUrl preserved in merged
                    .andExpect(jsonPath("$.merged.linkedinUrl").value("https://linkedin.com/in/candidate-alpha"))
                    .andExpect(jsonPath("$.merged.githubUrl").value("https://github.com/candidate-alpha"));

            mockMvc.perform(post("/api/v1/apply/profile/import-resume-links")
                            .header("Authorization", "Bearer " + tokenB)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ImportResumeLinksRequest(userAResumeId))))
                    .andExpect(status().isNotFound());

            // 5. Answer Bank CRUD + sensitivity rule + duplicate 409 conflict
            CreateAnswerBankEntryRequest answerReq = new CreateAnswerBankEntryRequest(
                    AnswerCategory.WORK_AUTHORIZATION,
                    "india_work_auth",
                    "Are you legally authorized to work in India?",
                    List.of("Eligible to work in India?"),
                    "Yes, legally authorized to work in India without sponsorship.",
                    SensitivityLevel.LEGAL,
                    false,
                    true);

            MvcResult createdAnswer = mockMvc.perform(post("/api/v1/apply/answers")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(answerReq)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.questionKey").value("india_work_auth"))
                    .andExpect(jsonPath("$.requiresConfirmationPerApplication").value(true))
                    .andReturn();
            String answerAId = objectMapper.readTree(createdAnswer.getResponse().getContentAsString()).get("id").asText();

            // Duplicate questionKey for User A returns 409 Conflict
            mockMvc.perform(post("/api/v1/apply/answers")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(answerReq)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("CONFLICT"));

            // Same questionKey for User B is allowed (owner-isolated)
            mockMvc.perform(post("/api/v1/apply/answers")
                            .header("Authorization", "Bearer " + tokenB)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(answerReq)))
                    .andExpect(status().isCreated());

            // User A lists with filters
            mockMvc.perform(get("/api/v1/apply/answers?category=WORK_AUTHORIZATION&sensitivityLevel=LEGAL")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.items[0].id").value(answerAId));

            // User B cannot update or delete User A's answer entry
            mockMvc.perform(patch("/api/v1/apply/answers/" + answerAId)
                            .header("Authorization", "Bearer " + tokenB)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateAnswerBankEntryRequest(
                                    null, null, null, null, "Tampered", null, null, null))))
                    .andExpect(status().isNotFound());

            mockMvc.perform(delete("/api/v1/apply/answers/" + answerAId)
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());

            // User A updates & deletes own answer cleanly
            mockMvc.perform(patch("/api/v1/apply/answers/" + answerAId)
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateAnswerBankEntryRequest(
                                    null, null, null, null, "Updated verified answer.", null, false, true))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.answerValue").value("Updated verified answer."))
                    .andExpect(jsonPath("$.requiresConfirmationPerApplication").value(true));

            mockMvc.perform(delete("/api/v1/apply/answers/" + answerAId)
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isNoContent());

            mockMvc.perform(get("/api/v1/apply/answers")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(0));
        } finally {
            if (userAId != null) {
                profileRepository.deleteByOwnerId(userAId);
                answerRepository.deleteByOwnerId(userAId);
                if (userAResumeId != null) {
                    resumeRepository.deleteByIdAndOwnerId(userAResumeId, userAId);
                }
                userRepository.deleteById(userAId);
            }
            if (userBId != null) {
                profileRepository.deleteByOwnerId(userBId);
                answerRepository.deleteByOwnerId(userBId);
                userRepository.deleteById(userBId);
            }
        }
    }
}
