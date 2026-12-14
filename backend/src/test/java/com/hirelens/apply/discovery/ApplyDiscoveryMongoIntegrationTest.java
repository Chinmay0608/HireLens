package com.hirelens.apply.discovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.apply.discovery.dto.NormalizedJobBatchV1Request;
import com.hirelens.apply.discovery.dto.NormalizedJobBatchV1Request.BatchStatsDto;
import com.hirelens.apply.discovery.dto.NormalizedJobBatchV1Request.NormalizedJobV1Dto;
import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.model.DiscoveryBatchRun;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.discovery.repository.DiscoveryBatchRunRepository;
import com.hirelens.apply.discovery.security.InternalIngestionAuthFilter;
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
    "hirelens.auth.jwt.secret=hirelens-discovery-mongo-jwt-secret-key-32bytes!",
    "hirelens.auth.jwt.issuer=hirelens-discovery-mongo-test",
    "hirelens.auth.jwt.expiration-minutes=60",
    "hirelens.apply.internal.ingest-secret=hirelens-discovery-mongo-hmac-secret-32-bytes!!",
    "hirelens.apply.internal.max-timestamp-skew-seconds=300"
})
@EnabledIfEnvironmentVariable(named = "MONGODB_URI", matches = ".+")
class ApplyDiscoveryMongoIntegrationTest {

    private static final String TEST_SECRET = "hirelens-discovery-mongo-hmac-secret-32-bytes!!";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private MongoIndexInitializer mongoIndexInitializer;

    @Autowired
    private DiscoveredJobRepository jobRepository;

    @Autowired
    private DiscoveryBatchRunRepository batchRunRepository;

    @Autowired
    private UserRepository userRepository;

    @Test
    void ingestsDeduplicatesReplaysAndExposesRunsAgainstRealMongoDb() throws Exception {
        mongoIndexInitializer.ensureIndexes();

        List<String> jobIndexes = mongoTemplate.indexOps(DiscoveredJob.class).getIndexInfo().stream()
                .map(IndexInfo::getName)
                .toList();
        assertThat(jobIndexes).contains(
                "idx_discovered_jobs_fingerprint_unique",
                "idx_discovered_jobs_active_ingested",
                "idx_discovered_jobs_provider",
                "idx_discovered_jobs_company_lower",
                "idx_discovered_jobs_deadline");

        List<String> runIndexes = mongoTemplate.indexOps(DiscoveryBatchRun.class).getIndexInfo().stream()
                .map(IndexInfo::getName)
                .toList();
        assertThat(runIndexes).contains(
                "idx_discovery_batch_runs_batch_id_unique",
                "idx_discovery_batch_runs_completed_desc");

        String tag = UUID.randomUUID().toString().substring(0, 8);
        String batch1Id = "mongo-batch-1-" + tag;
        String batch2Id = "mongo-batch-2-" + tag;
        String url1 = "https://boards.greenhouse.io/fixtureco-" + tag + "/jobs/1001";
        String url2 = "https://jobs.lever.co/fixtureco-" + tag + "/2002";
        String userEmail = "disc-mongo-" + tag + "@hirelens-test.local";
        String userId = null;

        try {
            // Register user for authenticated GET /api/v1/apply/discovery/runs
            MvcResult regRes = mockMvc.perform(post("/api/v1/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new RegisterRequest(userEmail, "DiscPass!2026", "Disc User"))))
                    .andExpect(status().isCreated())
                    .andReturn();
            JsonNode regJson = objectMapper.readTree(regRes.getResponse().getContentAsString());
            String userJwt = regJson.get("accessToken").asText();
            userId = regJson.get("user").get("id").asText();

            // Batch 1: 2 valid jobs (1 duplicated within batch) + 1 invalid unsafe URL job
            NormalizedJobBatchV1Request batch1 = new NormalizedJobBatchV1Request(
                    "1.0",
                    batch1Id,
                    "gcc-job-radar",
                    "22e078f",
                    Instant.now().minusSeconds(30).toString(),
                    Instant.now().toString(),
                    new BatchStatsDto(50, 5, 4, 4, 0),
                    List.of(
                            new NormalizedJobV1Dto(
                                    "gh_1001_" + tag, "GREENHOUSE", "fixtureco", "FixtureCo",
                                    "Software Engineer - 2027", List.of("Bengaluru, India"), "Bengaluru, India",
                                    "HYBRID", false, url1, url1 + "?gh_jid=1001", "2026-12-06", "2027-01-20",
                                    "Java Spring Boot role. CTC: 14-16 LPA.", "OK", List.of("CTC: 14-16 LPA"),
                                    Map.of("rawJobId", "1001")),
                            // Duplicate within same batch
                            new NormalizedJobV1Dto(
                                    "gh_1001_dup_" + tag, "GREENHOUSE", "fixtureco", "FixtureCo",
                                    "Software Engineer - 2027", List.of("Bengaluru, India"), "Bengaluru, India",
                                    "HYBRID", false, url1, url1, "2026-12-06", null,
                                    "", "SKIPPED", List.of(), Map.of()),
                            // Second distinct valid job
                            new NormalizedJobV1Dto(
                                    "lev_2002_" + tag, "LEVER", "fixtureco", "FixtureCo",
                                    "Android Software Engineer", List.of("Remote - India"), "Remote - India",
                                    "REMOTE", true, url2, url2, "2026-12-06", null,
                                    "Kotlin and Java backend APIs.", "OK", List.of(), Map.of()),
                            // Invalid URL job should be counted as rejectedValidationCount without failing batch
                            new NormalizedJobV1Dto(
                                    "bad_1", "CUSTOM", "bad", "BadCo",
                                    "Engineer", List.of("India"), "India",
                                    "UNKNOWN", false, "javascript:alert(1)", "javascript:alert(1)",
                                    null, null, "", "SKIPPED", List.of(), Map.of())));

            byte[] body1 = objectMapper.writeValueAsBytes(batch1);
            String ts1 = String.valueOf(Instant.now().getEpochSecond());
            String sig1 = InternalIngestionAuthFilter.computeHmacSha256Hex(ts1, body1, TEST_SECRET);

            mockMvc.perform(post("/api/internal/v1/apply/discovery/batches")
                            .header(InternalIngestionAuthFilter.HEADER_WORKER_ID, "gcc-worker-mongo")
                            .header(InternalIngestionAuthFilter.HEADER_TIMESTAMP, ts1)
                            .header(InternalIngestionAuthFilter.HEADER_SIGNATURE, sig1)
                            .header(InternalIngestionAuthFilter.HEADER_IDEMPOTENCY_KEY, batch1Id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body1))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.idempotentReplay").value(false))
                    .andExpect(jsonPath("$.insertedCount").value(2))
                    .andExpect(jsonPath("$.updatedCount").value(0))
                    .andExpect(jsonPath("$.deduplicatedCount").value(1))
                    .andExpect(jsonPath("$.rejectedValidationCount").value(1))
                    .andExpect(jsonPath("$.status").value("PARTIAL"));

            // Replay exact same batch1Id -> idempotentReplay=true, no duplicate writes
            mockMvc.perform(post("/api/internal/v1/apply/discovery/batches")
                            .header(InternalIngestionAuthFilter.HEADER_WORKER_ID, "gcc-worker-mongo")
                            .header(InternalIngestionAuthFilter.HEADER_TIMESTAMP, ts1)
                            .header(InternalIngestionAuthFilter.HEADER_SIGNATURE, sig1)
                            .header(InternalIngestionAuthFilter.HEADER_IDEMPOTENCY_KEY, batch1Id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body1))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.idempotentReplay").value(true))
                    .andExpect(jsonPath("$.insertedCount").value(2));

            // Batch 2 re-ingests url1 with updated title/description -> updates existing doc without duplicating
            NormalizedJobBatchV1Request batch2 = new NormalizedJobBatchV1Request(
                    "1.0",
                    batch2Id,
                    "gcc-job-radar",
                    "22e078f",
                    Instant.now().minusSeconds(10).toString(),
                    Instant.now().toString(),
                    new BatchStatsDto(50, 5, 1, 1, 0),
                    List.of(new NormalizedJobV1Dto(
                            "gh_1001_" + tag, "GREENHOUSE", "fixtureco", "FixtureCo",
                            "Software Engineer - 2027 (Updated)", List.of("Bengaluru, India"), "Bengaluru, India",
                            "HYBRID", false, url1, url1, "2026-12-06", "2027-01-25",
                            "Updated full description. CTC: 16 LPA.", "OK", List.of("CTC: 16 LPA"),
                            Map.of("rawJobId", "1001"))));

            byte[] body2 = objectMapper.writeValueAsBytes(batch2);
            String ts2 = String.valueOf(Instant.now().getEpochSecond());
            String sig2 = InternalIngestionAuthFilter.computeHmacSha256Hex(ts2, body2, TEST_SECRET);

            mockMvc.perform(post("/api/internal/v1/apply/discovery/batches")
                            .header(InternalIngestionAuthFilter.HEADER_WORKER_ID, "gcc-worker-mongo")
                            .header(InternalIngestionAuthFilter.HEADER_TIMESTAMP, ts2)
                            .header(InternalIngestionAuthFilter.HEADER_SIGNATURE, sig2)
                            .header(InternalIngestionAuthFilter.HEADER_IDEMPOTENCY_KEY, batch2Id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body2))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.idempotentReplay").value(false))
                    .andExpect(jsonPath("$.insertedCount").value(0))
                    .andExpect(jsonPath("$.updatedCount").value(1))
                    .andExpect(jsonPath("$.status").value("COMPLETED"));

            // Verify persisted DiscoveredJob kept firstSeenAt and updated title/batchId
            String fp1 = com.hirelens.apply.discovery.service.JobDiscoveryIngestionService
                    .computeCanonicalFingerprint(url1, "GREENHOUSE", "fixtureco", "gh_1001_" + tag);
            DiscoveredJob persisted = jobRepository.findByCanonicalJobFingerprint(fp1).orElseThrow();
            assertThat(persisted.getTitle()).isEqualTo("Software Engineer - 2027 (Updated)");
            assertThat(persisted.getLastBatchId()).isEqualTo(batch2Id);
            assertThat(persisted.getFirstSeenAt()).isNotNull();
            assertThat(persisted.getLastSeenAt()).isAfterOrEqualTo(persisted.getFirstSeenAt());

            // Authenticated GET /api/v1/apply/discovery/runs surfaces latest run and active job count
            mockMvc.perform(get("/api/v1/apply/discovery/runs?size=5")
                            .header("Authorization", "Bearer " + userJwt))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.activeDiscoveredJobsCount").isNumber())
                    .andExpect(jsonPath("$.latestRun.batchId").value(batch2Id));
        } finally {
            jobRepository.deleteByLastBatchId(batch1Id);
            jobRepository.deleteByLastBatchId(batch2Id);
            batchRunRepository.deleteByBatchId(batch1Id);
            batchRunRepository.deleteByBatchId(batch2Id);
            if (userId != null) {
                userRepository.deleteById(userId);
            }
        }
    }
}
