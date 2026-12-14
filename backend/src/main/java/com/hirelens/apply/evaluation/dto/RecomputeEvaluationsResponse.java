package com.hirelens.apply.evaluation.dto;

import com.hirelens.apply.evaluation.model.EligibilityStatus;
import com.hirelens.apply.evaluation.model.SalaryClassification;
import java.time.Instant;
import java.util.Map;

public record RecomputeEvaluationsResponse(
        int evaluatedJobsCount,
        String policyVersionHash,
        Map<EligibilityStatus, Integer> countsByEligibility,
        Map<SalaryClassification, Integer> countsBySalaryClassification,
        Instant recomputedAt) {
}
