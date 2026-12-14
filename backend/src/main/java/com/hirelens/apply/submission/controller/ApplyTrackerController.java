package com.hirelens.apply.submission.controller;

import com.hirelens.apply.submission.dto.ApplyTrackerDtos.ApplyTrackerListResponse;
import com.hirelens.apply.submission.dto.ApplyTrackerDtos.UpdateOutcomeRequest;
import com.hirelens.apply.submission.dto.SubmissionDtos.SubmissionReceiptResponse;
import com.hirelens.apply.submission.model.ApplicationOutcomeStatus;
import com.hirelens.apply.submission.service.ApplyTrackerService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/apply/tracker")
public class ApplyTrackerController {

    private final ApplyTrackerService trackerService;

    public ApplyTrackerController(ApplyTrackerService trackerService) {
        this.trackerService = trackerService;
    }

    @GetMapping
    public ResponseEntity<ApplyTrackerListResponse> listTrackedApplications(
            @RequestParam(required = false) ApplicationOutcomeStatus outcomeStatus,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(trackerService.listTrackedApplications(outcomeStatus, page, size));
    }

    @PatchMapping("/{draftId}/outcome")
    public ResponseEntity<SubmissionReceiptResponse> updateOutcome(
            @PathVariable String draftId,
            @Valid @RequestBody UpdateOutcomeRequest request) {
        return ResponseEntity.ok(trackerService.updateOutcome(
                draftId,
                request.outcomeStatus(),
                request.nextActionDate(),
                request.candidateNotes()));
    }
}
