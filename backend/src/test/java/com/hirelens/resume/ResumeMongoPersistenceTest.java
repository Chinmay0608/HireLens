package com.hirelens.resume;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.resume.repository.ResumeRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(properties = "hirelens.owner.default-local-id=hirelens-phase2-atlas-test-owner")
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class ResumeMongoPersistenceTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ResumeRepository resumeRepository;

    @Test
    void persistsRetrievesAndDeletesPdfAndDocxInMongoDbAtlas() throws Exception {
        String pdfId = null;
        String docxId = null;
        try {
            MockMultipartFile pdfFile = new MockMultipartFile(
                    "file", "atlas_fixture.pdf", "application/pdf", TestDocumentFixtures.createSampleResumePdf());
            MvcResult pdfResult = mockMvc.perform(multipart("/api/v1/resumes")
                            .file(pdfFile)
                            .param("seniorityProfile", "MID_LEVEL"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.documentType").value("PDF"))
                    .andReturn();
            JsonNode pdfJson = objectMapper.readTree(pdfResult.getResponse().getContentAsString());
            pdfId = pdfJson.get("id").asText();

            MockMultipartFile docxFile = new MockMultipartFile(
                    "file",
                    "atlas_fixture.docx",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    TestDocumentFixtures.createSampleResumeDocxWithTable());
            MvcResult docxResult = mockMvc.perform(multipart("/api/v1/resumes")
                            .file(docxFile)
                            .param("seniorityProfile", "SENIOR"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.documentType").value("DOCX"))
                    .andReturn();
            JsonNode docxJson = objectMapper.readTree(docxResult.getResponse().getContentAsString());
            docxId = docxJson.get("id").asText();

            // Verify persisted directly in MongoDB Atlas
            assertThat(resumeRepository.findByIdAndOwnerId(pdfId, "hirelens-phase2-atlas-test-owner")).isPresent();
            assertThat(resumeRepository.findByIdAndOwnerId(docxId, "hirelens-phase2-atlas-test-owner")).isPresent();

            // Verify list endpoint omits extractedText
            mockMvc.perform(get("/api/v1/resumes"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(2))
                    .andExpect(jsonPath("$.items[0].extractedText").doesNotExist());

            // Verify detail endpoint includes extractedText
            mockMvc.perform(get("/api/v1/resumes/" + pdfId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.extractedText").isString())
                    .andExpect(jsonPath("$.structuralAtsReport.structuralScore").isNumber());

            // Verify delete removes from MongoDB Atlas
            mockMvc.perform(delete("/api/v1/resumes/" + pdfId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.deletedResumeId").value(pdfId));
            pdfId = null;

            mockMvc.perform(delete("/api/v1/resumes/" + docxId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.deletedResumeId").value(docxId));
            docxId = null;

            mockMvc.perform(get("/api/v1/resumes"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(0));
        } finally {
            if (pdfId != null) {
                resumeRepository.deleteByIdAndOwnerId(pdfId, "hirelens-phase2-atlas-test-owner");
            }
            if (docxId != null) {
                resumeRepository.deleteByIdAndOwnerId(docxId, "hirelens-phase2-atlas-test-owner");
            }
        }
    }
}
