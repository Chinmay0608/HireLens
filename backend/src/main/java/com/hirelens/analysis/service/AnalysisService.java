package com.hirelens.analysis.service;

import com.hirelens.agent.core.AgentType;
import com.hirelens.agent.reviewer.AtsGatekeeperAgent;
import com.hirelens.agent.reviewer.AtsGatekeeperInput;
import com.hirelens.agent.reviewer.AtsGatekeeperReport;
import com.hirelens.ai.AiResponse;
import com.hirelens.analysis.dto.AgentResultResponse;
import com.hirelens.analysis.dto.AnalysisResponse;
import com.hirelens.analysis.dto.AnalysisStatusResponse;
import com.hirelens.analysis.dto.AnalysisSummaryResponse;
import com.hirelens.analysis.dto.AnalysisSummaryResponse.AnalysisListResponse;
import com.hirelens.analysis.dto.CreateAnalysisRequest;
import com.hirelens.analysis.dto.CreateMultiAgentAnalysisRequest;
import com.hirelens.analysis.event.AnalysisProgressBroker;
import com.hirelens.analysis.model.AgentExecutionRecord;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisProgressEvent;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.orchestrator.MultiAgentOrchestrator;
import com.hirelens.analysis.orchestrator.MultiAgentOrchestrator.OrchestrationContext;
import com.hirelens.analysis.repository.AnalysisRepository;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.filter.CorrelationIdFilter;
import com.hirelens.common.util.HashUtils;
import com.hirelens.common.util.PaginationUtils;
import com.hirelens.common.util.TextSanitizer;
import com.hirelens.config.OrchestrationProperties;
import com.hirelens.limits.service.UsageQuotaService;
import com.hirelens.limits.service.UsageQuotaService.SlotLease;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.repository.ResumeRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bson.types.ObjectId;
import org.slf4j.MDC;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Service
public class AnalysisService {

    private final ResumeRepository resumeRepository;
    private final AnalysisRepository analysisRepository;
    private final AtsGatekeeperAgent atsGatekeeperAgent;
    private final MultiAgentOrchestrator multiAgentOrchestrator;
    private final AnalysisProgressBroker progressBroker;
    private final OrchestrationProperties orchestrationProperties;
    private final OwnerContext ownerContext;
    private final UsageQuotaService usageQuotaService;

    public AnalysisService(
            ResumeRepository resumeRepository,
            AnalysisRepository analysisRepository,
            AtsGatekeeperAgent atsGatekeeperAgent,
            MultiAgentOrchestrator multiAgentOrchestrator,
            AnalysisProgressBroker progressBroker,
            OrchestrationProperties orchestrationProperties,
            OwnerContext ownerContext,
            UsageQuotaService usageQuotaService) {
        this.resumeRepository = resumeRepository;
        this.analysisRepository = analysisRepository;
        this.atsGatekeeperAgent = atsGatekeeperAgent;
        this.multiAgentOrchestrator = multiAgentOrchestrator;
        this.progressBroker = progressBroker;
        this.orchestrationProperties = orchestrationProperties;
        this.ownerContext = ownerContext;
        this.usageQuotaService = usageQuotaService;
    }

    /**
     * Phase 3 synchronous ATS Gatekeeper endpoint preserved for backward compatibility.
     */
    public AnalysisResponse createAnalysis(CreateAnalysisRequest request) {
        validateObjectId(request.resumeId(), "resumeId");

        String ownerId = ownerContext.getCurrentOwnerId();
        Resume resume = findOwnedResume(request.resumeId(), ownerId);

        String normalizedJobDescription = normalizeAndValidateJobDescription(request.jobDescription());
        String jobDescriptionHash = HashUtils.sha256Hex(normalizedJobDescription);
        String normalizedJobTitle = StringUtils.hasText(request.jobTitle())
                ? request.jobTitle().trim()
                : null;

        try (SlotLease ignored = usageQuotaService.acquireSyncAnalysisSlot(
                ownerId, resume.getId(), jobDescriptionHash)) {
            Instant createdAt = Instant.now();

            AtsGatekeeperInput agentInput = new AtsGatekeeperInput(
                    resume.getExtractedText(),
                    resume.getStructuralAtsReport(),
                    normalizedJobTitle,
                    normalizedJobDescription);

            AiResponse<AtsGatekeeperReport> aiResponse;
            String prevResumeMdc = MDC.get("resumeId");
            MDC.put("resumeId", resume.getId());
            try {
                aiResponse = atsGatekeeperAgent.evaluate(agentInput);
            } finally {
                if (prevResumeMdc != null) {
                    MDC.put("resumeId", prevResumeMdc);
                } else {
                    MDC.remove("resumeId");
                }
            }

            Instant completedAt = Instant.now();
            Analysis analysis = new Analysis(
                    ownerId,
                    resume.getId(),
                    resume.getOriginalFileName(),
                    normalizedJobTitle,
                    normalizedJobDescription,
                    jobDescriptionHash,
                    AnalysisStatus.COMPLETED,
                    aiResponse.data(),
                    aiResponse.metadata(),
                    createdAt,
                    completedAt);
            analysis.setExecutionMode(Analysis.MODE_SINGLE_AGENT);

            Analysis saved = analysisRepository.save(analysis);
            usageQuotaService.recordSyncAnalysisCommitted(ownerId);
            return AnalysisResponse.from(saved);
        }
    }

    /**
     * Phase 5 asynchronous 7-agent parallel analysis. Persists PENDING state with all 7 agents
     * initialized, then launches Virtual-Thread orchestration in the background.
     */
    public AnalysisResponse createMultiAgentAnalysis(CreateMultiAgentAnalysisRequest request) {
        validateObjectId(request.resumeId(), "resumeId");

        String ownerId = ownerContext.getCurrentOwnerId();
        Resume resume = findOwnedResume(request.resumeId(), ownerId);

        String normalizedJobDescription = normalizeAndValidateJobDescription(request.jobDescription());
        String jobDescriptionHash = HashUtils.sha256Hex(normalizedJobDescription);
        String normalizedJobTitle = StringUtils.hasText(request.jobTitle())
                ? request.jobTitle().trim()
                : null;
        String resolvedSeniority = resolveSeniority(request.seniorityLevel(), resume);

        Instant createdAt = Instant.now();
        Analysis analysis = new Analysis();
        analysis.setId(new ObjectId().toHexString());
        analysis.setOwnerId(ownerId);
        analysis.setResumeId(resume.getId());
        analysis.setResumeFileName(resume.getOriginalFileName());
        analysis.setJobTitle(normalizedJobTitle);
        analysis.setJobDescription(normalizedJobDescription);
        analysis.setJobDescriptionHash(jobDescriptionHash);
        analysis.setSeniorityLevel(resolvedSeniority);
        analysis.setExecutionMode(Analysis.MODE_MULTI_AGENT);
        analysis.setAnalysisStatus(AnalysisStatus.PENDING);
        analysis.setCreatedAt(createdAt);
        analysis.setLastProgressAt(createdAt);

        Map<String, AgentExecutionRecord> initialExecutions = new LinkedHashMap<>();
        for (AgentType type : AgentType.values()) {
            initialExecutions.put(
                    type.name(),
                    AgentExecutionRecord.pending(type, orchestrationProperties.isCritical(type)));
        }
        analysis.setAgentExecutions(initialExecutions);

        AnalysisProgressEvent createdEvent = AnalysisProgressEvent.of(
                analysis.getId(),
                1,
                "ANALYSIS_CREATED",
                AnalysisStatus.PENDING,
                null,
                null,
                null,
                "Multi-agent analysis queued for 7 independent reviewers.");
        analysis.setLastEventSequence(1);
        analysis.setProgressEvents(new ArrayList<>(List.of(createdEvent)));

        Analysis saved = usageQuotaService.executeMultiAgentAnalysisCreation(
                ownerId,
                resume.getId(),
                analysis.getId(),
                jobDescriptionHash,
                () -> analysisRepository.save(analysis));

        OrchestrationContext context = new OrchestrationContext(
                saved.getId(),
                ownerId,
                resume.getId(),
                MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY),
                resume.getExtractedText(),
                resume.getStructuralAtsReport(),
                normalizedJobTitle,
                normalizedJobDescription,
                resolvedSeniority,
                1);

        try {
            multiAgentOrchestrator.launchAsync(context);
        } catch (RuntimeException ex) {
            usageQuotaService.releaseActiveMultiAgentExecution(ownerId, saved.getId());
            throw ex;
        }
        return AnalysisResponse.from(saved);
    }

    public AnalysisResponse getAnalysis(String id) {
        return AnalysisResponse.from(findOwnedAnalysis(id));
    }

    public AnalysisStatusResponse getAnalysisStatus(String id) {
        return AnalysisStatusResponse.from(findOwnedAnalysis(id));
    }

    public SseEmitter streamAnalysisProgress(String id, String lastEventId) {
        Analysis analysis = findOwnedAnalysis(id);
        String ownerId = analysis.getOwnerId();
        return progressBroker.subscribe(
                analysis,
                lastEventId,
                () -> analysisRepository.findByIdAndOwnerId(id, ownerId).orElse(null));
    }

    public AgentResultResponse getAgentResult(String id, String rawAgentType) {
        Analysis analysis = findOwnedAnalysis(id);
        AgentType agentType = parseAgentType(rawAgentType);

        AgentExecutionRecord execution = analysis.getAgentExecutions() != null
                ? analysis.getAgentExecutions().get(agentType.name())
                : null;
        Object report = analysis.getAgentReports() != null
                ? analysis.getAgentReports().get(agentType.name())
                : null;

        // Backward compatibility for Phase 3 single-agent ATS Gatekeeper analyses
        if (report == null && agentType == AgentType.ATS_GATEKEEPER && analysis.getAtsGatekeeperReport() != null) {
            report = analysis.getAtsGatekeeperReport();
        }

        if (execution == null && report == null) {
            throw new HireLensException(
                    ErrorCode.RESOURCE_NOT_FOUND,
                    "No execution record or report found for agent " + agentType.name()
                            + " in analysis " + id);
        }

        return new AgentResultResponse(analysis.getId(), agentType, execution, report);
    }

    public AnalysisListResponse listAnalyses() {
        return listAnalyses(PaginationUtils.DEFAULT_PAGE, PaginationUtils.DEFAULT_SIZE);
    }

    public AnalysisListResponse listAnalyses(int page, int size) {
        Pageable pageable = PaginationUtils.resolveCreatedAtDescPage(page, size);
        String ownerId = ownerContext.getCurrentOwnerId();
        List<AnalysisSummaryResponse> items = analysisRepository
                .findSummariesByOwnerIdOrderByCreatedAtDesc(ownerId, pageable)
                .stream()
                .map(AnalysisSummaryResponse::from)
                .toList();
        long totalCount = analysisRepository.countByOwnerId(ownerId);
        if (totalCount == 0 && !items.isEmpty()) {
            totalCount = items.size();
        }
        boolean hasMore = PaginationUtils.hasMore(pageable.getPageNumber(), pageable.getPageSize(), totalCount);
        return new AnalysisListResponse(items, totalCount, pageable.getPageNumber(), pageable.getPageSize(), hasMore);
    }

    private Resume findOwnedResume(String resumeId, String ownerId) {
        return resumeRepository.findByIdAndOwnerId(resumeId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Resume not found for id: " + resumeId));
    }

    private Analysis findOwnedAnalysis(String id) {
        validateObjectId(id, "analysisId");
        String ownerId = ownerContext.getCurrentOwnerId();
        return analysisRepository.findByIdAndOwnerId(id, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Analysis not found for id: " + id));
    }

    private String normalizeAndValidateJobDescription(String rawJobDescription) {
        String normalized = TextSanitizer.normalizeExtractedText(rawJobDescription);
        if (normalized.length() < 50) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Job description must contain at least 50 characters of meaningful text.");
        }
        return normalized;
    }

    private static final java.util.Set<String> ALLOWED_SENIORITY_LEVELS = java.util.Set.of(
            "ENTRY_LEVEL", "MID_LEVEL", "SENIOR", "LEADERSHIP", "ACADEMIC_CV");

    private String resolveSeniority(String requested, Resume resume) {
        if (StringUtils.hasText(requested)) {
            String normalized = requested.trim().toUpperCase(Locale.ROOT);
            if (!ALLOWED_SENIORITY_LEVELS.contains(normalized)) {
                throw new HireLensException(
                        ErrorCode.VALIDATION_FAILED,
                        "Unsupported seniorityLevel. Allowed values: " + ALLOWED_SENIORITY_LEVELS);
            }
            return normalized;
        }
        if (resume.getStructuralAtsReport() != null
                && StringUtils.hasText(resume.getStructuralAtsReport().seniorityProfile())) {
            String fromReport = resume.getStructuralAtsReport().seniorityProfile().trim().toUpperCase(Locale.ROOT);
            if (ALLOWED_SENIORITY_LEVELS.contains(fromReport)) {
                return fromReport;
            }
        }
        return "MID_LEVEL";
    }

    private AgentType parseAgentType(String raw) {
        if (!StringUtils.hasText(raw)) {
            throw new HireLensException(ErrorCode.VALIDATION_FAILED, "agentType is required.");
        }
        try {
            return AgentType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Unknown agentType '" + raw + "'. Valid values: " + List.of(AgentType.values()));
        }
    }

    private void validateObjectId(String id, String fieldName) {
        if (id == null || !ObjectId.isValid(id)) {
            throw new HireLensException(
                    ErrorCode.INVALID_IDENTIFIER,
                    "Invalid " + fieldName + " format: '" + id + "'. Expected a 24-character hex identifier.");
        }
    }
}
