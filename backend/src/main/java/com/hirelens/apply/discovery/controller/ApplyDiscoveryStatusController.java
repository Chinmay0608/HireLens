package com.hirelens.apply.discovery.controller;

import com.hirelens.apply.discovery.dto.DiscoveryBatchRunListResponse;
import com.hirelens.apply.discovery.service.JobDiscoveryIngestionService;
import com.hirelens.common.util.PaginationUtils;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * User-authenticated read-only discovery batch status endpoint for HireLens Apply.
 */
@RestController
@RequestMapping("/api/v1/apply/discovery")
public class ApplyDiscoveryStatusController {

    private final JobDiscoveryIngestionService ingestionService;

    public ApplyDiscoveryStatusController(JobDiscoveryIngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    @GetMapping("/runs")
    public ResponseEntity<DiscoveryBatchRunListResponse> listDiscoveryRuns(
            @RequestParam(defaultValue = "" + PaginationUtils.DEFAULT_PAGE) int page,
            @RequestParam(defaultValue = "10") int size) {
        return ResponseEntity.ok(ingestionService.listBatchRuns(page, size));
    }
}
