package com.hirelens.apply.evaluation.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.evaluation.dto.RecomputeEvaluationsResponse;
import com.hirelens.apply.evaluation.dto.UserJobEvaluationDetailResponse;
import com.hirelens.apply.evaluation.model.EligibilityStatus;
import com.hirelens.apply.evaluation.model.JobWorkflowStatus;
import com.hirelens.apply.evaluation.model.SalaryClassification;
import com.hirelens.apply.evaluation.model.UserJobEvaluation;
import com.hirelens.apply.evaluation.repository.UserJobEvaluationRepository;
import com.hirelens.apply.evaluation.service.EligibilityEvaluatorService.EligibilityEvaluationResult;
import com.hirelens.apply.evaluation.service.JobFitScoringService.JobFitResult;
import com.hirelens.apply.evaluation.service.SalaryClassificationService.SalaryEvaluationResult;
import com.hirelens.apply.events.model.ApplyStreamEventType;
import com.hirelens.apply.events.service.ApplyEventBroker;
import com.hirelens.apply.notification.service.ApplyNotificationService;
import com.hirelens.apply.profile.model.CandidateProfile;
import com.hirelens.apply.profile.model.EligibilityPolicy;
import com.hirelens.apply.profile.repository.CandidateProfileRepository;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.HashUtils;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

@Service
public class UserJobEvaluationService {

    private final UserJobEvaluationRepository evaluationRepository;
    private final DiscoveredJobRepository discoveredJobRepository;
    private final CandidateProfileRepository candidateProfileRepository;
    private final SalaryClassificationService salaryClassificationService;
    private final EligibilityEvaluatorService eligibilityEvaluatorService;
    private final JobFitScoringService jobFitScoringService;
    private final OwnerContext ownerContext;
    private final ObjectMapper objectMapper;
    private final ApplyEventBroker eventBroker;
    private final ApplyNotificationService notificationService;

    public UserJobEvaluationService(
            UserJobEvaluationRepository evaluationRepository,
            DiscoveredJobRepository discoveredJobRepository,
            CandidateProfileRepository candidateProfileRepository,
            SalaryClassificationService salaryClassificationService,
            EligibilityEvaluatorService eligibilityEvaluatorService,
            JobFitScoringService jobFitScoringService,
            OwnerContext ownerContext,
            ObjectMapper objectMapper) {
        this(
                evaluationRepository,
                discoveredJobRepository,
                candidateProfileRepository,
                salaryClassificationService,
                eligibilityEvaluatorService,
                jobFitScoringService,
                ownerContext,
                objectMapper,
                null,
                null);
    }

    @Autowired
    public UserJobEvaluationService(
            UserJobEvaluationRepository evaluationRepository,
            DiscoveredJobRepository discoveredJobRepository,
            CandidateProfileRepository candidateProfileRepository,
            SalaryClassificationService salaryClassificationService,
            EligibilityEvaluatorService eligibilityEvaluatorService,
            JobFitScoringService jobFitScoringService,
            OwnerContext ownerContext,
            ObjectMapper objectMapper,
            @Nullable ApplyEventBroker eventBroker,
            @Nullable ApplyNotificationService notificationService) {
        this.evaluationRepository = evaluationRepository;
        this.discoveredJobRepository = discoveredJobRepository;
        this.candidateProfileRepository = candidateProfileRepository;
        this.salaryClassificationService = salaryClassificationService;
        this.eligibilityEvaluatorService = eligibilityEvaluatorService;
        this.jobFitScoringService = jobFitScoringService;
        this.ownerContext = ownerContext;
        this.objectMapper = objectMapper;
        this.eventBroker = eventBroker;
        this.notificationService = notificationService;
    }

    /**
     * Recomputes deterministic evaluations for the current authenticated user across all active
     * discovered jobs while preserving any existing SHORTLISTED or DISMISSED workflow status.
     */
    public RecomputeEvaluationsResponse recomputeForCurrentUser() {
        String ownerId = ownerContext.getCurrentOwnerId();
        CandidateProfile profile = candidateProfileRepository.findByOwnerId(ownerId)
                .orElseGet(() -> new CandidateProfile(ownerId));
        EligibilityPolicy policy = profile.getEligibilityPolicy();
        String policyHash = computePolicyVersionHash(policy);

        List<DiscoveredJob> activeJobs = discoveredJobRepository.findByIsActiveTrue();
        Instant now = Instant.now();

        Map<EligibilityStatus, Integer> eligibilityCounts = new EnumMap<>(EligibilityStatus.class);
        for (EligibilityStatus s : EligibilityStatus.values()) {
            eligibilityCounts.put(s, 0);
        }
        Map<SalaryClassification, Integer> salaryCounts = new EnumMap<>(SalaryClassification.class);
        for (SalaryClassification c : SalaryClassification.values()) {
            salaryCounts.put(c, 0);
        }

        for (DiscoveredJob job : activeJobs) {
            UserJobEvaluation saved = evaluateAndUpsert(ownerId, policy, policyHash, job, now);
            eligibilityCounts.merge(saved.getEligibilityStatus(), 1, Integer::sum);
            salaryCounts.merge(saved.getSalaryClassification(), 1, Integer::sum);
        }

        if (eventBroker != null) {
            eventBroker.publish(
                    ownerId,
                    ApplyStreamEventType.EVALUATIONS_UPDATED,
                    "Recomputed evaluations for " + activeJobs.size() + " active job(s).",
                    Map.of("evaluatedJobsCount", activeJobs.size(), "policyHash", policyHash));
        }

        return new RecomputeEvaluationsResponse(
                activeJobs.size(),
                policyHash,
                eligibilityCounts,
                salaryCounts,
                now);
    }

    /**
     * Automatically evaluates a list of newly inserted or updated discovered jobs for all users
     * with an existing {@link CandidateProfile}. Returns the number of users evaluated.
     */
    public int evaluateJobsForAllProfiles(List<DiscoveredJob> touchedJobs) {
        return evaluateJobsForAllProfiles(touchedJobs, null);
    }

    /**
     * Automatically evaluates a batch of discovered jobs for all users with an existing
     * {@link CandidateProfile}, publishing SSE progress updates and deduplicated digest alerts.
     */
    public int evaluateJobsForAllProfiles(List<DiscoveredJob> touchedJobs, @Nullable String batchId) {
        if (touchedJobs == null || touchedJobs.isEmpty()) {
            return 0;
        }
        List<CandidateProfile> profiles = candidateProfileRepository.findAll();
        if (profiles == null || profiles.isEmpty()) {
            return 0;
        }

        Instant now = Instant.now();
        int evaluatedUsers = 0;
        for (CandidateProfile profile : profiles) {
            if (profile == null || profile.getOwnerId() == null || profile.getOwnerId().isBlank()) {
                continue;
            }
            String ownerId = profile.getOwnerId();
            EligibilityPolicy policy = profile.getEligibilityPolicy();
            String policyHash = computePolicyVersionHash(policy);
            List<UserJobEvaluation> evaluatedForUser = new ArrayList<>();
            for (DiscoveredJob job : touchedJobs) {
                if (job != null && job.getId() != null && job.isActive()) {
                    evaluatedForUser.add(evaluateAndUpsert(ownerId, policy, policyHash, job, now));
                }
            }
            if (!evaluatedForUser.isEmpty()) {
                if (eventBroker != null) {
                    if (batchId != null && !batchId.isBlank()) {
                        eventBroker.publish(
                                ownerId,
                                ApplyStreamEventType.DISCOVERY_BATCH_INGESTED,
                                "Discovery batch " + batchId + " ingested with " + evaluatedForUser.size() + " active job(s).",
                                Map.of("batchId", batchId, "jobCount", evaluatedForUser.size()));
                    }
                    eventBroker.publish(
                            ownerId,
                            ApplyStreamEventType.EVALUATIONS_UPDATED,
                            "Evaluated " + evaluatedForUser.size() + " discovered job(s) against your policy.",
                            Map.of("evaluatedCount", evaluatedForUser.size(), "batchId", batchId == null ? "" : batchId));
                }
                if (notificationService != null) {
                    notificationService.generateDigestForEvaluations(profile, batchId, evaluatedForUser, now);
                }
            }
            evaluatedUsers++;
        }
        return evaluatedUsers;
    }

    /**
     * Synchronously evaluates a single discovered job for a specific authenticated owner
     * (used when a job is extracted live from the browser extension).
     */
    public UserJobEvaluation evaluateSingleJobForOwner(String ownerId, DiscoveredJob job) {
        CandidateProfile profile = candidateProfileRepository.findByOwnerId(ownerId)
                .orElseGet(() -> new CandidateProfile(ownerId));
        EligibilityPolicy policy = profile.getEligibilityPolicy();
        String policyHash = computePolicyVersionHash(policy);
        return evaluateAndUpsert(ownerId, policy, policyHash, job, Instant.now());
    }

    public UserJobEvaluationDetailResponse getEvaluationForJob(String jobId) {
        if (jobId == null || !ObjectId.isValid(jobId.trim())) {
            throw new HireLensException(
                    ErrorCode.INVALID_IDENTIFIER,
                    "Invalid job id format: '" + jobId + "'. Expected a 24-character hex identifier.");
        }
        String normalizedJobId = jobId.trim();
        String ownerId = ownerContext.getCurrentOwnerId();

        UserJobEvaluation eval = evaluationRepository.findByOwnerIdAndJobId(ownerId, normalizedJobId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Job evaluation not found for jobId: " + normalizedJobId));

        DiscoveredJob job = discoveredJobRepository.findById(normalizedJobId).orElse(null);
        return UserJobEvaluationDetailResponse.from(eval, job);
    }

    public String computePolicyVersionHash(EligibilityPolicy policy) {
        EligibilityPolicy effective = policy == null ? new EligibilityPolicy() : policy;
        try {
            return HashUtils.sha256Hex(objectMapper.writeValueAsString(effective));
        } catch (JsonProcessingException ex) {
            return HashUtils.sha256Hex(effective.toString());
        }
    }

    private UserJobEvaluation evaluateAndUpsert(
            String ownerId,
            EligibilityPolicy policy,
            String policyHash,
            DiscoveredJob job,
            Instant now) {
        SalaryEvaluationResult salaryRes = salaryClassificationService.classify(
                job, policy.getMinTargetCompensationInrLpa());
        EligibilityEvaluationResult eligRes = eligibilityEvaluatorService.evaluate(job, policy);
        JobFitResult fitRes = jobFitScoringService.score(job, policy, salaryRes.classification());

        Optional<UserJobEvaluation> existingOpt = evaluationRepository.findByOwnerIdAndJobId(ownerId, job.getId());
        UserJobEvaluation entity = existingOpt.orElseGet(UserJobEvaluation::new);

        // Preserve user triage decisions (SHORTLISTED / DISMISSED) across re-evaluations!
        JobWorkflowStatus preservedStatus = existingOpt
                .map(UserJobEvaluation::getWorkflowStatus)
                .filter(s -> s == JobWorkflowStatus.SHORTLISTED || s == JobWorkflowStatus.DISMISSED)
                .orElse(JobWorkflowStatus.EVALUATED);

        applyEvaluationFields(entity, ownerId, job, preservedStatus, eligRes, salaryRes, fitRes, policyHash, now);

        try {
            return evaluationRepository.save(entity);
        } catch (DuplicateKeyException ex) {
            UserJobEvaluation existing = evaluationRepository.findByOwnerIdAndJobId(ownerId, job.getId())
                    .orElseThrow(() -> ex);
            JobWorkflowStatus existingStatus = existing.getWorkflowStatus() == JobWorkflowStatus.SHORTLISTED
                    || existing.getWorkflowStatus() == JobWorkflowStatus.DISMISSED
                    ? existing.getWorkflowStatus()
                    : JobWorkflowStatus.EVALUATED;
            applyEvaluationFields(existing, ownerId, job, existingStatus, eligRes, salaryRes, fitRes, policyHash, now);
            return evaluationRepository.save(existing);
        }
    }

    private static void applyEvaluationFields(
            UserJobEvaluation target,
            String ownerId,
            DiscoveredJob job,
            JobWorkflowStatus workflowStatus,
            EligibilityEvaluationResult eligRes,
            SalaryEvaluationResult salaryRes,
            JobFitResult fitRes,
            String policyHash,
            Instant now) {
        target.setOwnerId(ownerId);
        target.setJobId(job.getId());
        target.setCanonicalJobFingerprint(job.getCanonicalJobFingerprint());

        target.setCompany(job.getCompany());
        target.setTitle(job.getTitle());
        target.setLocations(job.getLocations());
        target.setWorkplaceType(job.getWorkplaceType());
        target.setRemoteClaimed(job.isRemoteClaimed());
        target.setProvider(job.getProvider());
        target.setCanonicalApplyUrl(job.getCanonicalApplyUrl());
        target.setPublishedAt(job.getPublishedAt());
        target.setApplicationDeadline(job.getApplicationDeadline());
        target.setJobIsActive(job.isActive());

        target.setWorkflowStatus(workflowStatus);
        target.setEligibilityStatus(eligRes.status());
        target.setEligibilityReasons(eligRes.reasons());

        target.setSalaryClassification(salaryRes.classification());
        target.setParsedMinInrLpa(salaryRes.parsedMinInrLpa());
        target.setParsedMaxInrLpa(salaryRes.parsedMaxInrLpa());
        target.setSalaryEvidenceSnippets(salaryRes.evidenceSnippets());
        target.setSalaryExplanation(salaryRes.explanation());

        target.setFitScore(fitRes.fitScore());
        target.setMatchedCoreSkills(fitRes.matchedCoreSkills());
        target.setMatchedAdjacentSkills(fitRes.matchedAdjacentSkills());
        target.setMissingSkills(fitRes.missingSkills());
        target.setFitReasons(fitRes.fitReasons());

        target.setPolicyVersionHash(policyHash);
        target.setEvaluatedAt(now);
        target.setUpdatedAt(now);
    }
}
