package com.hirelens.apply.discovery.service;

import com.hirelens.apply.discovery.config.ApplyInternalProperties;
import com.hirelens.apply.discovery.dto.DiscoveryBatchIngestResponse;
import com.hirelens.apply.discovery.dto.DiscoveryBatchRunListResponse;
import com.hirelens.apply.discovery.dto.DiscoveryBatchRunListResponse.DiscoveryBatchRunSummary;
import com.hirelens.apply.discovery.dto.NormalizedJobBatchV1Request;
import com.hirelens.apply.discovery.dto.NormalizedJobBatchV1Request.BatchStatsDto;
import com.hirelens.apply.discovery.dto.NormalizedJobBatchV1Request.NormalizedJobV1Dto;
import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.model.DiscoveryBatchRun;
import com.hirelens.apply.discovery.model.DiscoveryBatchRun.BatchRunStatus;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.discovery.repository.DiscoveryBatchRunRepository;
import com.hirelens.apply.evaluation.service.UserJobEvaluationService;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.HashUtils;
import com.hirelens.common.util.PaginationUtils;
import com.hirelens.common.util.TextSanitizer;
import com.hirelens.resume.parser.ResumeLinkNormalizer;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class JobDiscoveryIngestionService {

    private static final Logger log = LoggerFactory.getLogger(JobDiscoveryIngestionService.class);

    public static final String SUPPORTED_SCHEMA_VERSION = "1.0";
    private static final int MAX_DESCRIPTION_CHARS = 30_000;
    private static final int MAX_SNIPPETS = 10;
    private static final int MAX_LOCATIONS = 20;
    private static final Set<String> VALID_WORKPLACE_TYPES = Set.of("REMOTE", "HYBRID", "ONSITE", "UNKNOWN");
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\x00-\\x1F\\x7F]+");

    private final DiscoveredJobRepository jobRepository;
    private final DiscoveryBatchRunRepository batchRunRepository;
    private final ApplyInternalProperties properties;
    private final UserJobEvaluationService userJobEvaluationService;

    @org.springframework.beans.factory.annotation.Autowired
    public JobDiscoveryIngestionService(
            DiscoveredJobRepository jobRepository,
            DiscoveryBatchRunRepository batchRunRepository,
            ApplyInternalProperties properties,
            @org.springframework.lang.Nullable UserJobEvaluationService userJobEvaluationService) {
        this.jobRepository = jobRepository;
        this.batchRunRepository = batchRunRepository;
        this.properties = properties;
        this.userJobEvaluationService = userJobEvaluationService;
    }

    public DiscoveryBatchIngestResponse ingestBatch(
            NormalizedJobBatchV1Request request,
            String workerId,
            String idempotencyKeyHeader) {
        if (request == null) {
            throw new HireLensException(ErrorCode.BAD_REQUEST, "Batch payload must not be null.");
        }
        if (!SUPPORTED_SCHEMA_VERSION.equals(request.schemaVersion().trim())) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Unsupported schemaVersion '" + request.schemaVersion() + "'. Expected '1.0'.");
        }

        String batchId = cleanLine(request.batchId(), 120);
        if (!StringUtils.hasText(batchId)) {
            throw new HireLensException(ErrorCode.VALIDATION_FAILED, "batchId must not be blank.");
        }

        if (StringUtils.hasText(idempotencyKeyHeader) && !batchId.equals(idempotencyKeyHeader.trim())) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Idempotency-Key header must match request batchId.");
        }

        int maxAllowed = Math.max(1, properties.getMaxBatchJobs());
        if (request.jobs().size() > maxAllowed) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Batch contains " + request.jobs().size() + " jobs; maximum allowed per request is " + maxAllowed + ".");
        }

        // Idempotent replay check: return existing summary without duplicating writes
        Optional<DiscoveryBatchRun> existingRun = batchRunRepository.findByBatchId(batchId);
        if (existingRun.isPresent()) {
            log.info("Replaying already-ingested discovery batch batchId={}", batchId);
            return DiscoveryBatchIngestResponse.from(existingRun.get(), true);
        }

        Instant now = Instant.now();
        int insertedCount = 0;
        int updatedCount = 0;
        int deduplicatedCount = 0;
        int rejectedValidationCount = 0;

        Set<String> seenFingerprintsInBatch = new HashSet<>();
        List<DiscoveredJob> upsertedJobs = new ArrayList<>();

        for (NormalizedJobV1Dto dto : request.jobs()) {
            if (dto == null) {
                rejectedValidationCount++;
                continue;
            }
            ValidatedJob validated = validateAndNormalizeJob(dto);
            if (validated == null) {
                rejectedValidationCount++;
                continue;
            }
            if (!seenFingerprintsInBatch.add(validated.fingerprint())) {
                deduplicatedCount++;
                continue;
            }

            UpsertOutcome outcome = upsertDiscoveredJob(validated, batchId, now);
            upsertedJobs.add(outcome.job());
            if (outcome.inserted()) {
                insertedCount++;
            } else {
                updatedCount++;
            }
        }

        BatchStatsDto stats = request.stats();
        int providerErrors = stats != null ? Math.max(0, stats.providerErrorCount()) : 0;
        BatchRunStatus status = (rejectedValidationCount > 0 || providerErrors > 0)
                ? BatchRunStatus.PARTIAL
                : BatchRunStatus.COMPLETED;

        DiscoveryBatchRun run = new DiscoveryBatchRun();
        run.setBatchId(batchId);
        run.setSchemaVersion(SUPPORTED_SCHEMA_VERSION);
        run.setWorkerId(cleanLine(workerId, 80));
        run.setSourceSystem(cleanLine(request.sourceSystem(), 80));
        run.setSourceCommit(cleanLine(request.sourceCommit(), 64));
        run.setStartedAt(parseInstantOrDefault(request.startedAt(), now));
        run.setCompletedAt(parseInstantOrDefault(request.completedAt(), now));
        run.setReceivedAt(now);
        if (stats != null) {
            run.setCompaniesScanned(Math.max(0, stats.companiesScanned()));
            run.setCompaniesSkippedDormant(Math.max(0, stats.companiesSkippedDormant()));
            run.setRawPostingsFetched(Math.max(0, stats.rawPostingsFetched()));
            run.setNormalizedPostingsEmitted(Math.max(0, stats.normalizedPostingsEmitted()));
            run.setProviderErrorCount(providerErrors);
        } else {
            run.setNormalizedPostingsEmitted(request.jobs().size());
        }
        run.setInsertedCount(insertedCount);
        run.setUpdatedCount(updatedCount);
        run.setDeduplicatedCount(deduplicatedCount);
        run.setRejectedValidationCount(rejectedValidationCount);
        run.setStatus(status);

        try {
            DiscoveryBatchRun saved = batchRunRepository.save(run);
            int evaluatedUsers = 0;
            if (userJobEvaluationService != null && !upsertedJobs.isEmpty()) {
                evaluatedUsers = userJobEvaluationService.evaluateJobsForAllProfiles(upsertedJobs, batchId);
            }
            log.info(
                    "Ingested discovery batch batchId={} workerId={} inserted={} updated={} dedup={} rejected={} evaluatedUsers={}",
                    batchId,
                    run.getWorkerId(),
                    insertedCount,
                    updatedCount,
                    deduplicatedCount,
                    rejectedValidationCount,
                    evaluatedUsers);
            return DiscoveryBatchIngestResponse.from(saved, false, evaluatedUsers);
        } catch (DuplicateKeyException ex) {
            DiscoveryBatchRun winner = batchRunRepository.findByBatchId(batchId)
                    .orElseThrow(() -> new HireLensException(
                            ErrorCode.CONFLICT, "Discovery batch already processed: " + batchId));
            return DiscoveryBatchIngestResponse.from(winner, true);
        }
    }

    public DiscoveryBatchRunListResponse listBatchRuns(int page, int size) {
        if (page < 0) {
            throw new HireLensException(ErrorCode.VALIDATION_FAILED, "Query parameter 'page' must be >= 0.");
        }
        if (page > PaginationUtils.MAX_PAGE) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Query parameter 'page' must not exceed " + PaginationUtils.MAX_PAGE + ".");
        }
        int clampedSize = PaginationUtils.clampSize(size);
        Pageable pageable = PageRequest.of(page, clampedSize, Sort.by(Sort.Direction.DESC, "completedAt"));

        List<DiscoveryBatchRunSummary> items = batchRunRepository.findAllByOrderByCompletedAtDesc(pageable).stream()
                .map(DiscoveryBatchRunSummary::from)
                .toList();
        long totalCount = batchRunRepository.count();
        long activeJobs = jobRepository.countByIsActiveTrue();

        DiscoveryBatchRunSummary latestRun;
        if (page == 0 && !items.isEmpty()) {
            latestRun = items.get(0);
        } else if (totalCount > 0) {
            List<DiscoveryBatchRun> top = batchRunRepository.findAllByOrderByCompletedAtDesc(
                    PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "completedAt")));
            latestRun = top.isEmpty() ? null : DiscoveryBatchRunSummary.from(top.get(0));
        } else {
            latestRun = null;
        }

        boolean hasMore = PaginationUtils.hasMore(page, clampedSize, totalCount);
        return new DiscoveryBatchRunListResponse(activeJobs, latestRun, items, totalCount, page, clampedSize, hasMore);
    }

    public static String computeCanonicalFingerprint(
            String normalizedCanonicalUrl,
            String provider,
            String companyLower,
            String externalId) {
        if (StringUtils.hasText(normalizedCanonicalUrl)) {
            String normalizedForKey = normalizedCanonicalUrl.trim().toLowerCase(Locale.ROOT);
            return HashUtils.sha256Hex("url:" + normalizedForKey);
        }
        return HashUtils.sha256Hex("ext:" + provider + "|" + companyLower + "|" + externalId);
    }

    private UpsertOutcome upsertDiscoveredJob(ValidatedJob validated, String batchId, Instant now) {
        Optional<DiscoveredJob> existingOpt = jobRepository.findByCanonicalJobFingerprint(validated.fingerprint());
        if (existingOpt.isPresent()) {
            DiscoveredJob existing = existingOpt.get();
            applyJobFields(existing, validated, batchId, now);
            return new UpsertOutcome(jobRepository.save(existing), false);
        }

        DiscoveredJob created = new DiscoveredJob();
        created.setCanonicalJobFingerprint(validated.fingerprint());
        created.setFirstSeenAt(now);
        applyJobFields(created, validated, batchId, now);

        try {
            return new UpsertOutcome(jobRepository.save(created), true);
        } catch (DuplicateKeyException ex) {
            DiscoveredJob existing = jobRepository.findByCanonicalJobFingerprint(validated.fingerprint())
                    .orElseThrow(() -> ex);
            applyJobFields(existing, validated, batchId, now);
            return new UpsertOutcome(jobRepository.save(existing), false);
        }
    }

    private record UpsertOutcome(DiscoveredJob job, boolean inserted) {
    }

    private void applyJobFields(DiscoveredJob target, ValidatedJob v, String batchId, Instant now) {
        target.setExternalId(v.externalId());
        target.setProvider(v.provider());
        target.setBoardToken(v.boardToken());
        target.setCompany(v.company());
        target.setCompanyLower(v.companyLower());
        target.setTitle(v.title());
        target.setLocations(v.locations());
        target.setLocationRaw(v.locationRaw());
        target.setWorkplaceType(v.workplaceType());
        target.setRemoteClaimed(v.isRemoteClaimed());
        target.setCanonicalApplyUrl(v.canonicalApplyUrl());
        target.setRawApplyUrl(v.rawApplyUrl());
        target.setPublishedAt(v.publishedAt());
        target.setApplicationDeadline(v.applicationDeadline());
        if (StringUtils.hasText(v.descriptionText()) || !StringUtils.hasText(target.getDescriptionText())) {
            target.setDescriptionText(v.descriptionText());
            target.setDescriptionFetchStatus(v.descriptionFetchStatus());
        }
        if (!v.compensationRawSnippets().isEmpty() || target.getCompensationRawSnippets().isEmpty()) {
            target.setCompensationRawSnippets(v.compensationRawSnippets());
        }
        target.setSourceMetadata(v.sourceMetadata());
        target.setActive(true);
        target.setLastSeenAt(now);
        target.setIngestedAt(now);
        target.setLastBatchId(batchId);
    }

    private ValidatedJob validateAndNormalizeJob(NormalizedJobV1Dto dto) {
        String company = cleanLine(dto.company(), 200);
        String title = cleanLine(dto.title(), 300);
        String provider = cleanLine(dto.provider(), 60);
        if (!StringUtils.hasText(company) || !StringUtils.hasText(title) || !StringUtils.hasText(provider)) {
            return null;
        }

        Optional<String> canonicalUrlOpt = ResumeLinkNormalizer.normalizeAndValidate(dto.canonicalApplyUrl());
        Optional<String> rawUrlOpt = ResumeLinkNormalizer.normalizeAndValidate(dto.rawApplyUrl());
        String canonicalUrl = canonicalUrlOpt.orElse(rawUrlOpt.orElse(null));
        String rawUrl = rawUrlOpt.orElse(canonicalUrl);
        if (!StringUtils.hasText(canonicalUrl)) {
            return null;
        }

        String normalizedProvider = provider.toUpperCase(Locale.ROOT);
        String companyLower = company.toLowerCase(Locale.ROOT);
        String externalId = cleanLine(dto.externalId(), 200);
        if (!StringUtils.hasText(externalId)) {
            externalId = normalizedProvider.toLowerCase(Locale.ROOT) + "_" + HashUtils.sha256Hex(canonicalUrl).substring(0, 16);
        }

        String fingerprint = computeCanonicalFingerprint(canonicalUrl, normalizedProvider, companyLower, externalId);

        String locationRaw = cleanLine(dto.locationRaw(), 250);
        List<String> locations = sanitizeList(dto.locations(), MAX_LOCATIONS, 120);
        if (locations.isEmpty() && StringUtils.hasText(locationRaw)) {
            locations = List.of(locationRaw);
        }
        if (!StringUtils.hasText(locationRaw) && !locations.isEmpty()) {
            locationRaw = String.join(", ", locations);
        }

        String workplaceType = cleanLine(dto.workplaceType(), 30);
        if (workplaceType == null || !VALID_WORKPLACE_TYPES.contains(workplaceType.toUpperCase(Locale.ROOT))) {
            workplaceType = "UNKNOWN";
        } else {
            workplaceType = workplaceType.toUpperCase(Locale.ROOT);
        }

        String descriptionText = dto.descriptionText() == null
                ? ""
                : TextSanitizer.normalizeExtractedText(dto.descriptionText());
        if (descriptionText.length() > MAX_DESCRIPTION_CHARS) {
            descriptionText = descriptionText.substring(0, MAX_DESCRIPTION_CHARS).trim();
        }

        String fetchStatus = cleanLine(dto.descriptionFetchStatus(), 40);
        if (!StringUtils.hasText(fetchStatus)) {
            fetchStatus = descriptionText.isEmpty() ? "SKIPPED" : "OK";
        }

        List<String> compSnippets = sanitizeList(dto.compensationRawSnippets(), MAX_SNIPPETS, 180);
        Map<String, Object> safeMeta = sanitizeMetadata(dto.sourceMetadata());

        return new ValidatedJob(
                fingerprint,
                externalId,
                normalizedProvider,
                cleanLine(dto.boardToken(), 150),
                company,
                companyLower,
                title,
                locations,
                locationRaw,
                workplaceType,
                Boolean.TRUE.equals(dto.isRemoteClaimed()),
                canonicalUrl,
                rawUrl,
                cleanLine(dto.publishedAt(), 40),
                cleanLine(dto.applicationDeadline(), 40),
                descriptionText,
                fetchStatus,
                compSnippets,
                safeMeta);
    }

    private static List<String> sanitizeList(List<String> raw, int maxItems, int maxLen) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        List<String> out = new ArrayList<>();
        for (String item : raw) {
            String cleaned = cleanLine(item, maxLen);
            if (cleaned != null && seen.add(cleaned.toLowerCase(Locale.ROOT))) {
                out.add(cleaned);
                if (out.size() >= maxItems) {
                    break;
                }
            }
        }
        return List.copyOf(out);
    }

    private static Map<String, Object> sanitizeMetadata(Map<String, Object> raw) {
        if (raw == null || raw.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> safe = new LinkedHashMap<>();
        int count = 0;
        for (Map.Entry<String, Object> entry : raw.entrySet()) {
            if (count >= 20) {
                break;
            }
            String key = cleanLine(entry.getKey(), 60);
            if (key == null || entry.getValue() == null) {
                continue;
            }
            Object val = entry.getValue();
            if (val instanceof String s) {
                String cleanedVal = cleanLine(s, 200);
                if (cleanedVal != null) {
                    safe.put(key, cleanedVal);
                    count++;
                }
            } else if (val instanceof Number || val instanceof Boolean) {
                safe.put(key, val);
                count++;
            }
        }
        return safe;
    }

    private static String cleanLine(String raw, int maxLen) {
        if (raw == null) {
            return null;
        }
        String cleaned = CONTROL_CHARS.matcher(raw).replaceAll(" ").replaceAll("\\s+", " ").trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() > maxLen ? cleaned.substring(0, maxLen).trim() : cleaned;
    }

    private static Instant parseInstantOrDefault(String iso, Instant fallback) {
        if (!StringUtils.hasText(iso)) {
            return fallback;
        }
        try {
            return Instant.parse(iso.trim());
        } catch (DateTimeParseException ex) {
            return fallback;
        }
    }

    private record ValidatedJob(
            String fingerprint,
            String externalId,
            String provider,
            String boardToken,
            String company,
            String companyLower,
            String title,
            List<String> locations,
            String locationRaw,
            String workplaceType,
            boolean isRemoteClaimed,
            String canonicalApplyUrl,
            String rawApplyUrl,
            String publishedAt,
            String applicationDeadline,
            String descriptionText,
            String descriptionFetchStatus,
            List<String> compensationRawSnippets,
            Map<String, Object> sourceMetadata) {
    }
}
