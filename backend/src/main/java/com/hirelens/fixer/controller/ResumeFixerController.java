package com.hirelens.fixer.controller;

import com.hirelens.fixer.dto.CreateFixerSessionRequest;
import com.hirelens.fixer.dto.FixerSessionListResponse;
import com.hirelens.fixer.dto.FixerSessionResponse;
import com.hirelens.fixer.dto.LatexPatchRequest;
import com.hirelens.fixer.dto.ResumePreviewResponse;
import com.hirelens.fixer.dto.UpdateSuggestionRequest;
import com.hirelens.fixer.export.ExportMode;
import com.hirelens.fixer.export.LatexSourcePatcher.LatexPatchResult;
import com.hirelens.fixer.service.ResumeFixerService;
import com.hirelens.fixer.service.ResumeFixerService.ExportedResumeFile;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/fixer")
public class ResumeFixerController {

    private final ResumeFixerService fixerService;

    public ResumeFixerController(ResumeFixerService fixerService) {
        this.fixerService = fixerService;
    }

    @PostMapping("/sessions")
    public ResponseEntity<FixerSessionResponse> createSession(
            @Valid @RequestBody CreateFixerSessionRequest request) {
        FixerSessionResponse created = fixerService.createSession(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/sessions")
    public ResponseEntity<FixerSessionListResponse> listSessions(
            @RequestParam(name = "analysisId", required = false) String analysisId,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return ResponseEntity.ok(fixerService.listSessions(analysisId, page, size));
    }

    @GetMapping("/sessions/{sessionId}")
    public ResponseEntity<FixerSessionResponse> getSession(@PathVariable String sessionId) {
        return ResponseEntity.ok(fixerService.getSession(sessionId));
    }

    @PostMapping("/sessions/{sessionId}/suggestions/{suggestionId}/approve")
    public ResponseEntity<FixerSessionResponse> approveSuggestion(
            @PathVariable String sessionId,
            @PathVariable String suggestionId) {
        return ResponseEntity.ok(fixerService.approveSuggestion(sessionId, suggestionId));
    }

    @PostMapping("/sessions/{sessionId}/suggestions/{suggestionId}/reject")
    public ResponseEntity<FixerSessionResponse> rejectSuggestion(
            @PathVariable String sessionId,
            @PathVariable String suggestionId) {
        return ResponseEntity.ok(fixerService.rejectSuggestion(sessionId, suggestionId));
    }

    @PatchMapping("/sessions/{sessionId}/suggestions/{suggestionId}")
    public ResponseEntity<FixerSessionResponse> updateSuggestion(
            @PathVariable String sessionId,
            @PathVariable String suggestionId,
            @Valid @RequestBody UpdateSuggestionRequest request) {
        return ResponseEntity.ok(fixerService.updateSuggestion(sessionId, suggestionId, request));
    }

    @GetMapping("/sessions/{sessionId}/preview")
    public ResponseEntity<ResumePreviewResponse> previewSession(
            @PathVariable String sessionId,
            @RequestParam(name = "mode", required = false) String mode) {
        return ResponseEntity.ok(fixerService.previewSession(sessionId, ExportMode.fromParam(mode)));
    }

    @GetMapping("/sessions/{sessionId}/export/pdf")
    public ResponseEntity<byte[]> exportPdf(
            @PathVariable String sessionId,
            @RequestParam(name = "mode", required = false) String mode) {
        return toFileResponse(fixerService.exportPdf(sessionId, ExportMode.fromParam(mode)));
    }

    @GetMapping("/sessions/{sessionId}/export/docx")
    public ResponseEntity<byte[]> exportDocx(
            @PathVariable String sessionId,
            @RequestParam(name = "mode", required = false) String mode) {
        return toFileResponse(fixerService.exportDocx(sessionId, ExportMode.fromParam(mode)));
    }

    @GetMapping("/sessions/{sessionId}/export/original")
    public ResponseEntity<byte[]> exportOriginal(@PathVariable String sessionId) {
        return toFileResponse(fixerService.exportOriginal(sessionId));
    }

    @PostMapping("/sessions/{sessionId}/export/latex")
    public ResponseEntity<LatexPatchResult> exportLatexPatch(
            @PathVariable String sessionId,
            @Valid @RequestBody LatexPatchRequest request) {
        return ResponseEntity.ok(fixerService.patchLatexSource(sessionId, request.latexSource()));
    }

    private ResponseEntity<byte[]> toFileResponse(ExportedResumeFile file) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(file.contentType()));
        headers.setContentDisposition(ContentDisposition.attachment().filename(file.fileName()).build());
        headers.setContentLength(file.content().length);
        return ResponseEntity.ok().headers(headers).body(file.content());
    }
}
