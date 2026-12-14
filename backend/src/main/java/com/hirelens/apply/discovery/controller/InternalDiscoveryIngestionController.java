package com.hirelens.apply.discovery.controller;

import com.hirelens.apply.discovery.dto.DiscoveryBatchIngestResponse;
import com.hirelens.apply.discovery.dto.NormalizedJobBatchV1Request;
import com.hirelens.apply.discovery.security.InternalIngestionAuthFilter;
import com.hirelens.apply.discovery.service.JobDiscoveryIngestionService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal worker-only discovery batch ingestion API.
 * Protected exclusively by {@link InternalIngestionAuthFilter} and blocked from public access in Nginx.
 */
@RestController
@RequestMapping("/api/internal/v1/apply/discovery")
public class InternalDiscoveryIngestionController {

    private final JobDiscoveryIngestionService ingestionService;

    public InternalDiscoveryIngestionController(JobDiscoveryIngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    @PostMapping("/batches")
    public ResponseEntity<DiscoveryBatchIngestResponse> ingestBatch(
            @Valid @RequestBody NormalizedJobBatchV1Request request,
            @RequestHeader(value = InternalIngestionAuthFilter.HEADER_IDEMPOTENCY_KEY, required = false)
            String idempotencyKey,
            Authentication authentication) {
        String workerId = authentication != null ? authentication.getName() : "unknown-worker";
        return ResponseEntity.ok(ingestionService.ingestBatch(request, workerId, idempotencyKey));
    }
}
