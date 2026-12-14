package com.hirelens.apply.evaluation.controller;

import com.hirelens.apply.evaluation.dto.ApplyJobListResponse;
import com.hirelens.apply.evaluation.dto.ApplyJobSummaryResponse;
import com.hirelens.apply.evaluation.dto.UserJobEvaluationDetailResponse;
import com.hirelens.apply.evaluation.model.ApplyJobTab;
import com.hirelens.apply.evaluation.model.EligibilityStatus;
import com.hirelens.apply.evaluation.model.SalaryClassification;
import com.hirelens.apply.evaluation.service.ApplyJobQueryService;
import com.hirelens.common.util.PaginationUtils;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated Job Radar & Shortlist query and triage endpoints for HireLens Apply.
 */
@RestController
@RequestMapping("/api/v1/apply/jobs")
public class ApplyJobController {

    private final ApplyJobQueryService jobQueryService;

    public ApplyJobController(ApplyJobQueryService jobQueryService) {
        this.jobQueryService = jobQueryService;
    }

    @GetMapping
    public ResponseEntity<ApplyJobListResponse> listJobs(
            @RequestParam(defaultValue = "" + PaginationUtils.DEFAULT_PAGE) int page,
            @RequestParam(defaultValue = "" + PaginationUtils.DEFAULT_SIZE) int size,
            @RequestParam(required = false) ApplyJobTab tab,
            @RequestParam(required = false) EligibilityStatus eligibilityStatus,
            @RequestParam(required = false) SalaryClassification salaryClassification,
            @RequestParam(required = false) String workplaceType,
            @RequestParam(required = false) Integer minFitScore,
            @RequestParam(required = false) String provider,
            @RequestParam(required = false) String search) {
        return ResponseEntity.ok(jobQueryService.listJobs(
                tab,
                eligibilityStatus,
                salaryClassification,
                workplaceType,
                minFitScore,
                provider,
                search,
                page,
                size));
    }

    @GetMapping("/{jobId}")
    public ResponseEntity<UserJobEvaluationDetailResponse> getJobDetail(@PathVariable String jobId) {
        return ResponseEntity.ok(jobQueryService.getJobDetail(jobId));
    }

    @PostMapping("/{jobId}/shortlist")
    public ResponseEntity<ApplyJobSummaryResponse> shortlistJob(@PathVariable String jobId) {
        return ResponseEntity.ok(jobQueryService.shortlistJob(jobId));
    }

    @PostMapping("/{jobId}/dismiss")
    public ResponseEntity<ApplyJobSummaryResponse> dismissJob(@PathVariable String jobId) {
        return ResponseEntity.ok(jobQueryService.dismissJob(jobId));
    }

    @PostMapping("/{jobId}/restore")
    public ResponseEntity<ApplyJobSummaryResponse> restoreJob(@PathVariable String jobId) {
        return ResponseEntity.ok(jobQueryService.restoreJob(jobId));
    }
}
