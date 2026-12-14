package com.hirelens.apply.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.evaluation.model.EligibilityReason;
import com.hirelens.apply.evaluation.model.EligibilityStatus;
import com.hirelens.apply.evaluation.model.JobWorkflowStatus;
import com.hirelens.apply.evaluation.model.SalaryClassification;
import com.hirelens.apply.evaluation.model.UserJobEvaluation;
import com.hirelens.apply.evaluation.repository.UserJobEvaluationRepository;
import com.hirelens.auth.model.User;
import com.hirelens.auth.service.JwtTokenService;
import com.hirelens.limits.service.RateLimitService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "hirelens.auth.enabled=true",
    "hirelens.auth.jwt.secret=hirelens-apply-jobs-ctrl-test-secret-32bytes-min!",
    "hirelens.auth.jwt.issuer=hirelens-apply-jobs-test",
    "hirelens.auth.jwt.expiration-minutes=60",
    "hirelens.limits.enabled=true",
    "hirelens.limits.rate-limit.apply-job-mutate.capacity=3",
    "hirelens.limits.rate-limit.apply-job-mutate.window-seconds=60"
})
class ApplyJobDashboardControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private RateLimitService rateLimitService;

    @MockitoSpyBean
    private MongoTemplate mongoTemplate;

    @MockitoBean
    private UserJobEvaluationRepository evaluationRepository;

    @MockitoBean
    private DiscoveredJobRepository discoveredJobRepository;

    private String userAId;
    private String userAToken;
    private String jobId;

    @BeforeEach
    void setUp() {
        rateLimitService.clearAll();
        userAId = new ObjectId().toHexString();
        jobId = new ObjectId().toHexString();
        User userA = new User("radar-a@example.com", "hash", "Radar User A", Instant.now());
        userA.setId(userAId);
        userAToken = jwtTokenService.issueAccessToken(userA).token();
    }

    @Test
    void unauthenticatedRequestsAreRejectedWith401() throws Exception {
        mockMvc.perform(get("/api/v1/apply/jobs"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/apply/jobs/" + jobId))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/apply/jobs/" + jobId + "/shortlist"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/apply/jobs/" + jobId + "/dismiss"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/apply/jobs/" + jobId + "/restore"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void listJobsSupportsTabFiltersRegexEscapedSearchAndCountsByTab() throws Exception {
        UserJobEvaluation sample = buildEvaluation(
                userAId,
                jobId,
                "Acme Cloud",
                "Java & C++ Backend Engineer (2027)",
                SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM,
                EligibilityStatus.ELIGIBLE,
                JobWorkflowStatus.EVALUATED,
                88);

        doReturn(1L).when(mongoTemplate).count(any(Query.class), eq(UserJobEvaluation.class));
        doReturn(List.of(sample)).when(mongoTemplate).find(any(Query.class), eq(UserJobEvaluation.class));

        mockMvc.perform(get("/api/v1/apply/jobs")
                        .header("Authorization", "Bearer " + userAToken)
                        .param("tab", "QUALIFIED_10LPA_PLUS")
                        .param("workplaceType", "remote")
                        .param("minFitScore", "75")
                        .param("search", "C++ (2027) [Backend]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].jobId").value(jobId))
                .andExpect(jsonPath("$.items[0].company").value("Acme Cloud"))
                .andExpect(jsonPath("$.items[0].fitScore").value(88))
                .andExpect(jsonPath("$.items[0].salaryClassification").value("VERIFIED_AT_OR_ABOVE_MINIMUM"))
                .andExpect(jsonPath("$.totalCount").value(1))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.countsByTab.QUALIFIED_10LPA_PLUS").value(1))
                .andExpect(jsonPath("$.countsByTab.UNDISCLOSED_REVIEW").value(1));

        ArgumentCaptor<Query> queryCaptor = ArgumentCaptor.forClass(Query.class);
        verify(mongoTemplate).find(queryCaptor.capture(), eq(UserJobEvaluation.class));
        String serializedQuery = queryCaptor.getValue().getQueryObject().toString();
        assertThat(serializedQuery).contains(userAId);
        // Verify search was regex-quoted via Pattern.quote (\Q...\E) so metacharacters are safe
        assertThat(serializedQuery).contains("\\QC++ (2027) [Backend]\\E");
    }

    @Test
    void listJobsRejectsInvalidMinFitScoreAndNegativePageWith400() throws Exception {
        mockMvc.perform(get("/api/v1/apply/jobs")
                        .header("Authorization", "Bearer " + userAToken)
                        .param("minFitScore", "120"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        mockMvc.perform(get("/api/v1/apply/jobs")
                        .header("Authorization", "Bearer " + userAToken)
                        .param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
    }

    @Test
    void getJobDetailMergesDiscoveredJobAndReturns404WhenNotOwned() throws Exception {
        UserJobEvaluation eval = buildEvaluation(
                userAId,
                jobId,
                "Stripe India",
                "Software Engineer, New Grad",
                SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM,
                EligibilityStatus.ELIGIBLE,
                JobWorkflowStatus.EVALUATED,
                91);
        DiscoveredJob job = new DiscoveredJob();
        job.setId(jobId);
        job.setCompany("Stripe India");
        job.setTitle("Software Engineer, New Grad");
        job.setDescriptionText("Build resilient Java & Spring Boot payment services. CTC ₹18 LPA.");
        job.setDescriptionFetchStatus("OK");
        job.setCompensationRawSnippets(List.of("CTC ₹18 LPA"));

        when(evaluationRepository.findByOwnerIdAndJobId(userAId, jobId)).thenReturn(Optional.of(eval));
        when(discoveredJobRepository.findById(jobId)).thenReturn(Optional.of(job));

        mockMvc.perform(get("/api/v1/apply/jobs/" + jobId)
                        .header("Authorization", "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobId").value(jobId))
                .andExpect(jsonPath("$.descriptionText").value("Build resilient Java & Spring Boot payment services. CTC ₹18 LPA."))
                .andExpect(jsonPath("$.eligibilityReasons[0].code").value("ELIGIBLE_ALL_CHECKS_PASSED"));

        String otherJobId = new ObjectId().toHexString();
        when(evaluationRepository.findByOwnerIdAndJobId(userAId, otherJobId)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/apply/jobs/" + otherJobId)
                        .header("Authorization", "Bearer " + userAToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void triageEndpointsUpdateWorkflowStatusAndEnforceApplyJobMutateRateLimit() throws Exception {
        UserJobEvaluation eval = buildEvaluation(
                userAId,
                jobId,
                "Atlassian",
                "Graduate Software Engineer",
                SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM,
                EligibilityStatus.ELIGIBLE,
                JobWorkflowStatus.EVALUATED,
                84);

        when(evaluationRepository.findByOwnerIdAndJobId(userAId, jobId)).thenReturn(Optional.of(eval));
        when(evaluationRepository.save(any(UserJobEvaluation.class))).thenAnswer(inv -> inv.getArgument(0));

        // 1st mutation: shortlist
        mockMvc.perform(post("/api/v1/apply/jobs/" + jobId + "/shortlist")
                        .header("Authorization", "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workflowStatus").value("SHORTLISTED"));

        // 2nd mutation: dismiss
        mockMvc.perform(post("/api/v1/apply/jobs/" + jobId + "/dismiss")
                        .header("Authorization", "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workflowStatus").value("DISMISSED"));

        // 3rd mutation: restore
        mockMvc.perform(post("/api/v1/apply/jobs/" + jobId + "/restore")
                        .header("Authorization", "Bearer " + userAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workflowStatus").value("EVALUATED"));

        // 4th mutation within window exceeds capacity=3 -> 429
        mockMvc.perform(post("/api/v1/apply/jobs/" + jobId + "/shortlist")
                        .header("Authorization", "Bearer " + userAToken))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.scope").value("APPLY_JOB_MUTATE"));
    }

    private static UserJobEvaluation buildEvaluation(
            String ownerId,
            String jobId,
            String company,
            String title,
            SalaryClassification salaryClassification,
            EligibilityStatus eligibilityStatus,
            JobWorkflowStatus workflowStatus,
            int fitScore) {
        UserJobEvaluation eval = new UserJobEvaluation();
        eval.setId(new ObjectId().toHexString());
        eval.setOwnerId(ownerId);
        eval.setJobId(jobId);
        eval.setCompany(company);
        eval.setTitle(title);
        eval.setLocations(List.of("Bengaluru, India"));
        eval.setWorkplaceType("REMOTE");
        eval.setRemoteClaimed(true);
        eval.setProvider("GREENHOUSE");
        eval.setCanonicalApplyUrl("https://boards.greenhouse.io/example/jobs/1");
        eval.setWorkflowStatus(workflowStatus);
        eval.setEligibilityStatus(eligibilityStatus);
        eval.setEligibilityReasons(List.of(
                new EligibilityReason("ELIGIBLE_ALL_CHECKS_PASSED", "Matched graduation year, experience, and location rules.")));
        eval.setSalaryClassification(salaryClassification);
        eval.setParsedMinInrLpa(14.0);
        eval.setParsedMaxInrLpa(18.0);
        eval.setSalaryEvidenceSnippets(List.of("CTC ₹14 - 18 LPA"));
        eval.setFitScore(fitScore);
        eval.setMatchedCoreSkills(List.of("Java", "Spring Boot"));
        eval.setEvaluatedAt(Instant.now());
        eval.setUpdatedAt(Instant.now());
        return eval;
    }
}
