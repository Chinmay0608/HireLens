package com.hirelens.apply.outreach.controller;

import com.hirelens.apply.outreach.dto.OutreachDtos.AutoPrepareOutreachRequest;
import com.hirelens.apply.outreach.dto.OutreachDtos.AutoPrepareResultResponse;
import com.hirelens.apply.outreach.dto.OutreachDtos.ExtractContactRequest;
import com.hirelens.apply.outreach.dto.OutreachDtos.ExtractedContactResponse;
import com.hirelens.apply.outreach.dto.OutreachDtos.GenerateOutreachRequest;
import com.hirelens.apply.outreach.dto.OutreachDtos.OutreachDraftResponse;
import com.hirelens.apply.outreach.dto.OutreachDtos.OutreachLeadItemResponse;
import com.hirelens.apply.outreach.dto.OutreachDtos.OutreachListResponse;
import com.hirelens.apply.outreach.dto.OutreachDtos.UpdateOutreachDraftRequest;
import com.hirelens.apply.outreach.dto.OutreachDtos.UpdateOutreachStatusRequest;
import com.hirelens.apply.outreach.model.OutreachStatus;
import com.hirelens.apply.outreach.service.OutreachService;
import com.hirelens.apply.outreach.service.OutreachService.OutreachResumeFile;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Hopin-inspired "Apply with me" cold email and referral outreach API under {@code /api/v1/apply/outreach}.
 * Requires full authenticated user role ({@code ROLE_USER}).
 */
@RestController
@RequestMapping("/api/v1/apply/outreach")
public class OutreachController {

    private final OutreachService outreachService;

    public OutreachController(OutreachService outreachService) {
        this.outreachService = outreachService;
    }

    @PostMapping("/auto-prepare")
    public ResponseEntity<AutoPrepareResultResponse> autoPrepareBatch(
            @Valid @RequestBody(required = false) AutoPrepareOutreachRequest request) {
        return ResponseEntity.status(201).body(outreachService.autoPrepareBatch(request));
    }

    @PostMapping("/extract")
    public ResponseEntity<ExtractedContactResponse> extractContacts(
            @Valid @RequestBody ExtractContactRequest request) {
        return ResponseEntity.ok(outreachService.extractContacts(request));
    }

    @GetMapping("/leads")
    public ResponseEntity<List<OutreachLeadItemResponse>> listOutreachLeads() {
        return ResponseEntity.ok(outreachService.listOutreachLeads());
    }

    @PostMapping("/generate")
    public ResponseEntity<OutreachDraftResponse> generateDraft(
            @Valid @RequestBody GenerateOutreachRequest request) {
        return ResponseEntity.status(201).body(outreachService.generateDraft(request));
    }

    @GetMapping
    public ResponseEntity<OutreachListResponse> listDrafts(
            @RequestParam(required = false) OutreachStatus status) {
        return ResponseEntity.ok(outreachService.listDrafts(status));
    }

    @GetMapping("/{id}")
    public ResponseEntity<OutreachDraftResponse> getDraft(@PathVariable String id) {
        return ResponseEntity.ok(outreachService.getDraft(id));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<OutreachDraftResponse> updateDraft(
            @PathVariable String id,
            @Valid @RequestBody UpdateOutreachDraftRequest request) {
        return ResponseEntity.ok(outreachService.updateDraft(id, request));
    }

    @PostMapping("/{id}/status")
    public ResponseEntity<OutreachDraftResponse> updateStatus(
            @PathVariable String id,
            @Valid @RequestBody UpdateOutreachStatusRequest request) {
        return ResponseEntity.ok(outreachService.updateStatus(id, request));
    }

    @GetMapping("/{id}/resume-file")
    public ResponseEntity<byte[]> downloadDraftResume(@PathVariable String id) {
        OutreachResumeFile file = outreachService.loadDraftResumeFile(id);
        String safeName = file.filename().replaceAll("[^A-Za-z0-9._\\-]", "_");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.mimeType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeName + "\"")
                .header("X-Artifact-Sha256", file.sha256())
                .body(file.bytes());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteDraft(@PathVariable String id) {
        outreachService.deleteDraft(id);
        return ResponseEntity.noContent().build();
    }
}
