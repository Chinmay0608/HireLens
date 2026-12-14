package com.hirelens.auth;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hirelens.resume.TestDocumentFixtures;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.repository.ResumeRepository;
import java.util.List;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class LocalSingleUserProfileTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ResumeRepository resumeRepository;

    @Test
    void localProfilePreservesSingleUserDevelopmentFlowWithoutJwt() throws Exception {
        when(resumeRepository.findSummariesByOwnerIdOrderByCreatedAtDesc(
                        ArgumentMatchers.eq("local-default-user"), ArgumentMatchers.any()))
                .thenReturn(List.of());
        when(resumeRepository.countByOwnerId("local-default-user")).thenReturn(0L);
        when(resumeRepository.save(ArgumentMatchers.any(Resume.class))).thenAnswer(inv -> {
            Resume r = inv.getArgument(0, Resume.class);
            r.setId(new ObjectId().toHexString());
            return r;
        });

        mockMvc.perform(get("/api/v1/auth/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authEnabled").value(false))
                .andExpect(jsonPath("$.mode").value("LOCAL_SINGLE_USER"));

        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("local-default-user"));

        mockMvc.perform(get("/api/v1/resumes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(0));

        // Verify local profile works smoothly with Bucket4j rate-limit filter active
        MockMultipartFile pdf = new MockMultipartFile(
                "file", "local_dev.pdf", "application/pdf", TestDocumentFixtures.createSampleResumePdf());
        mockMvc.perform(multipart("/api/v1/resumes").file(pdf))
                .andExpect(status().isCreated())
                .andExpect(header().exists("X-RateLimit-Remaining"));
    }
}
