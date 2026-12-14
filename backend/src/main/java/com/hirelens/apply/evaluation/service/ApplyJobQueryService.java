package com.hirelens.apply.evaluation.service;

import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.evaluation.dto.ApplyJobListResponse;
import com.hirelens.apply.evaluation.dto.ApplyJobSummaryResponse;
import com.hirelens.apply.evaluation.dto.UserJobEvaluationDetailResponse;
import com.hirelens.apply.evaluation.model.ApplyJobTab;
import com.hirelens.apply.evaluation.model.EligibilityStatus;
import com.hirelens.apply.evaluation.model.JobWorkflowStatus;
import com.hirelens.apply.evaluation.model.SalaryClassification;
import com.hirelens.apply.evaluation.model.UserJobEvaluation;
import com.hirelens.apply.evaluation.repository.UserJobEvaluationRepository;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.PaginationUtils;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

/**
 * Bounded MongoDB query, inspection, and workflow triage service for the HireLens Apply
 * Job Radar & Shortlist dashboard. Strictly scoped to the authenticated user via {@link OwnerContext}.
 */
@Service
public class ApplyJobQueryService {

    private static final int MAX_SEARCH_LENGTH = 120;

    private final MongoTemplate mongoTemplate;
    private final UserJobEvaluationRepository evaluationRepository;
    private final DiscoveredJobRepository discoveredJobRepository;
    private final OwnerContext ownerContext;

    public ApplyJobQueryService(
            MongoTemplate mongoTemplate,
            UserJobEvaluationRepository evaluationRepository,
            DiscoveredJobRepository discoveredJobRepository,
            OwnerContext ownerContext) {
        this.mongoTemplate = mongoTemplate;
        this.evaluationRepository = evaluationRepository;
        this.discoveredJobRepository = discoveredJobRepository;
        this.ownerContext = ownerContext;
    }

    public ApplyJobListResponse listJobs(
            ApplyJobTab tab,
            EligibilityStatus eligibilityStatus,
            SalaryClassification salaryClassification,
            String workplaceType,
            Integer minFitScore,
            String provider,
            String search,
            int page,
            int size) {
        validatePaginationAndFilters(page, minFitScore, search);

        String ownerId = ownerContext.getCurrentOwnerId();
        int clampedSize = PaginationUtils.clampSize(size);
        ApplyJobTab effectiveTab = tab == null ? ApplyJobTab.ALL : tab;

        Criteria combined = buildFilterCriteria(
                ownerId,
                effectiveTab,
                eligibilityStatus,
                salaryClassification,
                workplaceType,
                minFitScore,
                provider,
                search);

        Query countQuery = new Query(combined);
        long totalCount = mongoTemplate.count(countQuery, UserJobEvaluation.class);

        Query pageQuery = new Query(combined)
                .with(Sort.by(
                        Sort.Order.desc("fitScore"),
                        Sort.Order.desc("evaluatedAt"),
                        Sort.Order.desc("_id")))
                .skip((long) page * clampedSize)
                .limit(clampedSize);

        List<ApplyJobSummaryResponse> items = mongoTemplate.find(pageQuery, UserJobEvaluation.class)
                .stream()
                .map(ApplyJobSummaryResponse::from)
                .toList();

        Map<ApplyJobTab, Long> countsByTab = computeCountsByTab(ownerId);

        return new ApplyJobListResponse(
                items,
                totalCount,
                page,
                clampedSize,
                PaginationUtils.hasMore(page, clampedSize, totalCount),
                countsByTab);
    }

    public UserJobEvaluationDetailResponse getJobDetail(String jobId) {
        String normalizedJobId = requireValidJobId(jobId);
        String ownerId = ownerContext.getCurrentOwnerId();

        UserJobEvaluation eval = evaluationRepository.findByOwnerIdAndJobId(ownerId, normalizedJobId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Evaluated job not found for jobId: " + normalizedJobId));

        DiscoveredJob job = discoveredJobRepository.findById(normalizedJobId).orElse(null);
        return UserJobEvaluationDetailResponse.from(eval, job);
    }

    public ApplyJobSummaryResponse shortlistJob(String jobId) {
        return transitionWorkflowStatus(jobId, JobWorkflowStatus.SHORTLISTED);
    }

    public ApplyJobSummaryResponse dismissJob(String jobId) {
        return transitionWorkflowStatus(jobId, JobWorkflowStatus.DISMISSED);
    }

    public ApplyJobSummaryResponse restoreJob(String jobId) {
        return transitionWorkflowStatus(jobId, JobWorkflowStatus.EVALUATED);
    }

    private ApplyJobSummaryResponse transitionWorkflowStatus(String jobId, JobWorkflowStatus targetStatus) {
        String normalizedJobId = requireValidJobId(jobId);
        String ownerId = ownerContext.getCurrentOwnerId();

        UserJobEvaluation eval = evaluationRepository.findByOwnerIdAndJobId(ownerId, normalizedJobId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Evaluated job not found for jobId: " + normalizedJobId));

        eval.setWorkflowStatus(targetStatus);
        eval.setUpdatedAt(Instant.now());
        UserJobEvaluation saved = evaluationRepository.save(eval);
        return ApplyJobSummaryResponse.from(saved);
    }

    private Map<ApplyJobTab, Long> computeCountsByTab(String ownerId) {
        Map<ApplyJobTab, Long> counts = new EnumMap<>(ApplyJobTab.class);
        for (ApplyJobTab bucket : ApplyJobTab.values()) {
            Criteria bucketCriteria = buildTabCriteria(ownerId, bucket);
            long count = mongoTemplate.count(new Query(bucketCriteria), UserJobEvaluation.class);
            counts.put(bucket, count);
        }
        return counts;
    }

    static Criteria buildTabCriteria(String ownerId, ApplyJobTab tab) {
        List<Criteria> parts = new ArrayList<>();
        parts.add(Criteria.where("ownerId").is(ownerId));
        Criteria tabConstraint = tabConstraint(tab);
        if (tabConstraint != null) {
            parts.add(tabConstraint);
        }
        return combineAnd(parts);
    }

    static Criteria buildFilterCriteria(
            String ownerId,
            ApplyJobTab tab,
            EligibilityStatus eligibilityStatus,
            SalaryClassification salaryClassification,
            String workplaceType,
            Integer minFitScore,
            String provider,
            String search) {
        List<Criteria> parts = new ArrayList<>();
        parts.add(Criteria.where("ownerId").is(ownerId));

        Criteria tabConstraint = tabConstraint(tab);
        if (tabConstraint != null) {
            parts.add(tabConstraint);
        }
        if (eligibilityStatus != null) {
            parts.add(Criteria.where("eligibilityStatus").is(eligibilityStatus));
        }
        if (salaryClassification != null) {
            parts.add(Criteria.where("salaryClassification").is(salaryClassification));
        }
        if (workplaceType != null && !workplaceType.isBlank()) {
            parts.add(Criteria.where("workplaceType").is(workplaceType.trim().toUpperCase(Locale.ROOT)));
        }
        if (minFitScore != null) {
            parts.add(Criteria.where("fitScore").gte(minFitScore));
        }
        if (provider != null && !provider.isBlank()) {
            parts.add(Criteria.where("provider").regex("^" + Pattern.quote(provider.trim()) + "$", "i"));
        }
        if (search != null && !search.isBlank()) {
            String escaped = Pattern.quote(search.trim());
            parts.add(new Criteria().orOperator(
                    Criteria.where("title").regex(escaped, "i"),
                    Criteria.where("company").regex(escaped, "i")));
        }

        return combineAnd(parts);
    }

    private static Criteria tabConstraint(ApplyJobTab tab) {
        if (tab == null || tab == ApplyJobTab.ALL) {
            return null;
        }
        return switch (tab) {
            case QUALIFIED_10LPA_PLUS -> new Criteria().andOperator(
                    Criteria.where("workflowStatus").ne(JobWorkflowStatus.DISMISSED),
                    Criteria.where("eligibilityStatus").ne(EligibilityStatus.INELIGIBLE),
                    Criteria.where("salaryClassification").is(SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM));
            case RANGE_OVERLAPS_10LPA -> new Criteria().andOperator(
                    Criteria.where("workflowStatus").ne(JobWorkflowStatus.DISMISSED),
                    Criteria.where("eligibilityStatus").ne(EligibilityStatus.INELIGIBLE),
                    Criteria.where("salaryClassification").is(SalaryClassification.RANGE_OVERLAPS_MINIMUM));
            case UNDISCLOSED_REVIEW -> new Criteria().andOperator(
                    Criteria.where("workflowStatus").ne(JobWorkflowStatus.DISMISSED),
                    Criteria.where("eligibilityStatus").ne(EligibilityStatus.INELIGIBLE),
                    Criteria.where("salaryClassification").is(SalaryClassification.UNDISCLOSED));
            case SHORTLISTED -> Criteria.where("workflowStatus").is(JobWorkflowStatus.SHORTLISTED);
            case DISMISSED_OR_FILTERED -> new Criteria().orOperator(
                    Criteria.where("workflowStatus").is(JobWorkflowStatus.DISMISSED),
                    Criteria.where("eligibilityStatus").is(EligibilityStatus.INELIGIBLE),
                    Criteria.where("salaryClassification").in(
                            SalaryClassification.BELOW_MINIMUM,
                            SalaryClassification.CONFLICTING_OR_UNVERIFIED));
            case ALL -> null;
        };
    }

    private static Criteria combineAnd(List<Criteria> parts) {
        if (parts.size() == 1) {
            return parts.get(0);
        }
        return new Criteria().andOperator(parts.toArray(new Criteria[0]));
    }

    private static void validatePaginationAndFilters(int page, Integer minFitScore, String search) {
        if (page < 0) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Query parameter 'page' must be greater than or equal to 0.");
        }
        if (page > PaginationUtils.MAX_PAGE) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Query parameter 'page' must not exceed " + PaginationUtils.MAX_PAGE + ".");
        }
        if (minFitScore != null && (minFitScore < 0 || minFitScore > 100)) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Query parameter 'minFitScore' must be between 0 and 100.");
        }
        if (search != null && search.trim().length() > MAX_SEARCH_LENGTH) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Query parameter 'search' must not exceed " + MAX_SEARCH_LENGTH + " characters.");
        }
    }

    private static String requireValidJobId(String jobId) {
        if (jobId == null || !ObjectId.isValid(jobId.trim())) {
            throw new HireLensException(
                    ErrorCode.INVALID_IDENTIFIER,
                    "Invalid job id format: '" + jobId + "'. Expected a 24-character hex identifier.");
        }
        return jobId.trim();
    }
}
