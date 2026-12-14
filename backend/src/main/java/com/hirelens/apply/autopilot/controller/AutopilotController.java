package com.hirelens.apply.autopilot.controller;

import com.hirelens.apply.autopilot.dto.AutopilotDtos.ActiveAutopilotResponse;
import com.hirelens.apply.autopilot.dto.AutopilotDtos.AutopilotSessionResponse;
import com.hirelens.apply.autopilot.dto.AutopilotDtos.NextJobResponse;
import com.hirelens.apply.autopilot.dto.AutopilotDtos.ResolveFieldsRequest;
import com.hirelens.apply.autopilot.dto.AutopilotDtos.ResolveFieldsResponse;
import com.hirelens.apply.autopilot.dto.AutopilotDtos.StartAutopilotRequest;
import com.hirelens.apply.autopilot.dto.AutopilotDtos.SubmitAutopilotAnswersRequest;
import com.hirelens.apply.autopilot.dto.AutopilotDtos.UpdateItemStatusRequest;
import com.hirelens.apply.autopilot.service.AutopilotService;
import com.hirelens.apply.autopilot.service.AutopilotService.SessionResumeFile;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Single-command Autopilot session orchestration, interactive unknown-question Q&A, and local
 * headful Playwright pilot coordination API. Accepts full user JWT ({@code ROLE_USER}) or scoped
 * extension/pilot token ({@code ROLE_EXTENSION}).
 */
@RestController
@RequestMapping("/api/v1/apply/autopilot")
public class AutopilotController {

    private final AutopilotService autopilotService;

    public AutopilotController(AutopilotService autopilotService) {
        this.autopilotService = autopilotService;
    }

    @PostMapping("/start")
    public ResponseEntity<AutopilotSessionResponse> startSession(
            @Valid @RequestBody StartAutopilotRequest request) {
        return ResponseEntity.status(201).body(autopilotService.startSession(request));
    }

    @GetMapping("/active")
    public ResponseEntity<ActiveAutopilotResponse> getActiveSession() {
        return ResponseEntity.ok(autopilotService.getActiveSession());
    }

    @PostMapping("/{sessionId}/pause")
    public ResponseEntity<AutopilotSessionResponse> pauseSession(@PathVariable String sessionId) {
        return ResponseEntity.ok(autopilotService.pauseSession(sessionId));
    }

    @PostMapping("/{sessionId}/resume")
    public ResponseEntity<AutopilotSessionResponse> resumeSession(@PathVariable String sessionId) {
        return ResponseEntity.ok(autopilotService.resumeSession(sessionId));
    }

    @PostMapping("/{sessionId}/stop")
    public ResponseEntity<AutopilotSessionResponse> stopSession(@PathVariable String sessionId) {
        return ResponseEntity.ok(autopilotService.stopSession(sessionId));
    }

    @PostMapping("/{sessionId}/next-job")
    public ResponseEntity<NextJobResponse> leaseNextJob(@PathVariable String sessionId) {
        return ResponseEntity.ok(autopilotService.leaseNextJob(sessionId));
    }

    @GetMapping("/{sessionId}/resume-file")
    public ResponseEntity<byte[]> downloadSessionResume(@PathVariable String sessionId) {
        SessionResumeFile file = autopilotService.loadSessionResumeFile(sessionId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.mimeType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.filename() + "\"")
                .header("X-Artifact-Sha256", file.sha256())
                .body(file.bytes());
    }

    @PostMapping("/{sessionId}/items/{jobId}/resolve-fields")
    public ResponseEntity<ResolveFieldsResponse> resolveFields(
            @PathVariable String sessionId,
            @PathVariable String jobId,
            @Valid @RequestBody ResolveFieldsRequest request) {
        return ResponseEntity.ok(autopilotService.resolveFields(sessionId, jobId, request));
    }

    @PostMapping("/{sessionId}/answer")
    public ResponseEntity<AutopilotSessionResponse> submitAnswers(
            @PathVariable String sessionId,
            @Valid @RequestBody SubmitAutopilotAnswersRequest request) {
        return ResponseEntity.ok(autopilotService.submitAnswers(sessionId, request));
    }

    @PostMapping("/{sessionId}/items/{jobId}/status")
    public ResponseEntity<AutopilotSessionResponse> updateItemStatus(
            @PathVariable String sessionId,
            @PathVariable String jobId,
            @Valid @RequestBody UpdateItemStatusRequest request) {
        return ResponseEntity.ok(autopilotService.updateItemStatus(sessionId, jobId, request));
    }
}
