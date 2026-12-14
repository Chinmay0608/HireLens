package com.hirelens.apply.evaluation.controller;

import com.hirelens.apply.evaluation.dto.RecomputeEvaluationsResponse;
import com.hirelens.apply.evaluation.dto.UserJobEvaluationDetailResponse;
import com.hirelens.apply.evaluation.service.UserJobEvaluationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated per-user deterministic job evaluation endpoints for HireLens Apply.
 */
@RestController
@RequestMapping("/api/v1/apply")
public class ApplyEvaluationController {

    private final UserJobEvaluationService evaluationService;

    public ApplyEvaluationController(UserJobEvaluationService evaluationService) {
        this.evaluationService = evaluationService;
    }

    @PostMapping("/evaluations/recompute")
    public ResponseEntity<RecomputeEvaluationsResponse> recomputeEvaluations() {
        return ResponseEntity.ok(evaluationService.recomputeForCurrentUser());
    }

    @GetMapping("/jobs/{jobId}/evaluation")
    public ResponseEntity<UserJobEvaluationDetailResponse> getJobEvaluation(@PathVariable String jobId) {
        return ResponseEntity.ok(evaluationService.getEvaluationForJob(jobId));
    }
}
