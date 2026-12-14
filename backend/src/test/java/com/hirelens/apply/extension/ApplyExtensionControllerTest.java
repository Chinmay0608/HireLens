package com.hirelens.apply.extension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import com.hirelens.apply.draft.service.ApplicationDraftService;
import com.hirelens.apply.draft.service.ApplicationDraftService.DeliverableResumeFile;
import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionDraftListResponse;
import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionFormSchemaRequest;
import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionFormSchemaResponse;
import com.hirelens.apply.extension.service.ApplyExtensionService;
import com.hirelens.auth.service.JwtTokenService;
import com.hirelens.auth.service.JwtTokenService.IssuedExtensionToken;
import com.hirelens.auth.service.TokenRevocationService;
import com.hirelens.config.CorsConfig;
import com.hirelens.limits.service.RateLimitService;
import java.nio.charset.StandardCharsets;
import java.util.List;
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
    "hirelens.auth.jwt.secret=hirelens-ext-ctrl-test-secret-key-32bytes-minimum!",
    "hirelens.auth.jwt.issuer=hirelens-ext-ctrl-test",
    "hirelens.auth.jwt.expiration-minutes=60",
    "hirelens.limits.enabled=true",
    "hirelens.limits.rate-limit.apply-extension-call.capacity=10",
    "hirelens.limits.rate-limit.apply-extension-call.window-seconds=60"
})
class ApplyExtensionControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private TokenRevocationService tokenRevocationService;

    @Autowired
    private RateLimitService rateLimitService;

    @MockitoBean
    private ApplyExtensionService extensionService;

    @MockitoBean
    private ApplicationDraftService draftService;

    private String ownerId;
    private String draftId;
    private IssuedExtensionToken extToken;

    @BeforeEach
    void setUp() {
        rateLimitService.clearAll();
        tokenRevocationService.clearInMemory();
        ownerId = new ObjectId().toHexString();
        draftId = new ObjectId().toHexString();
        extToken = jwtTokenService.issueExtensionToken(ownerId, "ext-user@example.com");
    }

    @Test
    void scopedExtensionJwtIsAllowedOnExtensionAndResumeFileEndpointsButForbiddenElsewhere() throws Exception {
        when(extensionService.listActiveDrafts()).thenReturn(new ExtensionDraftListResponse(List.of()));
        when(extensionService.mapFormSchema(any(ExtensionFormSchemaRequest.class)))
                .thenReturn(new ExtensionFormSchemaResponse(
                        true,
                        ApplyExtensionService.CAPTCHA_BLOCK_REASON,
                        draftId,
                        1,
                        DraftWorkflowStatus.PREPARING,
                        false,
                        null,
                        null,
                        List.of(),
                        List.of(),
                        List.of()));
        byte[] pdfBytes = "%PDF-1.7 extension bound".getBytes(StandardCharsets.UTF_8);
        when(draftService.loadDeliverableResumeBytes(draftId))
                .thenReturn(new DeliverableResumeFile(pdfBytes, "application/pdf", "bound.pdf", "a".repeat(64)));

        // Allowed endpoints for aud="hirelens-extension"
        mockMvc.perform(get("/api/v1/apply/extension/drafts")
                        .header("Authorization", "Bearer " + extToken.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());

        ExtensionFormSchemaRequest captchaReq = new ExtensionFormSchemaRequest(
                draftId, 1, "https://boards.greenhouse.io/acme/jobs/1", true, List.of());
        mockMvc.perform(post("/api/v1/apply/extension/form-schema")
                        .header("Authorization", "Bearer " + extToken.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(captchaReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.blocked").value(true))
                .andExpect(jsonPath("$.blockReason").value("CAPTCHA_OR_BOT_CHALLENGE_DETECTED"));

        mockMvc.perform(get("/api/v1/apply/drafts/" + draftId + "/resume-file")
                        .header("Authorization", "Bearer " + extToken.token()))
                .andExpect(status().isOk())
                .andExpect(content().bytes(pdfBytes));

        // Forbidden endpoints: extension token CANNOT read/mutate profile, delete resumes, mint tokens, or edit draft answers
        mockMvc.perform(get("/api/v1/apply/profile")
                        .header("Authorization", "Bearer " + extToken.token()))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/apply/profile")
                        .header("Authorization", "Bearer " + extToken.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/resumes/" + new ObjectId().toHexString())
                        .header("Authorization", "Bearer " + extToken.token()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/auth/extension-token")
                        .header("Authorization", "Bearer " + extToken.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/v1/apply/drafts/" + draftId + "/answers")
                        .header("Authorization", "Bearer " + extToken.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void revokedExtensionTokenIsRejectedImmediatelyWith401() throws Exception {
        tokenRevocationService.revoke(extToken.jti(), ownerId, extToken.expiresAt());

        mockMvc.perform(get("/api/v1/apply/extension/drafts")
                        .header("Authorization", "Bearer " + extToken.token()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void corsConfigAcceptsExplicitChromeExtensionOriginAndRejectsWildcards() {
        String validExtOrigin = "chrome-extension://abcdefghijklmnopabcdefghijklmnop";
        CorsConfig corsConfig = new CorsConfig(
                "http://localhost:5173, *",
                validExtOrigin + ", chrome-extension://*, *, https://evil.example.com");

        assertThat(corsConfig.getAllowedOrigins())
                .containsExactly("http://localhost:5173", validExtOrigin);
    }
}
