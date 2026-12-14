package com.hirelens.apply.draft;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.apply.draft.dto.ApplicationDraftListResponse;
import com.hirelens.apply.draft.dto.ApplicationDraftResponse;
import com.hirelens.apply.draft.dto.CreateApplicationDraftRequest;
import com.hirelens.apply.draft.dto.ResumeArtifactSnapshotDto;
import com.hirelens.apply.draft.dto.UpdateDraftResumeRequest;
import com.hirelens.apply.draft.model.DraftResumeSourceType;
import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import com.hirelens.apply.draft.service.ApplicationDraftService;
import com.hirelens.apply.draft.service.ApplicationDraftService.DeliverableResumeFile;
import com.hirelens.apply.draft.service.ApplicationQuestionService;
import com.hirelens.apply.draft.service.GroundedAnswerDrafter;
import com.hirelens.auth.model.User;
import com.hirelens.auth.service.JwtTokenService;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.HashUtils;
import com.hirelens.limits.service.RateLimitService;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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
    "hirelens.auth.jwt.secret=hirelens-apply-draft-ctrl-test-secret-32bytes-min!",
    "hirelens.auth.jwt.issuer=hirelens-apply-draft-test",
    "hirelens.auth.jwt.expiration-minutes=60",
    "hirelens.limits.enabled=true",
    "hirelens.limits.rate-limit.apply-draft-mutate.capacity=2",
    "hirelens.limits.rate-limit.apply-draft-mutate.window-seconds=60",
    "hirelens.limits.rate-limit.apply-ai-draft.capacity=1",
    "hirelens.limits.rate-limit.apply-ai-draft.window-seconds=60"
})
class ApplyDraftControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private RateLimitService rateLimitService;

    @MockitoBean
    private ApplicationDraftService draftService;

    @MockitoBean
    private ApplicationQuestionService questionService;

    @MockitoBean
    private GroundedAnswerDrafter groundedAnswerDrafter;

    private String userAToken;
    private String jobId;
    private String resumeId;
    private String draftId;

    @BeforeEach
    void setUp() {
        rateLimitService.clearAll();
        String userAId = new ObjectId().toHexString();
        jobId = new ObjectId().toHexString();
        resumeId = new ObjectId().toHexString();
        draftId = new ObjectId().toHexString();
        User userA = new User("draft-user-a@example.com", "hash", "Draft User A", Instant.now());
        userA.setId(userAId);
        userAToken = jwtTokenService.issueAccessToken(userA).token();
    }

    @Test
    void unauthenticatedRequestsAreRejectedWith401() throws Exception {
        mockMvc.perform(get("/api/v1/apply/drafts"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/apply/drafts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/apply/drafts/" + draftId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/v1/apply/drafts/" + draftId + "/resume")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/apply/drafts/" + draftId + "/resume-file"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/apply/drafts/" + draftId + "/questions/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/apply/drafts/" + draftId + "/questions/draft-ai")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(patch("/api/v1/apply/drafts/" + draftId + "/answers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void createDraftReturns201AndDuplicateConflictReturns409WithExistingDraftId() throws Exception {
        ApplicationDraftResponse created = sampleDraft(draftId, 1, DraftWorkflowStatus.PREPARING);
        when(draftService.createDraft(jobId, resumeId, null, DraftResumeSourceType.ORIGINAL_IMMUTABLE))
                .thenReturn(created)
                .thenThrow(new HireLensException(
                        ErrorCode.CONFLICT,
                        "An application draft already exists for this job posting.",
                        Map.of("draftId", draftId, "existingDraftId", draftId)));

        CreateApplicationDraftRequest req = new CreateApplicationDraftRequest(
                jobId, resumeId, null, DraftResumeSourceType.ORIGINAL_IMMUTABLE);

        mockMvc.perform(post("/api/v1/apply/drafts")
                        .header("Authorization", "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(draftId))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.resumeSnapshot.sourceType").value("ORIGINAL_IMMUTABLE"));

        mockMvc.perform(post("/api/v1/apply/drafts")
                        .header("Authorization", "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICT"))
                .andExpect(jsonPath("$.draftId").value(draftId))
                .andExpect(jsonPath("$.existingDraftId").value(draftId));
    }

    @Test
    void listGetDownloadAndRateLimitedResumeSwapWorkAsExpected() throws Exception {
        ApplicationDraftResponse v1 = sampleDraft(draftId, 1, DraftWorkflowStatus.PREPARING);
        ApplicationDraftResponse v2 = sampleDraft(draftId, 2, DraftWorkflowStatus.READY_FOR_REVIEW);
        byte[] pdfBytes = "%PDF-1.7 bound artifact bytes".getBytes(StandardCharsets.UTF_8);
        String sha = HashUtils.sha256Hex(pdfBytes);

        when(draftService.listDrafts(null, 0, 20))
                .thenReturn(new ApplicationDraftListResponse(List.of(v1), 1, 0, 20, false));
        when(draftService.getDraft(draftId)).thenReturn(v1);
        when(draftService.loadDeliverableResumeBytes(draftId))
                .thenReturn(new DeliverableResumeFile(pdfBytes, "application/pdf", "candidate_resume.pdf", sha));
        when(draftService.updateDraftResume(eq(draftId), eq(resumeId), any(), eq(DraftResumeSourceType.ORIGINAL_IMMUTABLE)))
                .thenReturn(v2);

        mockMvc.perform(get("/api/v1/apply/drafts")
                        .header("Authorization", "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.totalCount").value(1));

        mockMvc.perform(get("/api/v1/apply/drafts/" + draftId)
                        .header("Authorization", "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(draftId));

        mockMvc.perform(get("/api/v1/apply/drafts/" + draftId + "/resume-file")
                        .header("Authorization", "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"candidate_resume.pdf\""))
                .andExpect(header().string("X-Artifact-Sha256", sha))
                .andExpect(content().bytes(pdfBytes));

        String swapBody = objectMapper.writeValueAsString(
                new UpdateDraftResumeRequest(resumeId, null, DraftResumeSourceType.ORIGINAL_IMMUTABLE));

        // 1st + 2nd mutations succeed (capacity=2)
        mockMvc.perform(patch("/api/v1/apply/drafts/" + draftId + "/resume")
                        .header("Authorization", "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(swapBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2));

        mockMvc.perform(patch("/api/v1/apply/drafts/" + draftId + "/resume")
                        .header("Authorization", "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(swapBody))
                .andExpect(status().isOk());

        // 3rd mutation within window hits APPLY_DRAFT_MUTATE rate limit -> 429
        mockMvc.perform(patch("/api/v1/apply/drafts/" + draftId + "/resume")
                        .header("Authorization", "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(swapBody))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.scope").value("APPLY_DRAFT_MUTATE"));

        // AI drafting endpoint is protected by dedicated APPLY_AI_DRAFT scope (capacity=1)
        when(groundedAnswerDrafter.draftOpenEndedAnswers(eq(draftId), any())).thenReturn(v2);
        mockMvc.perform(post("/api/v1/apply/drafts/" + draftId + "/questions/draft-ai")
                        .header("Authorization", "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/apply/drafts/" + draftId + "/questions/draft-ai")
                        .header("Authorization", "Bearer " + userAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.scope").value("APPLY_AI_DRAFT"));
    }

    private ApplicationDraftResponse sampleDraft(
            String id, int version, DraftWorkflowStatus status) {
        Instant now = Instant.now();
        return new ApplicationDraftResponse(
                id,
                jobId,
                "fp-sample-001",
                "Stripe",
                "Software Engineer",
                "https://boards.greenhouse.io/stripe/jobs/1",
                status,
                version,
                "a".repeat(64),
                new ResumeArtifactSnapshotDto(
                        resumeId,
                        null,
                        DraftResumeSourceType.ORIGINAL_IMMUTABLE,
                        "candidate_resume.pdf",
                        "application/pdf",
                        "b".repeat(64),
                        92,
                        5,
                        true,
                        List.of(),
                        now),
                List.of(),
                List.of(),
                null,
                null,
                null,
                null,
                null,
                now,
                now);
    }
}
