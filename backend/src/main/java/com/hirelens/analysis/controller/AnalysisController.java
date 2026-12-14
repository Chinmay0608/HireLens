package com.hirelens.analysis.controller;

import com.hirelens.analysis.dto.AgentResultResponse;
import com.hirelens.analysis.dto.AnalysisResponse;
import com.hirelens.analysis.dto.AnalysisStatusResponse;
import com.hirelens.analysis.dto.AnalysisSummaryResponse.AnalysisListResponse;
import com.hirelens.analysis.dto.CreateAnalysisRequest;
import com.hirelens.analysis.dto.CreateMultiAgentAnalysisRequest;
import com.hirelens.analysis.service.AnalysisService;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1/analyses")
public class AnalysisController {

    private final AnalysisService analysisService;

    public AnalysisController(AnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    @PostMapping
    public ResponseEntity<AnalysisResponse> createAnalysis(
            @Valid @RequestBody CreateAnalysisRequest request) {
        AnalysisResponse created = analysisService.createAnalysis(request);
        URI location = URI.create("/api/v1/analyses/" + created.id());
        return ResponseEntity.created(location).body(created);
    }

    @PostMapping("/multi-agent")
    public ResponseEntity<AnalysisResponse> createMultiAgentAnalysis(
            @Valid @RequestBody CreateMultiAgentAnalysisRequest request) {
        AnalysisResponse accepted = analysisService.createMultiAgentAnalysis(request);
        URI location = URI.create("/api/v1/analyses/" + accepted.id());
        return ResponseEntity.accepted().location(location).body(accepted);
    }

    @GetMapping
    public ResponseEntity<AnalysisListResponse> listAnalyses(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        return ResponseEntity.ok(analysisService.listAnalyses(page, size));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AnalysisResponse> getAnalysis(@PathVariable String id) {
        return ResponseEntity.ok(analysisService.getAnalysis(id));
    }

    @GetMapping("/{id}/status")
    public ResponseEntity<AnalysisStatusResponse> getAnalysisStatus(@PathVariable String id) {
        return ResponseEntity.ok(analysisService.getAnalysisStatus(id));
    }

    @GetMapping(value = "/{id}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamAnalysisProgress(
            @PathVariable String id,
            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventIdHeader,
            @RequestParam(value = "lastEventId", required = false) String lastEventIdParam) {
        String effectiveLastEventId = StringUtils.hasText(lastEventIdHeader)
                ? lastEventIdHeader
                : lastEventIdParam;
        return analysisService.streamAnalysisProgress(id, effectiveLastEventId);
    }

    @GetMapping("/{id}/agents/{agentType}")
    public ResponseEntity<AgentResultResponse> getAgentResult(
            @PathVariable String id,
            @PathVariable String agentType) {
        return ResponseEntity.ok(analysisService.getAgentResult(id, agentType));
    }
}
