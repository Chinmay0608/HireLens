package com.hirelens.apply.extension.controller;

import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionDraftListResponse;
import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionExtractJobRequest;
import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionExtractJobResponse;
import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionFormSchemaRequest;
import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionFormSchemaResponse;
import com.hirelens.apply.extension.service.ApplyExtensionService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Scoped browser-extension API endpoints for HireLens Apply.
 * Accepts either standard user JWTs ({@code ROLE_USER}) or scoped extension JWTs ({@code ROLE_EXTENSION}).
 */
@RestController
@RequestMapping("/api/v1/apply/extension")
public class ApplyExtensionController {

    private final ApplyExtensionService extensionService;

    public ApplyExtensionController(ApplyExtensionService extensionService) {
        this.extensionService = extensionService;
    }

    @PostMapping("/extract-job")
    public ResponseEntity<ExtensionExtractJobResponse> extractJob(
            @Valid @RequestBody ExtensionExtractJobRequest request) {
        return ResponseEntity.ok(extensionService.extractAndEvaluateJob(request));
    }

    @GetMapping("/drafts")
    public ResponseEntity<ExtensionDraftListResponse> listActiveDrafts() {
        return ResponseEntity.ok(extensionService.listActiveDrafts());
    }

    @PostMapping("/form-schema")
    public ResponseEntity<ExtensionFormSchemaResponse> mapFormSchema(
            @Valid @RequestBody ExtensionFormSchemaRequest request) {
        return ResponseEntity.ok(extensionService.mapFormSchema(request));
    }
}
