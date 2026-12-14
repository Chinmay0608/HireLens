package com.hirelens.apply.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.apply.discovery.dto.NormalizedJobBatchV1Request;
import com.hirelens.apply.discovery.dto.NormalizedJobBatchV1Request.BatchStatsDto;
import com.hirelens.apply.discovery.dto.NormalizedJobBatchV1Request.NormalizedJobV1Dto;
import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.discovery.repository.DiscoveryBatchRunRepository;
import com.hirelens.apply.discovery.security.InternalIngestionAuthFilter;
import com.hirelens.apply.discovery.service.JobDiscoveryIngestionService;
import com.hirelens.apply.evaluation.model.JobWorkflowStatus;
import com.hirelens.apply.evaluation.model.UserJobEvaluation;
import com.hirelens.apply.evaluation.repository.UserJobEvaluationRepository;
import com.hirelens.apply.profile.dto.EligibilityPolicyDto;
import com.hirelens.apply.profile.dto.UpsertCandidateProfileRequest;
import com.hirelens.apply.profile.repository.CandidateProfileRepository;
import com.hirelens.auth.dto.RegisterRequest;
import com.hirelens.auth.repository.UserRepository;
import com.hirelens.config.MongoIndexInitializer;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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
    "hirelens.auth.jwt.secret=hirelens-eval-mongo-jwt-secret-key-32bytes-min!!",
    "hirelens.auth.jwt.issuer=hirelens-eval-mongo-test",
    "hirelens.auth.jwt.expiration-minutes=60",
    "hirelens.apply.internal.ingest-secret=hirelens-eval-mongo-hmac-secret-32-bytes-minimum!",
    "hirelens.apply.internal.max-timestamp-skew-seconds=300"
})
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class UserJobEvaluationMongoIntegrationTest {

    private static final String INGEST_SECRET = "hirelens-eval-mongo-hmac-secret-32-bytes-minimum!";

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
    private DiscoveredJobRepository discoveredJobRepository;

    @Autowired
    private DiscoveryBatchRunRepository batchRunRepository;

    @Autowired
    private UserJobEvaluationRepository evaluationRepository;

    @Test
    void autoEvaluatesOnIngestPreservesShortlistedAndDismissedOnRecomputeAndEnforcesOwnerIsolation() throws Exception {
        mongoIndexInitializer.ensureIndexes();

        List<String> evalIndexNames = mongoTemplate.indexOps(UserJobEvaluation.class).getIndexInfo().stream()
                .map(IndexInfo::getName)
                .toList();
        assertThat(evalIndexNames).contains(
                "idx_user_job_eval_owner_job_unique",
                "idx_user_job_eval_owner_workflow_fit",
                "idx_user_job_eval_owner_salary_fit",
                "idx_user_job_eval_owner_elig_evalat");

        String tag = UUID.randomUUID().toString().substring(0, 8);
        String emailA = "eval-a-" + tag + "@hirelens-test.local";
        String emailB = "eval-b-" + tag + "@hirelens-test.local";
        String batchId = "eval-batch-" + tag;
        String urlStrong = "https://boards.greenhouse.io/evalco-" + tag + "/jobs/1";
        String urlUndisclosed = "https://jobs.lever.co/evalco-" + tag + "/2";
        String userAId = null;
        String userBId = null;

        try {
            // 1. Register User A and User B
            MvcResult regA = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RegisterRequest(emailA, "EvalPass!2026", "Eval A"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regAJson = objectMapper.readTree(regA.getResponse().getContentAsString());
            String tokenA = regAJson.get("accessToken").asText();
            userAId = regAJson.get("user").get("id").asText();

            MvcResult regB = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RegisterRequest(emailB, "EvalPass!2026", "Eval B"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regBJson = objectMapper.readTree(regB.getResponse().getContentAsString());
            String tokenB = regBJson.get("accessToken").asText();
            userBId = regBJson.get("user").get("id").asText();

            // 2. Save User A's 2027 / Java+Spring Boot / ₹10 LPA profile
            UpsertCandidateProfileRequest profileA = new UpsertCandidateProfileRequest(
                    "Eval Candidate A", "a@example.com", null, "Bengaluru", "India",
                    null, null, null, null, "B.Tech", "IT", "Institute", 2027, "8.8",
                    new EligibilityPolicyDto(
                            List.of("Software Engineer", "Java Backend Developer"),
                            List.of("Senior"),
                            List.of("Java", "Spring Boot", "Kafka", "Docker"),
                            List.of("React"),
                            2027, 0.0, 1.0, true, true, true,
                            List.of("Bengaluru", "Hyderabad"), true, 10.0, true));

            mockMvc.perform(put("/api/v1/apply/profile")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(profileA)))
                    .andExpect(status().isOk());

            // 3. Ingest batch via signed internal API -> automatically evaluates for User A
            NormalizedJobBatchV1Request batch = new NormalizedJobBatchV1Request(
                    "1.0", batchId, "gcc-job-radar", "22e078f",
                    Instant.now().minusSeconds(10).toString(), Instant.now().toString(),
                    new BatchStatsDto(2, 0, 2, 2, 0),
                    List.of(
                            new NormalizedJobV1Dto(
                                    "gh_eval_1_" + tag, "GREENHOUSE", "evalco", "EvalCo",
                                    "Java Backend Developer (2027 Grad)", List.of("Bengaluru, India"), "Bengaluru, India",
                                    "HYBRID", false, urlStrong, urlStrong, "2026-12-07", null,
                                    "Class of 2027 role. 0-1 years experience. Stack: Java, Spring Boot, Kafka, Docker. CTC: ₹14 - 18 LPA.",
                                    "OK", List.of("CTC: ₹14 - 18 LPA"), Map.of()),
                            new NormalizedJobV1Dto(
                                    "lev_eval_2_" + tag, "LEVER", "evalco", "EvalCo",
                                    "Software Engineer", List.of("Global Remote"), "Global Remote",
                                    "REMOTE", true, urlUndisclosed, urlUndisclosed, "2026-12-07", null,
                                    "Build distributed services with Java and Spring Boot.",
                                    "OK", List.of(), Map.of())));

            byte[] body = objectMapper.writeValueAsBytes(batch);
            String ts = String.valueOf(Instant.now().getEpochSecond());
            String sig = InternalIngestionAuthFilter.computeHmacSha256Hex(ts, body, INGEST_SECRET);

            mockMvc.perform(post("/api/internal/v1/apply/discovery/batches")
                            .header(InternalIngestionAuthFilter.HEADER_WORKER_ID, "worker-eval-test")
                            .header(InternalIngestionAuthFilter.HEADER_TIMESTAMP, ts)
                            .header(InternalIngestionAuthFilter.HEADER_SIGNATURE, sig)
                            .header(InternalIngestionAuthFilter.HEADER_IDEMPOTENCY_KEY, batchId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.insertedCount").value(2))
                    .andExpect(jsonPath("$.evaluationTriggeredForUsers").isNumber());

            String fpStrong = JobDiscoveryIngestionService.computeCanonicalFingerprint(
                    urlStrong, "GREENHOUSE", "evalco", "gh_eval_1_" + tag);
            String fpUndisclosed = JobDiscoveryIngestionService.computeCanonicalFingerprint(
                    urlUndisclosed, "LEVER", "evalco", "lev_eval_2_" + tag);
            DiscoveredJob jobStrong = discoveredJobRepository.findByCanonicalJobFingerprint(fpStrong).orElseThrow();
            DiscoveredJob jobUndisclosed = discoveredJobRepository.findByCanonicalJobFingerprint(fpUndisclosed).orElseThrow();

            // 4. User A fetches auto-evaluated job details
            mockMvc.perform(get("/api/v1/apply/jobs/" + jobStrong.getId() + "/evaluation")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.eligibilityStatus").value("ELIGIBLE"))
                    .andExpect(jsonPath("$.salaryClassification").value("VERIFIED_AT_OR_ABOVE_MINIMUM"))
                    .andExpect(jsonPath("$.parsedMinInrLpa").value(14.0))
                    .andExpect(jsonPath("$.fitScore").isNumber());

            mockMvc.perform(get("/api/v1/apply/jobs/" + jobUndisclosed.getId() + "/evaluation")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.eligibilityStatus").value("NEEDS_MANUAL_REVIEW"))
                    .andExpect(jsonPath("$.salaryClassification").value("UNDISCLOSED"));

            // 5. Cross-user isolation: User B has no profile/evaluation yet -> 404 (cannot read User A's evaluation!)
            mockMvc.perform(get("/api/v1/apply/jobs/" + jobStrong.getId() + "/evaluation")
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());

            // 6. Mark User A's evaluations SHORTLISTED and DISMISSED, then call POST /evaluations/recompute
            UserJobEvaluation evalStrong = evaluationRepository.findByOwnerIdAndJobId(userAId, jobStrong.getId()).orElseThrow();
            evalStrong.setWorkflowStatus(JobWorkflowStatus.SHORTLISTED);
            evaluationRepository.save(evalStrong);

            UserJobEvaluation evalUndisc = evaluationRepository.findByOwnerIdAndJobId(userAId, jobUndisclosed.getId()).orElseThrow();
            evalUndisc.setWorkflowStatus(JobWorkflowStatus.DISMISSED);
            evaluationRepository.save(evalUndisc);

            mockMvc.perform(post("/api/v1/apply/evaluations/recompute")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.evaluatedJobsCount").isNumber())
                    .andExpect(jsonPath("$.policyVersionHash").isNotEmpty())
                    .andExpect(jsonPath("$.countsByEligibility.ELIGIBLE").isNumber())
                    .andExpect(jsonPath("$.countsBySalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM").isNumber());

            // Verify SHORTLISTED and DISMISSED were preserved across recompute!
            assertThat(evaluationRepository.findByOwnerIdAndJobId(userAId, jobStrong.getId()).orElseThrow().getWorkflowStatus())
                    .isEqualTo(JobWorkflowStatus.SHORTLISTED);
            assertThat(evaluationRepository.findByOwnerIdAndJobId(userAId, jobUndisclosed.getId()).orElseThrow().getWorkflowStatus())
                    .isEqualTo(JobWorkflowStatus.DISMISSED);
        } finally {
            if (userAId != null) {
                evaluationRepository.deleteByOwnerId(userAId);
                profileRepository.deleteByOwnerId(userAId);
                userRepository.deleteById(userAId);
            }
            if (userBId != null) {
                evaluationRepository.deleteByOwnerId(userBId);
                profileRepository.deleteByOwnerId(userBId);
                userRepository.deleteById(userBId);
            }
            discoveredJobRepository.deleteByLastBatchId(batchId);
            batchRunRepository.deleteByBatchId(batchId);
        }
    }

    @Test
    void dashboardQueryTabsPaginationSearchTriageAndCrossUserIsolation() throws Exception {
        mongoIndexInitializer.ensureIndexes();

        String tag = UUID.randomUUID().toString().substring(0, 8);
        String emailA = "dash-a-" + tag + "@hirelens-test.local";
        String emailB = "dash-b-" + tag + "@hirelens-test.local";
        String batchId = "dash-batch-" + tag;

        String urlVerified = "https://boards.greenhouse.io/dashco-" + tag + "/jobs/1";
        String urlOverlap = "https://boards.greenhouse.io/dashco-" + tag + "/jobs/2";
        String urlUndisclosed = "https://jobs.lever.co/dashco-" + tag + "/3";
        String urlBelow = "https://jobs.lever.co/dashco-" + tag + "/4";
        String urlIneligible = "https://jobs.lever.co/dashco-" + tag + "/5";

        String userAId = null;
        String userBId = null;

        try {
            MvcResult regA = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RegisterRequest(emailA, "DashPass!2026", "Dash A"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regAJson = objectMapper.readTree(regA.getResponse().getContentAsString());
            String tokenA = regAJson.get("accessToken").asText();
            userAId = regAJson.get("user").get("id").asText();

            MvcResult regB = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RegisterRequest(emailB, "DashPass!2026", "Dash B"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regBJson = objectMapper.readTree(regB.getResponse().getContentAsString());
            String tokenB = regBJson.get("accessToken").asText();
            userBId = regBJson.get("user").get("id").asText();

            // Save User A's profile (2027 / Java + Spring Boot / ₹10 LPA minimum)
            UpsertCandidateProfileRequest profileA = new UpsertCandidateProfileRequest(
                    "Dash Candidate A", "dash-a@example.com", null, "Bengaluru", "India",
                    null, null, null, null, "B.Tech", "CSE", "Institute", 2027, "8.9",
                    new EligibilityPolicyDto(
                            List.of("Software Engineer", "Java Backend Developer"),
                            List.of("Senior", "Staff"),
                            List.of("Java", "Spring Boot", "Kafka", "Docker"),
                            List.of("React"),
                            2027, 0.0, 1.0, true, true, true,
                            List.of("Bengaluru", "Hyderabad"), true, 10.0, true));

            mockMvc.perform(put("/api/v1/apply/profile")
                            .header("Authorization", "Bearer " + tokenA)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(profileA)))
                    .andExpect(status().isOk());

            // Ingest 5 jobs covering all salary & eligibility buckets
            NormalizedJobBatchV1Request batch = new NormalizedJobBatchV1Request(
                    "1.0", batchId, "gcc-job-radar", "phase4-test",
                    Instant.now().minusSeconds(10).toString(), Instant.now().toString(),
                    new BatchStatsDto(5, 0, 5, 5, 0),
                    List.of(
                            new NormalizedJobV1Dto(
                                    "gh_v_" + tag, "GREENHOUSE", "dashco", "DashVerifiedCo",
                                    "Java Backend Developer (C++ / 2027)", List.of("Bengaluru, India"), "Bengaluru, India",
                                    "HYBRID", false, urlVerified, urlVerified, "2026-12-07", null,
                                    "Class of 2027. 0-1 years. Java, Spring Boot, Kafka, Docker. CTC: ₹15 - 18 LPA.",
                                    "OK", List.of("CTC: ₹15 - 18 LPA"), Map.of()),
                            new NormalizedJobV1Dto(
                                    "gh_o_" + tag, "GREENHOUSE", "dashco", "DashOverlapCo",
                                    "Software Engineer - Java", List.of("Remote, India"), "Remote, India",
                                    "REMOTE", true, urlOverlap, urlOverlap, "2026-12-07", null,
                                    "Fresher / 0-1 years welcome. Stack: Java, Spring Boot. Compensation: ₹8 - 12 LPA.",
                                    "OK", List.of("Compensation: ₹8 - 12 LPA"), Map.of()),
                            new NormalizedJobV1Dto(
                                    "lev_u_" + tag, "LEVER", "dashco", "DashUndisclosedCo",
                                    "Software Engineer", List.of("Bengaluru, India"), "Bengaluru, India",
                                    "REMOTE", true, urlUndisclosed, urlUndisclosed, "2026-12-07", null,
                                    "0-1 years experience. Build backend systems in Java and Spring Boot.",
                                    "OK", List.of(), Map.of()),
                            new NormalizedJobV1Dto(
                                    "lev_b_" + tag, "LEVER", "dashco", "DashBelowCo",
                                    "Junior Java Developer", List.of("Hyderabad, India"), "Hyderabad, India",
                                    "ONSITE", false, urlBelow, urlBelow, "2026-12-07", null,
                                    "0-1 years. Java backend role. Fixed package ₹6 LPA.",
                                    "OK", List.of("Fixed package ₹6 LPA"), Map.of()),
                            new NormalizedJobV1Dto(
                                    "lev_i_" + tag, "LEVER", "dashco", "DashIneligibleCo",
                                    "Senior Staff Java Engineer", List.of("Bengaluru, India"), "Bengaluru, India",
                                    "HYBRID", false, urlIneligible, urlIneligible, "2026-12-07", null,
                                    "Requires 6+ years experience building Java systems. CTC ₹40 LPA.",
                                    "OK", List.of("CTC ₹40 LPA"), Map.of())));

            byte[] body = objectMapper.writeValueAsBytes(batch);
            String ts = String.valueOf(Instant.now().getEpochSecond());
            String sig = InternalIngestionAuthFilter.computeHmacSha256Hex(ts, body, INGEST_SECRET);

            mockMvc.perform(post("/api/internal/v1/apply/discovery/batches")
                            .header(InternalIngestionAuthFilter.HEADER_WORKER_ID, "worker-dash-test")
                            .header(InternalIngestionAuthFilter.HEADER_TIMESTAMP, ts)
                            .header(InternalIngestionAuthFilter.HEADER_SIGNATURE, sig)
                            .header(InternalIngestionAuthFilter.HEADER_IDEMPOTENCY_KEY, batchId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.insertedCount").value(5));

            String fpVerified = JobDiscoveryIngestionService.computeCanonicalFingerprint(
                    urlVerified, "GREENHOUSE", "dashco", "gh_v_" + tag);
            DiscoveredJob jobVerified = discoveredJobRepository.findByCanonicalJobFingerprint(fpVerified).orElseThrow();

            // 1. QUALIFIED_10LPA_PLUS must contain ONLY the verified eligible job (isolated from UNDISCLOSED, OVERLAP, BELOW, and INELIGIBLE ₹40 LPA)
            mockMvc.perform(get("/api/v1/apply/jobs")
                            .header("Authorization", "Bearer " + tokenA)
                            .param("tab", "QUALIFIED_10LPA_PLUS")
                            .param("search", "Dash"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.items[0].company").value("DashVerifiedCo"))
                    .andExpect(jsonPath("$.items[0].salaryClassification").value("VERIFIED_AT_OR_ABOVE_MINIMUM"))
                    .andExpect(jsonPath("$.countsByTab.QUALIFIED_10LPA_PLUS").value(1))
                    .andExpect(jsonPath("$.countsByTab.RANGE_OVERLAPS_10LPA").value(1))
                    .andExpect(jsonPath("$.countsByTab.UNDISCLOSED_REVIEW").value(1))
                    .andExpect(jsonPath("$.countsByTab.SHORTLISTED").value(0))
                    .andExpect(jsonPath("$.countsByTab.DISMISSED_OR_FILTERED").value(2));

            // 2. RANGE_OVERLAPS_10LPA isolates overlapping range job
            mockMvc.perform(get("/api/v1/apply/jobs")
                            .header("Authorization", "Bearer " + tokenA)
                            .param("tab", "RANGE_OVERLAPS_10LPA"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.items[0].company").value("DashOverlapCo"));

            // 3. UNDISCLOSED_REVIEW isolates undisclosed compensation job
            mockMvc.perform(get("/api/v1/apply/jobs")
                            .header("Authorization", "Bearer " + tokenA)
                            .param("tab", "UNDISCLOSED_REVIEW"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.items[0].company").value("DashUndisclosedCo"))
                    .andExpect(jsonPath("$.items[0].salaryClassification").value("UNDISCLOSED"));

            // 4. Regex-escaped search with metacharacters "(C++ / 2027)" safely matches verified job
            mockMvc.perform(get("/api/v1/apply/jobs")
                            .header("Authorization", "Bearer " + tokenA)
                            .param("tab", "ALL")
                            .param("search", "(C++ / 2027)"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.items[0].company").value("DashVerifiedCo"));

            // 5. Bounded pagination across ALL jobs
            mockMvc.perform(get("/api/v1/apply/jobs")
                            .header("Authorization", "Bearer " + tokenA)
                            .param("tab", "ALL")
                            .param("page", "0")
                            .param("size", "2"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(2))
                    .andExpect(jsonPath("$.totalCount").value(5))
                    .andExpect(jsonPath("$.hasMore").value(true));

            // 6. Job detail endpoint returns full descriptionText + evaluation; User B gets 404
            mockMvc.perform(get("/api/v1/apply/jobs/" + jobVerified.getId())
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.company").value("DashVerifiedCo"))
                    .andExpect(jsonPath("$.descriptionText").value(
                            "Class of 2027. 0-1 years. Java, Spring Boot, Kafka, Docker. CTC: ₹15 - 18 LPA."));

            mockMvc.perform(get("/api/v1/apply/jobs/" + jobVerified.getId())
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());

            // 7. Shortlist -> Dismiss -> Restore transitions + cross-user triage isolation
            mockMvc.perform(post("/api/v1/apply/jobs/" + jobVerified.getId() + "/shortlist")
                            .header("Authorization", "Bearer " + tokenB))
                    .andExpect(status().isNotFound());

            mockMvc.perform(post("/api/v1/apply/jobs/" + jobVerified.getId() + "/shortlist")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.workflowStatus").value("SHORTLISTED"));

            mockMvc.perform(get("/api/v1/apply/jobs")
                            .header("Authorization", "Bearer " + tokenA)
                            .param("tab", "SHORTLISTED"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.items[0].jobId").value(jobVerified.getId()));

            mockMvc.perform(post("/api/v1/apply/jobs/" + jobVerified.getId() + "/dismiss")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.workflowStatus").value("DISMISSED"));

            mockMvc.perform(get("/api/v1/apply/jobs")
                            .header("Authorization", "Bearer " + tokenA)
                            .param("tab", "QUALIFIED_10LPA_PLUS"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(0))
                    .andExpect(jsonPath("$.countsByTab.SHORTLISTED").value(0))
                    .andExpect(jsonPath("$.countsByTab.DISMISSED_OR_FILTERED").value(3));

            mockMvc.perform(post("/api/v1/apply/jobs/" + jobVerified.getId() + "/restore")
                            .header("Authorization", "Bearer " + tokenA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.workflowStatus").value("EVALUATED"));

            mockMvc.perform(get("/api/v1/apply/jobs")
                            .header("Authorization", "Bearer " + tokenA)
                            .param("tab", "QUALIFIED_10LPA_PLUS"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.countsByTab.DISMISSED_OR_FILTERED").value(2));

            // User B sees 0 jobs on dashboard (strict OwnerContext isolation)
            mockMvc.perform(get("/api/v1/apply/jobs")
                            .header("Authorization", "Bearer " + tokenB)
                            .param("tab", "ALL"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(0))
                    .andExpect(jsonPath("$.items.length()").value(0));
        } finally {
            if (userAId != null) {
                evaluationRepository.deleteByOwnerId(userAId);
                profileRepository.deleteByOwnerId(userAId);
                userRepository.deleteById(userAId);
            }
            if (userBId != null) {
                evaluationRepository.deleteByOwnerId(userBId);
                profileRepository.deleteByOwnerId(userBId);
                userRepository.deleteById(userBId);
            }
            discoveredJobRepository.deleteByLastBatchId(batchId);
            batchRunRepository.deleteByBatchId(batchId);
        }
    }
}
