package com.hirelens.apply.profile;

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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.apply.profile.dto.CreateAnswerBankEntryRequest;
import com.hirelens.apply.profile.dto.EligibilityPolicyDto;
import com.hirelens.apply.profile.dto.UpsertCandidateProfileRequest;
import com.hirelens.apply.profile.model.AnswerBankEntry;
import com.hirelens.apply.profile.model.AnswerCategory;
import com.hirelens.apply.profile.model.CandidateProfile;
import com.hirelens.apply.profile.model.SensitivityLevel;
import com.hirelens.apply.profile.repository.AnswerBankEntryRepository;
import com.hirelens.apply.profile.repository.CandidateProfileRepository;
import com.hirelens.auth.model.User;
import com.hirelens.auth.service.JwtTokenService;
import com.hirelens.limits.service.RateLimitService;
import com.hirelens.resume.repository.ResumeRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "hirelens.auth.enabled=true",
    "hirelens.auth.jwt.secret=hirelens-apply-controller-test-secret-key-32bytes!",
    "hirelens.auth.jwt.issuer=hirelens-apply-test",
    "hirelens.auth.jwt.expiration-minutes=60",
    "hirelens.limits.enabled=true",
    "hirelens.limits.rate-limit.apply-profile-mutate.capacity=2",
    "hirelens.limits.rate-limit.apply-profile-mutate.window-seconds=60",
    "hirelens.limits.rate-limit.apply-answer-mutate.capacity=5",
    "hirelens.limits.rate-limit.apply-answer-mutate.window-seconds=60"
})
class ApplyProfileControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private RateLimitService rateLimitService;

    @MockitoBean
    private CandidateProfileRepository profileRepository;

    @MockitoBean
    private AnswerBankEntryRepository answerRepository;

    @MockitoBean
    private ResumeRepository resumeRepository;

    private String userAToken;
    private String userAId;

    @BeforeEach
    void setUp() {
        rateLimitService.clearAll();
        userAId = new ObjectId().toHexString();
        User userA = new User("apply-user-a@example.com", "hash", "Apply User A", Instant.now());
        userA.setId(userAId);
        userAToken = jwtTokenService.issueAccessToken(userA).token();
    }

    @Test
    void unauthenticatedRequestsAreRejectedWith401() throws Exception {
        mockMvc.perform(get("/api/v1/apply/profile"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/apply/answers"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void getProfileReturnsEmptyUninitializedDtoWhenNotCreatedYet() throws Exception {
        when(profileRepository.findByOwnerId(userAId)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/apply/profile")
                        .header("Authorization", "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.initialized").value(false))
                .andExpect(jsonPath("$.fullName").doesNotExist())
                .andExpect(jsonPath("$.eligibilityPolicy.minExperienceYears").value(0.0))
                .andExpect(jsonPath("$.eligibilityPolicy.maxExperienceYears").value(1.0))
                .andExpect(jsonPath("$.eligibilityPolicy.includeUndisclosedCompensationInReviewQueue").value(true));
    }

    @Test
    void createAnswerRejectsDuplicateQuestionKeyWith409ProblemDetail() throws Exception {
        when(answerRepository.existsByOwnerIdAndQuestionKey(userAId, "india_work_authorization"))
                .thenReturn(true);

        CreateAnswerBankEntryRequest req = new CreateAnswerBankEntryRequest(
                AnswerCategory.WORK_AUTHORIZATION,
                "India Work Authorization",
                "Are you legally authorized to work in India?",
                List.of(),
                "Yes",
                SensitivityLevel.LEGAL,
                true,
                true);

        mockMvc.perform(post("/api/v1/apply/answers")
                        .header("Authorization", "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICT"))
                .andExpect(jsonPath("$.detail").value("An answer bank entry with questionKey 'india_work_authorization' already exists."));
    }

    @Test
    void putProfileIsProtectedByApplyProfileMutateRateLimitScope() throws Exception {
        when(profileRepository.findByOwnerId(userAId)).thenReturn(Optional.empty());
        when(profileRepository.save(any(CandidateProfile.class))).thenAnswer(inv -> {
            CandidateProfile saved = inv.getArgument(0);
            saved.setId(new ObjectId().toHexString());
            return saved;
        });

        UpsertCandidateProfileRequest payload = new UpsertCandidateProfileRequest(
                "Fixture Candidate",
                "fixture@example.com",
                "+91 9000000000",
                "Bengaluru",
                "India",
                "https://linkedin.com/in/fixture",
                "https://github.com/fixture",
                null,
                null,
                "B.Tech",
                "CSE",
                "Example Institute",
                2027,
                "8.5",
                new EligibilityPolicyDto(
                        List.of("Software Engineer"),
                        List.of("Senior"),
                        List.of("Java", "Spring Boot"),
                        List.of("React"),
                        2027,
                        0.0,
                        1.0,
                        true,
                        true,
                        true,
                        List.of("Bengaluru", "Hyderabad"),
                        true,
                        10.0,
                        true));

        String json = objectMapper.writeValueAsString(payload);

        mockMvc.perform(put("/api/v1/apply/profile")
                        .header("Authorization", "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.initialized").value(true));

        mockMvc.perform(put("/api/v1/apply/profile")
                        .header("Authorization", "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk());

        // 3rd request within window hits capacity=2
        mockMvc.perform(put("/api/v1/apply/profile")
                        .header("Authorization", "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));
    }

    @Test
    void patchAndDeleteAnswerReturn404WhenNotOwned() throws Exception {
        String otherEntryId = new ObjectId().toHexString();
        when(answerRepository.findByIdAndOwnerId(eq(otherEntryId), eq(userAId)))
                .thenReturn(Optional.empty());

        mockMvc.perform(patch("/api/v1/apply/answers/" + otherEntryId)
                        .header("Authorization", "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answerValue\":\"Attempted hijack\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));

        mockMvc.perform(delete("/api/v1/apply/answers/" + otherEntryId)
                        .header("Authorization", "Bearer " + userAToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void deleteOwnedAnswerReturns204NoContent() throws Exception {
        String entryId = new ObjectId().toHexString();
        AnswerBankEntry owned = new AnswerBankEntry();
        owned.setId(entryId);
        owned.setOwnerId(userAId);
        owned.setCategory(AnswerCategory.CUSTOM);
        owned.setQuestionKey("sample_key");
        owned.setQuestionLabel("Sample Question");
        owned.setAnswerValue("Sample Answer");
        owned.setSensitivityLevel(SensitivityLevel.STANDARD);
        owned.setCreatedAt(Instant.now());
        owned.setUpdatedAt(Instant.now());

        when(answerRepository.findByIdAndOwnerId(entryId, userAId)).thenReturn(Optional.of(owned));

        mockMvc.perform(delete("/api/v1/apply/answers/" + entryId)
                        .header("Authorization", "Bearer " + userAToken))
                .andExpect(status().isNoContent());
    }
}
