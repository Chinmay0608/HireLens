package com.hirelens.apply.discovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.apply.discovery.dto.NormalizedJobBatchV1Request;
import com.hirelens.apply.discovery.dto.NormalizedJobBatchV1Request.BatchStatsDto;
import com.hirelens.apply.discovery.dto.NormalizedJobBatchV1Request.NormalizedJobV1Dto;
import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.model.DiscoveryBatchRun;
import com.hirelens.apply.discovery.model.DiscoveryBatchRun.BatchRunStatus;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.discovery.repository.DiscoveryBatchRunRepository;
import com.hirelens.apply.discovery.security.InternalIngestionAuthFilter;
import com.hirelens.apply.evaluation.service.UserJobEvaluationService;
import com.hirelens.auth.model.User;
import com.hirelens.auth.service.JwtTokenService;
import com.hirelens.config.MongoIndexInitializer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "hirelens.auth.enabled=true",
    "hirelens.auth.jwt.secret=hirelens-discovery-test-jwt-secret-key-32bytes!!",
    "hirelens.auth.jwt.issuer=hirelens-discovery-test",
    "hirelens.auth.jwt.expiration-minutes=60",
    "hirelens.apply.internal.ingest-secret=hirelens-internal-ingest-test-secret-32-bytes!",
    "hirelens.apply.internal.max-timestamp-skew-seconds=300"
})
class ApplyDiscoveryIngestionTest {

    private static final String TEST_SECRET = "hirelens-internal-ingest-test-secret-32-bytes!";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtTokenService jwtTokenService;

    @MockitoBean
    private DiscoveredJobRepository jobRepository;

    @MockitoBean
    private DiscoveryBatchRunRepository batchRunRepository;

    @MockitoBean
    private UserJobEvaluationService userJobEvaluationService;

    private String userJwt;

    @BeforeEach
    void setUp() {
        User user = new User("discovery-user@example.com", "hash", "Discovery User", Instant.now());
        user.setId(new ObjectId().toHexString());
        userJwt = jwtTokenService.issueAccessToken(user).token();
    }

    private NormalizedJobBatchV1Request sampleBatch(String batchId) {
        return new NormalizedJobBatchV1Request(
                "1.0",
                batchId,
                "gcc-job-radar",
                "22e078f",
                "2026-12-07T06:00:00Z",
                "2026-12-07T06:03:00Z",
                new BatchStatsDto(100, 10, 12, 1, 0),
                List.of(new NormalizedJobV1Dto(
                        "greenhouse_acme_101",
                        "GREENHOUSE",
                        "acme",
                        "Acme",
                        "Software Engineer - New Grad",
                        List.of("Bengaluru, India"),
                        "Bengaluru, India",
                        "HYBRID",
                        false,
                        "https://boards.greenhouse.io/acme/jobs/101",
                        "https://boards.greenhouse.io/acme/jobs/101?gh_jid=101",
                        "2026-12-06",
                        "2027-01-15",
                        "Java Spring Boot role. CTC: 14 LPA.",
                        "OK",
                        List.of("CTC: 14 LPA"),
                        Map.of("rawJobId", "101"))));
    }

    @Test
    void rejectsMissingOrInvalidHmacSignatureWith401() throws Exception {
        byte[] body = objectMapper.writeValueAsBytes(sampleBatch("batch-invalid-sig"));
        String ts = String.valueOf(Instant.now().getEpochSecond());

        // Missing headers
        mockMvc.perform(post("/api/internal/v1/apply/discovery/batches")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        // Invalid signature
        mockMvc.perform(post("/api/internal/v1/apply/discovery/batches")
                        .header(InternalIngestionAuthFilter.HEADER_WORKER_ID, "worker-1")
                        .header(InternalIngestionAuthFilter.HEADER_TIMESTAMP, ts)
                        .header(InternalIngestionAuthFilter.HEADER_SIGNATURE, "0".repeat(64))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        // User JWT must NOT authorize internal worker endpoint
        mockMvc.perform(post("/api/internal/v1/apply/discovery/batches")
                        .header("Authorization", "Bearer " + userJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsExpiredOrFutureTimestampOutsideReplayWindowWith401() throws Exception {
        byte[] body = objectMapper.writeValueAsBytes(sampleBatch("batch-expired-ts"));
        String expiredTs = String.valueOf(Instant.now().getEpochSecond() - 600);
        String expiredSig = InternalIngestionAuthFilter.computeHmacSha256Hex(expiredTs, body, TEST_SECRET);

        mockMvc.perform(post("/api/internal/v1/apply/discovery/batches")
                        .header(InternalIngestionAuthFilter.HEADER_WORKER_ID, "worker-1")
                        .header(InternalIngestionAuthFilter.HEADER_TIMESTAMP, expiredTs)
                        .header(InternalIngestionAuthFilter.HEADER_SIGNATURE, expiredSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Request timestamp is outside the allowed replay window."));

        String futureTs = String.valueOf(Instant.now().getEpochSecond() + 600);
        String futureSig = InternalIngestionAuthFilter.computeHmacSha256Hex(futureTs, body, TEST_SECRET);

        mockMvc.perform(post("/api/internal/v1/apply/discovery/batches")
                        .header(InternalIngestionAuthFilter.HEADER_WORKER_ID, "worker-1")
                        .header(InternalIngestionAuthFilter.HEADER_TIMESTAMP, futureTs)
                        .header(InternalIngestionAuthFilter.HEADER_SIGNATURE, futureSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void acceptsValidHmacSignedBatchAndSupportsIdempotentReplay() throws Exception {
        String batchId = "batch-valid-001";
        byte[] body = objectMapper.writeValueAsBytes(sampleBatch(batchId));
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String sig = InternalIngestionAuthFilter.computeHmacSha256Hex(ts, body, TEST_SECRET);

        when(batchRunRepository.findByBatchId(batchId)).thenReturn(Optional.empty());
        when(jobRepository.findByCanonicalJobFingerprint(any())).thenReturn(Optional.empty());
        when(jobRepository.save(any(DiscoveredJob.class))).thenAnswer(inv -> inv.getArgument(0));
        when(batchRunRepository.save(any(DiscoveryBatchRun.class))).thenAnswer(inv -> {
            DiscoveryBatchRun run = inv.getArgument(0);
            run.setId(new ObjectId().toHexString());
            return run;
        });

        mockMvc.perform(post("/api/internal/v1/apply/discovery/batches")
                        .header(InternalIngestionAuthFilter.HEADER_WORKER_ID, "gcc-worker-1")
                        .header(InternalIngestionAuthFilter.HEADER_TIMESTAMP, ts)
                        .header(InternalIngestionAuthFilter.HEADER_SIGNATURE, sig)
                        .header(InternalIngestionAuthFilter.HEADER_IDEMPOTENCY_KEY, batchId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batchId").value(batchId))
                .andExpect(jsonPath("$.idempotentReplay").value(false))
                .andExpect(jsonPath("$.insertedCount").value(1))
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // Replay same batchId returns idempotentReplay=true
        DiscoveryBatchRun existingRun = new DiscoveryBatchRun();
        existingRun.setBatchId(batchId);
        existingRun.setInsertedCount(1);
        existingRun.setStatus(BatchRunStatus.COMPLETED);
        when(batchRunRepository.findByBatchId(batchId)).thenReturn(Optional.of(existingRun));

        mockMvc.perform(post("/api/internal/v1/apply/discovery/batches")
                        .header(InternalIngestionAuthFilter.HEADER_WORKER_ID, "gcc-worker-1")
                        .header(InternalIngestionAuthFilter.HEADER_TIMESTAMP, ts)
                        .header(InternalIngestionAuthFilter.HEADER_SIGNATURE, sig)
                        .header(InternalIngestionAuthFilter.HEADER_IDEMPOTENCY_KEY, batchId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true))
                .andExpect(jsonPath("$.insertedCount").value(1));
    }

    @Test
    void discoveryRunsEndpointRequiresJwtAndReturnsSummary() throws Exception {
        mockMvc.perform(get("/api/v1/apply/discovery/runs"))
                .andExpect(status().isUnauthorized());

        DiscoveryBatchRun run = new DiscoveryBatchRun();
        run.setId(new ObjectId().toHexString());
        run.setBatchId("scan-latest-1");
        run.setSchemaVersion("1.0");
        run.setWorkerId("gcc-worker-1");
        run.setSourceSystem("gcc-job-radar");
        run.setCompletedAt(Instant.parse("2026-12-07T06:04:00Z"));
        run.setCompaniesScanned(250);
        run.setInsertedCount(42);
        run.setUpdatedCount(15);
        run.setStatus(BatchRunStatus.COMPLETED);

        when(batchRunRepository.findAllByOrderByCompletedAtDesc(any(Pageable.class))).thenReturn(List.of(run));
        when(batchRunRepository.count()).thenReturn(1L);
        when(jobRepository.countByIsActiveTrue()).thenReturn(57L);

        mockMvc.perform(get("/api/v1/apply/discovery/runs")
                        .header("Authorization", "Bearer " + userJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeDiscoveredJobsCount").value(57))
                .andExpect(jsonPath("$.latestRun.batchId").value("scan-latest-1"))
                .andExpect(jsonPath("$.items[0].insertedCount").value(42));
    }

    @Test
    void mongoIndexInitializerRegistersDiscoveryIndexes() {
        MongoTemplate mongoTemplate = mock(MongoTemplate.class);
        IndexOperations ops = mock(IndexOperations.class);
        when(mongoTemplate.indexOps(any(Class.class))).thenReturn(ops);

        MongoIndexInitializer initializer = new MongoIndexInitializer(mongoTemplate, true, true);
        initializer.ensureIndexes();

        verify(mongoTemplate).indexOps(DiscoveredJob.class);
        verify(mongoTemplate).indexOps(DiscoveryBatchRun.class);

        ArgumentCaptor<Index> captor = ArgumentCaptor.forClass(Index.class);
        verify(ops, atLeastOnce()).createIndex(captor.capture());
        List<String> names = captor.getAllValues().stream()
                .map(i -> i.getIndexOptions().getString("name"))
                .toList();

        assertThat(names).contains(
                "idx_discovered_jobs_fingerprint_unique",
                "idx_discovered_jobs_active_ingested",
                "idx_discovered_jobs_provider",
                "idx_discovered_jobs_company_lower",
                "idx_discovered_jobs_deadline",
                "idx_discovery_batch_runs_batch_id_unique",
                "idx_discovery_batch_runs_completed_desc");
    }

    @Test
    void hmacSignatureHelperMatchesUtf8Bytes() {
        byte[] payload = "{\"batchId\":\"b1\"}".getBytes(StandardCharsets.UTF_8);
        String sig1 = InternalIngestionAuthFilter.computeHmacSha256Hex("1765123456", payload, TEST_SECRET);
        String sig2 = InternalIngestionAuthFilter.computeHmacSha256Hex("1765123456", payload, TEST_SECRET);
        assertThat(sig1).hasSize(64).isEqualTo(sig2);
    }
}
