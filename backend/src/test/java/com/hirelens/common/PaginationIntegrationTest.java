package com.hirelens.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.repository.AnalysisRepository;
import com.hirelens.auth.dto.RegisterRequest;
import com.hirelens.auth.model.User;
import com.hirelens.auth.repository.UserRepository;
import com.hirelens.fixer.model.FixerSessionStatus;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.repository.ResumeFixerSessionRepository;
import com.hirelens.limits.service.RateLimitService;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.repository.ResumeRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "hirelens.auth.enabled=true",
    "hirelens.auth.jwt.secret=hirelens-pagination-test-jwt-secret-key-32bytes!!",
    "hirelens.auth.jwt.issuer=hirelens-pagination-test",
    "hirelens.limits.enabled=false",
    "hirelens.orchestration.stale-reaper.scheduling-enabled=false"
})
class PaginationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RateLimitService rateLimitService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private ResumeRepository resumeRepository;

    @MockitoBean
    private AnalysisRepository analysisRepository;

    @MockitoBean
    private ResumeFixerSessionRepository fixerSessionRepository;

    private final Map<String, User> usersById = new ConcurrentHashMap<>();
    private final Map<String, User> usersByEmail = new ConcurrentHashMap<>();
    private final List<Resume> resumes = new ArrayList<>();
    private final List<Analysis> analyses = new ArrayList<>();
    private final List<ResumeFixerSession> sessions = new ArrayList<>();

    @BeforeEach
    void setUp() {
        rateLimitService.clearAll();
        usersById.clear();
        usersByEmail.clear();
        resumes.clear();
        analyses.clear();
        sessions.clear();

        when(userRepository.existsByEmail(anyString()))
                .thenAnswer(inv -> usersByEmail.containsKey(inv.getArgument(0, String.class)));
        when(userRepository.findByEmail(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(usersByEmail.get(inv.getArgument(0, String.class))));
        when(userRepository.findById(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(usersById.get(inv.getArgument(0, String.class))));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0, User.class);
            if (u.getId() == null) u.setId(new ObjectId().toHexString());
            usersById.put(u.getId(), u);
            usersByEmail.put(u.getEmail(), u);
            return u;
        });

        when(resumeRepository.findSummariesByOwnerIdOrderByCreatedAtDesc(anyString(), any(Pageable.class)))
                .thenAnswer(inv -> {
                    String owner = inv.getArgument(0, String.class);
                    Pageable p = inv.getArgument(1, Pageable.class);
                    return slice(
                            resumes.stream()
                                    .filter(r -> owner.equals(r.getOwnerId()))
                                    .sorted(Comparator.comparing(Resume::getCreatedAt).reversed())
                                    .toList(),
                            p);
                });
        when(resumeRepository.countByOwnerId(anyString())).thenAnswer(inv -> {
            String owner = inv.getArgument(0, String.class);
            return resumes.stream().filter(r -> owner.equals(r.getOwnerId())).count();
        });

        when(analysisRepository.findSummariesByOwnerIdOrderByCreatedAtDesc(anyString(), any(Pageable.class)))
                .thenAnswer(inv -> {
                    String owner = inv.getArgument(0, String.class);
                    Pageable p = inv.getArgument(1, Pageable.class);
                    return slice(
                            analyses.stream()
                                    .filter(a -> owner.equals(a.getOwnerId()))
                                    .sorted(Comparator.comparing(Analysis::getCreatedAt).reversed())
                                    .toList(),
                            p);
                });
        when(analysisRepository.countByOwnerId(anyString())).thenAnswer(inv -> {
            String owner = inv.getArgument(0, String.class);
            return analyses.stream().filter(a -> owner.equals(a.getOwnerId())).count();
        });

        when(fixerSessionRepository.findByOwnerIdOrderByCreatedAtDesc(anyString(), any(Pageable.class)))
                .thenAnswer(inv -> {
                    String owner = inv.getArgument(0, String.class);
                    Pageable p = inv.getArgument(1, Pageable.class);
                    return slice(
                            sessions.stream()
                                    .filter(s -> owner.equals(s.getOwnerId()))
                                    .sorted(Comparator.comparing(ResumeFixerSession::getCreatedAt).reversed())
                                    .toList(),
                            p);
                });
        when(fixerSessionRepository.countByOwnerId(anyString())).thenAnswer(inv -> {
            String owner = inv.getArgument(0, String.class);
            return sessions.stream().filter(s -> owner.equals(s.getOwnerId())).count();
        });
    }

    @Test
    void paginatesAllThreeEndpointsWithDefaultsClampingOwnerIsolationAndNegativePageValidation() throws Exception {
        UserSession userA = register("page-a@example.com");
        UserSession userB = register("page-b@example.com");

        Instant base = Instant.parse("2026-12-03T10:00:00Z");
        // Seed 5 resumes, 5 analyses, 5 fixer sessions for User A, and 2 for User B
        for (int i = 1; i <= 5; i++) {
            Resume r = new Resume(userA.id(), "a_resume_" + i + ".pdf", "application/pdf", "PDF", 1000L, "h" + i, "txt", null);
            r.setId(new ObjectId().toHexString());
            r.setCreatedAt(base.plusSeconds(i * 10L));
            resumes.add(r);

            Analysis a = new Analysis();
            a.setId(new ObjectId().toHexString());
            a.setOwnerId(userA.id());
            a.setResumeId(r.getId());
            a.setJobTitle("Role A-" + i);
            a.setAnalysisStatus(AnalysisStatus.COMPLETED);
            a.setCreatedAt(base.plusSeconds(i * 10L));
            analyses.add(a);

            ResumeFixerSession s = new ResumeFixerSession();
            s.setId(new ObjectId().toHexString());
            s.setOwnerId(userA.id());
            s.setAnalysisId(a.getId());
            s.setResumeId(r.getId());
            s.setJobTitle("Fixer A-" + i);
            s.setSessionStatus(FixerSessionStatus.ACTIVE);
            s.setCreatedAt(base.plusSeconds(i * 10L));
            s.setUpdatedAt(base.plusSeconds(i * 10L));
            sessions.add(s);
        }
        for (int i = 1; i <= 2; i++) {
            Resume r = new Resume(userB.id(), "b_resume_" + i + ".pdf", "application/pdf", "PDF", 1000L, "bh" + i, "txt", null);
            r.setId(new ObjectId().toHexString());
            r.setCreatedAt(base.plusSeconds(100L + i * 10L));
            resumes.add(r);

            Analysis a = new Analysis();
            a.setId(new ObjectId().toHexString());
            a.setOwnerId(userB.id());
            a.setResumeId(r.getId());
            a.setJobTitle("Role B-" + i);
            a.setAnalysisStatus(AnalysisStatus.COMPLETED);
            a.setCreatedAt(base.plusSeconds(100L + i * 10L));
            analyses.add(a);

            ResumeFixerSession s = new ResumeFixerSession();
            s.setId(new ObjectId().toHexString());
            s.setOwnerId(userB.id());
            s.setAnalysisId(a.getId());
            s.setResumeId(r.getId());
            s.setJobTitle("Fixer B-" + i);
            s.setSessionStatus(FixerSessionStatus.ACTIVE);
            s.setCreatedAt(base.plusSeconds(100L + i * 10L));
            s.setUpdatedAt(base.plusSeconds(100L + i * 10L));
            sessions.add(s);
        }

        // 1. Default page=0, size=20 across all 3 endpoints
        for (String endpoint : List.of("/api/v1/resumes", "/api/v1/analyses", "/api/v1/fixer/sessions")) {
            mockMvc.perform(get(endpoint).header("Authorization", "Bearer " + userA.token()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.page").value(0))
                    .andExpect(jsonPath("$.size").value(20))
                    .andExpect(jsonPath("$.totalCount").value(5))
                    .andExpect(jsonPath("$.hasMore").value(false))
                    .andExpect(jsonPath("$.items.length()").value(5));
        }

        // 2. Multi-page slicing + descending order + hasMore across all 3 endpoints
        mockMvc.perform(get("/api/v1/resumes?page=0&size=2").header("Authorization", "Bearer " + userA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalCount").value(5))
                .andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].originalFileName").value("a_resume_5.pdf"))
                .andExpect(jsonPath("$.items[1].originalFileName").value("a_resume_4.pdf"));

        mockMvc.perform(get("/api/v1/resumes?page=2&size=2").header("Authorization", "Bearer " + userA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].originalFileName").value("a_resume_1.pdf"));

        mockMvc.perform(get("/api/v1/analyses?page=1&size=2").header("Authorization", "Bearer " + userA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(5))
                .andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.items[0].jobTitle").value("Role A-3"));

        mockMvc.perform(get("/api/v1/fixer/sessions?page=2&size=2").header("Authorization", "Bearer " + userA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(5))
                .andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.items[0].jobTitle").value("Fixer A-1"));

        // 3. Owner isolation: User B only sees their own 2 items
        mockMvc.perform(get("/api/v1/resumes?page=0&size=1").header("Authorization", "Bearer " + userB.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(2))
                .andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.items[0].originalFileName").value("b_resume_2.pdf"));

        // 4. Size clamping: size=0 -> 1, size=500 -> 50
        mockMvc.perform(get("/api/v1/resumes?page=0&size=0").header("Authorization", "Bearer " + userA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.hasMore").value(true));

        mockMvc.perform(get("/api/v1/analyses?page=0&size=500").header("Authorization", "Bearer " + userA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(50));

        // 5. Negative page rejected with RFC 7807 400 VALIDATION_FAILED on all 3 endpoints
        for (String endpoint : List.of("/api/v1/resumes?page=-1", "/api/v1/analyses?page=-1", "/api/v1/fixer/sessions?page=-2")) {
            mockMvc.perform(get(endpoint).header("Authorization", "Bearer " + userA.token()))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                    .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
        }

        // 6. H-5: Unreasonable / overflow page offsets & non-integer pages rejected with RFC 7807 400
        assertThat(com.hirelens.common.util.PaginationUtils.hasMore(Integer.MAX_VALUE, 20, 0)).isFalse();
        assertThat(com.hirelens.common.util.PaginationUtils.hasMore(Integer.MAX_VALUE, 20, 1000)).isFalse();
        assertThat(com.hirelens.common.util.PaginationUtils.hasMore(0, 20, 0)).isFalse();
        assertThat(com.hirelens.common.util.PaginationUtils.hasMore(0, 20, 21)).isTrue();

        int maxPage = com.hirelens.common.util.PaginationUtils.MAX_PAGE;
        mockMvc.perform(get("/api/v1/resumes?page=" + maxPage + "&size=20")
                        .header("Authorization", "Bearer " + userA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(maxPage))
                .andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.items.length()").value(0));

        for (String badEndpoint : List.of(
                "/api/v1/resumes?page=" + (maxPage + 1),
                "/api/v1/analyses?page=" + Integer.MAX_VALUE,
                "/api/v1/fixer/sessions?page=abc")) {
            mockMvc.perform(get(badEndpoint).header("Authorization", "Bearer " + userA.token()))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                    .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
        }

        // Verify Pageable was passed down to repository (not loading unbounded list)
        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        org.mockito.Mockito.verify(resumeRepository, org.mockito.Mockito.atLeastOnce())
                .findSummariesByOwnerIdOrderByCreatedAtDesc(anyString(), pageableCaptor.capture());
        assertThat(pageableCaptor.getAllValues()).anySatisfy(p -> assertThat(p.getPageSize()).isEqualTo(2));
    }

    private <T> List<T> slice(List<T> source, Pageable pageable) {
        int start = (int) pageable.getOffset();
        if (start >= source.size()) return List.of();
        int end = Math.min(source.size(), start + pageable.getPageSize());
        return source.subList(start, end);
    }

    private record UserSession(String id, String token) {}

    private UserSession register(String email) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest(email, "StrongPass!2026", "User"))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        return new UserSession(json.get("user").get("id").asText(), json.get("accessToken").asText());
    }
}
