package com.hirelens.apply.evaluation.dto;

import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.evaluation.model.EligibilityReason;
import com.hirelens.apply.evaluation.model.EligibilityStatus;
import com.hirelens.apply.evaluation.model.JobWorkflowStatus;
import com.hirelens.apply.evaluation.model.SalaryClassification;
import com.hirelens.apply.evaluation.model.UserJobEvaluation;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public record UserJobEvaluationDetailResponse(
        String id,
        String jobId,
        String canonicalJobFingerprint,
        String company,
        String title,
        List<String> locations,
        String locationRaw,
        String workplaceType,
        boolean isRemoteClaimed,
        String provider,
        String canonicalApplyUrl,
        String rawApplyUrl,
        String publishedAt,
        String applicationDeadline,
        boolean jobIsActive,
        String descriptionText,
        String descriptionFetchStatus,
        List<String> compensationRawSnippets,
        Map<String, Object> sourceMetadata,
        JobWorkflowStatus workflowStatus,
        EligibilityStatus eligibilityStatus,
        List<EligibilityReason> eligibilityReasons,
        SalaryClassification salaryClassification,
        Double parsedMinInrLpa,
        Double parsedMaxInrLpa,
        List<String> salaryEvidenceSnippets,
        String salaryExplanation,
        int fitScore,
        List<String> matchedCoreSkills,
        List<String> matchedAdjacentSkills,
        List<String> missingSkills,
        List<String> fitReasons,
        String policyVersionHash,
        Instant evaluatedAt,
        Instant updatedAt) {

    public static UserJobEvaluationDetailResponse from(UserJobEvaluation eval, DiscoveredJob job) {
        return new UserJobEvaluationDetailResponse(
                eval.getId(),
                eval.getJobId(),
                eval.getCanonicalJobFingerprint(),
                eval.getCompany(),
                eval.getTitle(),
                eval.getLocations() == null ? List.of() : List.copyOf(eval.getLocations()),
                job != null ? job.getLocationRaw() : null,
                eval.getWorkplaceType(),
                eval.isRemoteClaimed(),
                eval.getProvider(),
                eval.getCanonicalApplyUrl(),
                job != null ? job.getRawApplyUrl() : null,
                eval.getPublishedAt(),
                eval.getApplicationDeadline(),
                eval.isJobIsActive(),
                job != null ? job.getDescriptionText() : null,
                job != null ? job.getDescriptionFetchStatus() : null,
                job != null && job.getCompensationRawSnippets() != null
                        ? List.copyOf(job.getCompensationRawSnippets())
                        : List.of(),
                job != null && job.getSourceMetadata() != null
                        ? Map.copyOf(job.getSourceMetadata())
                        : Map.of(),
                eval.getWorkflowStatus(),
                eval.getEligibilityStatus(),
                eval.getEligibilityReasons() == null ? List.of() : List.copyOf(eval.getEligibilityReasons()),
                eval.getSalaryClassification(),
                eval.getParsedMinInrLpa(),
                eval.getParsedMaxInrLpa(),
                eval.getSalaryEvidenceSnippets() == null ? List.of() : List.copyOf(eval.getSalaryEvidenceSnippets()),
                eval.getSalaryExplanation(),
                eval.getFitScore(),
                eval.getMatchedCoreSkills() == null ? List.of() : List.copyOf(eval.getMatchedCoreSkills()),
                eval.getMatchedAdjacentSkills() == null ? List.of() : List.copyOf(eval.getMatchedAdjacentSkills()),
                eval.getMissingSkills() == null ? List.of() : List.copyOf(eval.getMissingSkills()),
                eval.getFitReasons() == null ? List.of() : List.copyOf(eval.getFitReasons()),
                eval.getPolicyVersionHash(),
                eval.getEvaluatedAt(),
                eval.getUpdatedAt());
    }
}
