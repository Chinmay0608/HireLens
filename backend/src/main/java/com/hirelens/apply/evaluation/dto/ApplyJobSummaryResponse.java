package com.hirelens.apply.evaluation.dto;

import com.hirelens.apply.evaluation.model.EligibilityReason;
import com.hirelens.apply.evaluation.model.EligibilityStatus;
import com.hirelens.apply.evaluation.model.JobWorkflowStatus;
import com.hirelens.apply.evaluation.model.SalaryClassification;
import com.hirelens.apply.evaluation.model.UserJobEvaluation;
import java.time.Instant;
import java.util.List;

/**
 * Compact card-level view of an evaluated discovered job for paginated dashboard listing
 * and triage responses.
 */
public record ApplyJobSummaryResponse(
        String id,
        String jobId,
        String company,
        String title,
        List<String> locations,
        String workplaceType,
        boolean isRemoteClaimed,
        String provider,
        String canonicalApplyUrl,
        String publishedAt,
        String applicationDeadline,
        boolean jobIsActive,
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
        Instant evaluatedAt,
        Instant updatedAt) {

    public static ApplyJobSummaryResponse from(UserJobEvaluation eval) {
        return new ApplyJobSummaryResponse(
                eval.getId(),
                eval.getJobId(),
                eval.getCompany(),
                eval.getTitle(),
                eval.getLocations() == null ? List.of() : List.copyOf(eval.getLocations()),
                eval.getWorkplaceType(),
                eval.isRemoteClaimed(),
                eval.getProvider(),
                eval.getCanonicalApplyUrl(),
                eval.getPublishedAt(),
                eval.getApplicationDeadline(),
                eval.isJobIsActive(),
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
                eval.getEvaluatedAt(),
                eval.getUpdatedAt());
    }
}
