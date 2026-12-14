package com.hirelens.fixer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.agent.fixer.FixerChangeType;
import com.hirelens.agent.fixer.ResumeFixerPlan;
import com.hirelens.agent.fixer.ResumeFixerPlan.GeneratedSuggestion;
import com.hirelens.agent.fixer.ResumeFixerPlan.MissingSkillGuidance;
import com.hirelens.ai.AiExecutionMetadata;
import com.hirelens.ai.AiGateway;
import com.hirelens.ai.AiRequest;
import com.hirelens.ai.AiResponse;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.repository.AnalysisRepository;
import com.hirelens.fixer.dto.CreateFixerSessionRequest;
import com.hirelens.fixer.dto.UpdateSuggestionRequest;
import com.hirelens.fixer.repository.ResumeFixerSessionRepository;
import com.hirelens.resume.TestDocumentFixtures;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.repository.ResumeRepository;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(properties = "hirelens.owner.default-local-id=hirelens-phase6-atlas-test-owner")
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class ResumeFixerMongoPersistenceTest {

    private static final String TEST_OWNER = "hirelens-phase6-atlas-test-owner";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ResumeRepository resumeRepository;

    @Autowired
    private AnalysisRepository analysisRepository;

    @Autowired
    private ResumeFixerSessionRepository sessionRepository;

    @Autowired
    private MongoTemplate mongoTemplate;

    @MockitoBean
    private AiGateway aiGateway;

    @Test
    void persistsFixerSessionApprovalsAndExportsToMongoWhilePreservingOriginalResume() throws Exception {
        String resumeId = null;
        String analysisId = null;
        String sessionId = null;
        try {
            TestFixture fixture = createResumeAnalysisAndFixerSession("phase6_atlas.pdf");
            resumeId = fixture.resumeId();
            analysisId = fixture.analysisId();
            sessionId = fixture.sessionId();
            String originalExtractedText = fixture.originalExtractedText();

            // Approve sug-1 via manual edit + approve (fits within original 1-line width); leave sug-2 PENDING
            mockMvc.perform(patch("/api/v1/fixer/sessions/" + sessionId + "/suggestions/sug-1")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateSuggestionRequest(
                                    "Architected distributed REST APIs with Java 21, Spring Boot, and MongoDB",
                                    true))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.progress.approved").value(1))
                    .andExpect(jsonPath("$.progress.pending").value(1));

            // Preview applies only sug-1
            MvcResult previewRes = mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId + "/preview"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.appliedSuggestionCount").value(1))
                    .andExpect(jsonPath("$.exportMode").value("PRESERVE_ORIGINAL_DESIGN"))
                    .andReturn();
            String previewText = objectMapper.readTree(previewRes.getResponse().getContentAsString())
                    .get("previewText").asText();
            assertThat(previewText).contains("Architected distributed REST APIs");
            assertThat(previewText).doesNotContain("UNAPPROVED_SHOULD_NOT_EXPORT");

            // Export PDF in default Mode A (Preserve Original Design) and DOCX in explicit Mode B (ATS-Friendly Template)
            MvcResult pdfRes = mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId + "/export/pdf"))
                    .andExpect(status().isOk())
                    .andReturn();
            assertThat(new String(pdfRes.getResponse().getContentAsByteArray(), 0, 5, StandardCharsets.US_ASCII))
                    .isEqualTo("%PDF-");

            MvcResult docxRes = mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId + "/export/docx")
                            .param("mode", "ATS_FRIENDLY_TEMPLATE"))
                    .andExpect(status().isOk())
                    .andReturn();
            assertThat(docxRes.getResponse().getContentAsByteArray()[0]).isEqualTo((byte) 'P');

            // Verify original Resume document in MongoDB is 100% unchanged!
            Resume reloadedResume = resumeRepository.findByIdAndOwnerId(resumeId, TEST_OWNER).orElseThrow();
            assertThat(reloadedResume.getExtractedText()).isEqualTo(originalExtractedText);
        } finally {
            cleanup(sessionId, analysisId, resumeId);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void nonCascadeDeleteScrubsFixerSessionAndRevisionsInvalidatesAndBlocksAllMutationsWith409() throws Exception {
        String resumeId = null;
        String analysisId = null;
        String sessionId = null;
        try {
            TestFixture fixture = createResumeAnalysisAndFixerSession("phase6_scrub.pdf");
            resumeId = fixture.resumeId();
            analysisId = fixture.analysisId();
            sessionId = fixture.sessionId();

            // Perform manual edit + approve so revisionHistory contains GENERATED, EDITED, APPROVED text payloads
            mockMvc.perform(patch("/api/v1/fixer/sessions/" + sessionId + "/suggestions/sug-1")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateSuggestionRequest(
                                    "Manual sensitive edit referencing Alex Mercer REST APIs", true))))
                    .andExpect(status().isOk());

            // Delete resume with cascade=false (default Option B)
            mockMvc.perform(delete("/api/v1/resumes/" + resumeId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.deletionMode").value("PRESERVE_ANALYSES"))
                    .andExpect(jsonPath("$.affectedAnalysesCount").value(1))
                    .andExpect(jsonPath("$.affectedFixerSessionsCount").value(1));
            resumeId = null;

            // Inspect RAW MongoDB BSON document to prove ALL resume-derived text and revision payloads are scrubbed
            Document rawSession = mongoTemplate.findOne(
                    Query.query(Criteria.where("_id").is(new ObjectId(sessionId))),
                    Document.class,
                    "resume_fixer_sessions");
            assertThat(rawSession).isNotNull();
            assertThat(rawSession.getString("sessionStatus")).isEqualTo("INVALIDATED");
            assertThat(rawSession.getBoolean("resumeDeleted")).isTrue();
            assertThat(rawSession.get("invalidatedAt")).isNotNull();
            assertThat(rawSession.containsKey("originalResumeText")).isFalse();
            assertThat(rawSession.containsKey("optimizationSummary")).isFalse();
            assertThat(rawSession.containsKey("detectedSections")).isFalse();
            // Minimal metadata preserved
            assertThat(rawSession.getString("originalFileName")).isEqualTo("phase6_scrub.pdf");
            assertThat(rawSession.getString("jobTitle")).isEqualTo("Senior Java Backend Engineer");

            List<Document> rawSuggestions = rawSession.getList("suggestions", Document.class);
            assertThat(rawSuggestions).hasSize(2);
            for (Document sug : rawSuggestions) {
                assertThat(sug.containsKey("originalText")).isFalse();
                assertThat(sug.containsKey("proposedText")).isFalse();
                assertThat(sug.containsKey("activeText")).isFalse();
                assertThat(sug.containsKey("supportingEvidence")).isFalse();
                assertThat(sug.containsKey("reason")).isFalse();
                List<Document> revisions = sug.getList("revisionHistory", Document.class);
                assertThat(revisions).isNotEmpty();
                for (Document rev : revisions) {
                    assertThat(rev.get("version")).isNotNull();
                    assertThat(rev.get("action")).isNotNull();
                    assertThat(rev.get("timestamp")).isNotNull();
                    assertThat(rev.containsKey("previousText")).isFalse();
                    assertThat(rev.containsKey("updatedText")).isFalse();
                }
            }
            // Confirm raw JSON serialization of session contains zero resume PII
            String rawJson = rawSession.toJson();
            assertThat(rawJson).doesNotContain("Alex Mercer");
            assertThat(rawJson).doesNotContain("alex.mercer");
            assertThat(rawJson).doesNotContain("Designed distributed REST APIs");
            assertThat(rawJson).doesNotContain("Manual sensitive edit");

            // GET session still returns minimal INVALIDATED metadata
            mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.sessionStatus").value("INVALIDATED"))
                    .andExpect(jsonPath("$.resumeDeleted").value(true));

            // All mutating, preview, and export endpoints MUST return HTTP 409 CONFLICT
            mockMvc.perform(post("/api/v1/fixer/sessions/" + sessionId + "/suggestions/sug-2/approve"))
                    .andExpect(status().isConflict());
            mockMvc.perform(post("/api/v1/fixer/sessions/" + sessionId + "/suggestions/sug-2/reject"))
                    .andExpect(status().isConflict());
            mockMvc.perform(patch("/api/v1/fixer/sessions/" + sessionId + "/suggestions/sug-2")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateSuggestionRequest("Blocked edit", false))))
                    .andExpect(status().isConflict());
            mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId + "/preview"))
                    .andExpect(status().isConflict());
            mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId + "/export/pdf"))
                    .andExpect(status().isConflict());
            mockMvc.perform(get("/api/v1/fixer/sessions/" + sessionId + "/export/docx"))
                    .andExpect(status().isConflict());

            // Preserved analysis remains intact with resumeDeleted=true
            Analysis preserved = analysisRepository.findByIdAndOwnerId(analysisId, TEST_OWNER).orElseThrow();
            assertThat(preserved.isResumeDeleted()).isTrue();

            // Repeated delete returns 404 safely without error or altering scrubbed state
            mockMvc.perform(delete("/api/v1/resumes/" + fixture.resumeId()))
                    .andExpect(status().isNotFound());
        } finally {
            cleanup(sessionId, analysisId, resumeId);
        }
    }

    @Test
    void cascadeDeleteHardDeletesFixerSessionsAnalysesAndRevisionsFromMongo() throws Exception {
        String resumeId = null;
        String analysisId = null;
        String sessionId = null;
        try {
            TestFixture fixture = createResumeAnalysisAndFixerSession("phase6_cascade.pdf");
            resumeId = fixture.resumeId();
            analysisId = fixture.analysisId();
            sessionId = fixture.sessionId();

            mockMvc.perform(post("/api/v1/fixer/sessions/" + sessionId + "/suggestions/sug-1/approve"))
                    .andExpect(status().isOk());

            mockMvc.perform(delete("/api/v1/resumes/" + resumeId).param("cascade", "true"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.deletionMode").value("CASCADE"))
                    .andExpect(jsonPath("$.affectedAnalysesCount").value(1))
                    .andExpect(jsonPath("$.affectedFixerSessionsCount").value(1));
            resumeId = null;

            assertThat(sessionRepository.findByIdAndOwnerId(sessionId, TEST_OWNER)).isEmpty();
            assertThat(analysisRepository.findByIdAndOwnerId(analysisId, TEST_OWNER)).isEmpty();
            assertThat(mongoTemplate.findOne(
                    Query.query(Criteria.where("_id").is(new ObjectId(sessionId))),
                    Document.class,
                    "resume_fixer_sessions")).isNull();
            sessionId = null;
            analysisId = null;

            // Repeated cascade delete returns 404 safely
            mockMvc.perform(delete("/api/v1/resumes/" + fixture.resumeId()).param("cascade", "true"))
                    .andExpect(status().isNotFound());
        } finally {
            cleanup(sessionId, analysisId, resumeId);
        }
    }

    private record TestFixture(String resumeId, String analysisId, String sessionId, String originalExtractedText) {
    }

    private TestFixture createResumeAnalysisAndFixerSession(String fileName) throws Exception {
        MockMultipartFile pdf = new MockMultipartFile(
                "file", fileName, "application/pdf", TestDocumentFixtures.createSampleResumePdf());
        MvcResult uploadResult = mockMvc.perform(multipart("/api/v1/resumes").file(pdf))
                .andExpect(status().isCreated())
                .andReturn();
        String resumeId = objectMapper.readTree(uploadResult.getResponse().getContentAsString()).get("id").asText();
        Resume originalResume = resumeRepository.findByIdAndOwnerId(resumeId, TEST_OWNER).orElseThrow();

        Analysis analysis = new Analysis();
        analysis.setOwnerId(TEST_OWNER);
        analysis.setResumeId(resumeId);
        analysis.setResumeFileName(fileName);
        analysis.setJobTitle("Senior Java Backend Engineer");
        analysis.setJobDescription("Hiring Senior Java 21 and Spring Boot Backend Engineer with MongoDB.");
        analysis.setAnalysisStatus(AnalysisStatus.COMPLETED);
        analysis.setCreatedAt(Instant.now());
        analysis.setCompletedAt(Instant.now());
        String analysisId = analysisRepository.save(analysis).getId();

        AiExecutionMetadata meta = new AiExecutionMetadata(
                "google-gemini", "gemini-3.1-flash-lite", "v1", 650L, 420, 210, 630, 1, "SUCCESS");
        ResumeFixerPlan plan = new ResumeFixerPlan(
                "Tightened backend API bullet while preserving grounded facts.",
                List.of(
                        new GeneratedSuggestion(
                                "EXPERIENCE",
                                "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB",
                                "Architected distributed REST APIs with Java 21, Spring Boot, and MongoDB",
                                "Stronger leadership verb preserving original facts.",
                                "Java 21 and Spring Boot microservices",
                                "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB",
                                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                                91,
                                true,
                                false),
                        new GeneratedSuggestion(
                                "SKILLS",
                                "Java 21",
                                "UNAPPROVED_SHOULD_NOT_EXPORT",
                                "Keyword formatting",
                                "Java 21",
                                "Java 21",
                                FixerChangeType.SKILLS_ORGANIZATION,
                                80,
                                true,
                                false)),
                List.of(new MissingSkillGuidance(
                        "Apache Kafka", "Preferred event streaming",
                        "Add only if genuinely used in production.", "Requires candidate confirmation.")));
        when(aiGateway.executeStructured(any(AiRequest.class), eq(ResumeFixerPlan.class)))
                .thenReturn(new AiResponse<>(plan, meta));

        MvcResult createRes = mockMvc.perform(post("/api/v1/fixer/sessions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateFixerSessionRequest(analysisId))))
                .andExpect(status().isCreated())
                .andReturn();
        String sessionId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("id").asText();
        return new TestFixture(resumeId, analysisId, sessionId, originalResume.getExtractedText());
    }

    private void cleanup(String sessionId, String analysisId, String resumeId) {
        if (sessionId != null) {
            sessionRepository.deleteById(sessionId);
        }
        if (analysisId != null) {
            analysisRepository.deleteById(analysisId);
        }
        if (resumeId != null) {
            resumeRepository.deleteByIdAndOwnerId(resumeId, TEST_OWNER);
        }
    }
}
