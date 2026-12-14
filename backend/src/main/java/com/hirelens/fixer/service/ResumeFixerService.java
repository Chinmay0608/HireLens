package com.hirelens.fixer.service;

import com.hirelens.agent.fixer.ResumeFixerAgent;
import com.hirelens.agent.fixer.ResumeFixerAgent.FixerExecutionOutput;
import com.hirelens.agent.fixer.ResumeFixerInput;
import com.hirelens.agent.fixer.ResumeFixerPlan.GeneratedSuggestion;
import com.hirelens.agent.fixer.ResumeFixerPlan.MissingSkillGuidance;
import com.hirelens.agent.reviewer.AtsGatekeeperReport;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.SkillFinding;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.repository.AnalysisRepository;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.PaginationUtils;
import com.hirelens.config.ResumeIngestionProperties;
import com.hirelens.fixer.dto.CreateFixerSessionRequest;
import com.hirelens.fixer.dto.FixerSessionListResponse;
import com.hirelens.fixer.dto.FixerSessionListResponse.FixerSessionSummary;
import com.hirelens.fixer.dto.FixerSessionResponse;
import com.hirelens.fixer.dto.ResumePreviewResponse;
import com.hirelens.fixer.dto.UpdateSuggestionRequest;
import com.hirelens.fixer.export.DocxResumeExporter;
import com.hirelens.fixer.export.ExportMode;
import com.hirelens.fixer.export.ExportPreservationReport;
import com.hirelens.fixer.export.ExportPreservationReport.HyperlinkAudit;
import com.hirelens.fixer.export.ExportPreservationReport.PreservationStatus;
import com.hirelens.fixer.export.ExportPreservationReport.SuggestionApplyStatus;
import com.hirelens.fixer.export.ExportPreservationReport.SuggestionPreservationStatus;
import com.hirelens.fixer.export.LatexSourcePatcher;
import com.hirelens.fixer.export.LatexSourcePatcher.LatexPatchResult;
import com.hirelens.fixer.export.PdfResumeExporter;
import com.hirelens.fixer.export.PreserveDocxExporter;
import com.hirelens.fixer.export.PreservePdfExporter;
import com.hirelens.fixer.export.ResumeDocumentExporter;
import com.hirelens.fixer.model.FixerSessionStatus;
import com.hirelens.fixer.model.FixerSuggestion;
import com.hirelens.fixer.model.MissingSkillRecommendation;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.model.SuggestionRevision;
import com.hirelens.fixer.model.SuggestionStatus;
import com.hirelens.fixer.repository.ResumeFixerSessionRepository;
import com.hirelens.fixer.service.ResumePreviewAssembler.ResumePreviewResult;
import com.hirelens.limits.service.UsageQuotaService;
import com.hirelens.limits.service.UsageQuotaService.SlotLease;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.parser.ParsedDocument;
import com.hirelens.resume.parser.PdfBoxParser;
import com.hirelens.resume.parser.PoiDocxParser;
import com.hirelens.resume.repository.ResumeRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bson.types.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Orchestrates Phase 6 AI Resume Fixer sessions, candidate approval workflow, revision tracking,
 * deterministic preview assembly, and PDF/DOCX export without ever mutating the original Resume.
 */
@Service
public class ResumeFixerService {

    private static final Logger log = LoggerFactory.getLogger(ResumeFixerService.class);

    private final ResumeFixerSessionRepository sessionRepository;
    private final FixerSessionMutationStore mutationStore;
    private final AnalysisRepository analysisRepository;
    private final ResumeRepository resumeRepository;
    private final OwnerContext ownerContext;
    private final ResumeFixerAgent fixerAgent;
    private final ResumePreviewAssembler previewAssembler;
    private final PdfResumeExporter pdfExporter;
    private final DocxResumeExporter docxExporter;
    private final PreservePdfExporter preservePdfExporter;
    private final PreserveDocxExporter preserveDocxExporter;
    private final LatexSourcePatcher latexSourcePatcher;
    private final PdfBoxParser pdfBoxParser;
    private final UsageQuotaService usageQuotaService;

    public ResumeFixerService(
            ResumeFixerSessionRepository sessionRepository,
            FixerSessionMutationStore mutationStore,
            AnalysisRepository analysisRepository,
            ResumeRepository resumeRepository,
            OwnerContext ownerContext,
            ResumeFixerAgent fixerAgent,
            ResumePreviewAssembler previewAssembler,
            PdfResumeExporter pdfExporter,
            DocxResumeExporter docxExporter) {
        this(
                sessionRepository,
                mutationStore,
                analysisRepository,
                resumeRepository,
                ownerContext,
                fixerAgent,
                previewAssembler,
                pdfExporter,
                docxExporter,
                UsageQuotaService.unlimited());
    }

    public ResumeFixerService(
            ResumeFixerSessionRepository sessionRepository,
            FixerSessionMutationStore mutationStore,
            AnalysisRepository analysisRepository,
            ResumeRepository resumeRepository,
            OwnerContext ownerContext,
            ResumeFixerAgent fixerAgent,
            ResumePreviewAssembler previewAssembler,
            PdfResumeExporter pdfExporter,
            DocxResumeExporter docxExporter,
            UsageQuotaService usageQuotaService) {
        this(
                sessionRepository,
                mutationStore,
                analysisRepository,
                resumeRepository,
                ownerContext,
                fixerAgent,
                previewAssembler,
                pdfExporter,
                docxExporter,
                new PreservePdfExporter(new PdfBoxParser(new ResumeIngestionProperties())),
                new PreserveDocxExporter(new PoiDocxParser(new ResumeIngestionProperties())),
                new LatexSourcePatcher(),
                new PdfBoxParser(new ResumeIngestionProperties()),
                usageQuotaService);
    }

    @Autowired
    public ResumeFixerService(
            ResumeFixerSessionRepository sessionRepository,
            FixerSessionMutationStore mutationStore,
            AnalysisRepository analysisRepository,
            ResumeRepository resumeRepository,
            OwnerContext ownerContext,
            ResumeFixerAgent fixerAgent,
            ResumePreviewAssembler previewAssembler,
            PdfResumeExporter pdfExporter,
            DocxResumeExporter docxExporter,
            PreservePdfExporter preservePdfExporter,
            PreserveDocxExporter preserveDocxExporter,
            LatexSourcePatcher latexSourcePatcher,
            PdfBoxParser pdfBoxParser,
            UsageQuotaService usageQuotaService) {
        this.sessionRepository = sessionRepository;
        this.mutationStore = mutationStore;
        this.analysisRepository = analysisRepository;
        this.resumeRepository = resumeRepository;
        this.ownerContext = ownerContext;
        this.fixerAgent = fixerAgent;
        this.previewAssembler = previewAssembler;
        this.pdfExporter = pdfExporter;
        this.docxExporter = docxExporter;
        this.preservePdfExporter = preservePdfExporter;
        this.preserveDocxExporter = preserveDocxExporter;
        this.latexSourcePatcher = latexSourcePatcher;
        this.pdfBoxParser = pdfBoxParser;
        this.usageQuotaService = usageQuotaService;
    }

    public record ExportedResumeFile(
            byte[] content,
            String contentType,
            String fileName) {
    }

    public FixerSessionResponse createSession(CreateFixerSessionRequest request) {
        String analysisId = request.analysisId().trim();
        validateObjectId(analysisId, "analysisId");
        String ownerId = ownerContext.getCurrentOwnerId();

        Analysis analysis = analysisRepository.findByIdAndOwnerId(analysisId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND, "Analysis not found."));

        if (analysis.getAnalysisStatus() != AnalysisStatus.COMPLETED
                && analysis.getAnalysisStatus() != AnalysisStatus.PROVISIONAL) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Resume Fixer requires a completed or provisional analysis (current status: "
                            + analysis.getAnalysisStatus() + ").");
        }

        if (analysis.isResumeDeleted()) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "The original resume for this analysis has been deleted. Upload a resume and run a new analysis to use Resume Fixer.");
        }

        Resume resume = resumeRepository.findByIdAndOwnerId(analysis.getResumeId(), ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Original resume not found for this analysis."));

        if (!StringUtils.hasText(resume.getExtractedText())) {
            throw new HireLensException(
                    ErrorCode.UNPROCESSABLE_DOCUMENT,
                    "Original resume does not contain extractable text for evidence-based optimization.");
        }

        Set<String> knownMissingSkills = extractKnownMissingSkills(analysis);
        List<String> reviewerHighlights = extractReviewerHighlights(analysis);

        ResumeFixerInput input = new ResumeFixerInput(
                resume.getExtractedText(),
                resume.getStructuralAtsReport(),
                analysis.getJobTitle(),
                analysis.getSeniorityLevel(),
                analysis.getJobDescription(),
                analysis.getFinalHiringReport(),
                analysis.getAgentReports(),
                knownMissingSkills,
                reviewerHighlights);

        try (SlotLease ignored = usageQuotaService.acquireFixerSessionSlot(ownerId)) {
            log.info("Generating Resume Fixer suggestions analysisId={} resumeId={}", analysisId, resume.getId());
            FixerExecutionOutput output;
            String prevResumeMdc = org.slf4j.MDC.get("resumeId");
            org.slf4j.MDC.put("resumeId", resume.getId());
            try {
                output = fixerAgent.generatePlan(input);
            } finally {
                if (prevResumeMdc != null) {
                    org.slf4j.MDC.put("resumeId", prevResumeMdc);
                } else {
                    org.slf4j.MDC.remove("resumeId");
                }
            }

            Instant now = Instant.now();
            ResumeFixerSession session = new ResumeFixerSession();
            session.setOwnerId(ownerId);
            session.setAnalysisId(analysis.getId());
            session.setResumeId(resume.getId());
            session.setOriginalFileName(resume.getOriginalFileName());
            session.setOriginalDocumentType(resume.getDocumentType());
            if (resume.getStructuralAtsReport() != null) {
                session.setOriginalPageCount(resume.getStructuralAtsReport().pageCount());
            }
            session.setJobTitle(analysis.getJobTitle());
            // Snapshot immutable copy of original text; the source Resume entity is never modified
            session.setOriginalResumeText(resume.getExtractedText());
            if (resume.getStructuralAtsReport() != null
                    && resume.getStructuralAtsReport().detectedSections() != null) {
                session.setDetectedSections(new ArrayList<>(resume.getStructuralAtsReport().detectedSections()));
            }
            session.setOptimizationSummary(output.plan().optimizationSummary());

            List<FixerSuggestion> suggestions = new ArrayList<>();
            int idx = 1;
            for (GeneratedSuggestion generated : output.plan().suggestions()) {
                suggestions.add(new FixerSuggestion(
                        "sug-" + idx++,
                        generated.sectionId(),
                        generated.originalText(),
                        generated.proposedText(),
                        generated.reason(),
                        generated.relatedJobRequirement(),
                        generated.supportingEvidence(),
                        generated.changeType(),
                        generated.confidenceScore(),
                        generated.safeToAutoApply(),
                        generated.requiresCandidateConfirmation(),
                        now));
            }
            session.setSuggestions(suggestions);

            List<MissingSkillRecommendation> missingRecs = new ArrayList<>();
            if (output.plan().missingSkillGuidance() != null) {
                for (MissingSkillGuidance g : output.plan().missingSkillGuidance()) {
                    missingRecs.add(new MissingSkillRecommendation(
                            g.skillName(), g.relatedJobRequirement(), g.recommendation(), g.candidateActionNote()));
                }
            }
            session.setMissingSkillRecommendations(missingRecs);
            session.setRejectedByGuardrailCount(output.rejectedSuggestionCount());
            session.setModelMetadata(output.metadata());
            session.setRevisionNumber(1);
            session.setSessionStatus(FixerSessionStatus.ACTIVE);
            session.setResumeDeleted(false);
            session.setCreatedAt(now);
            session.setUpdatedAt(now);

            ResumeFixerSession saved = usageQuotaService.executeWithResumeLifecycleLock(
                    ownerId,
                    resume.getId(),
                    () -> {
                        boolean resumeStillExists =
                                resumeRepository.findByIdAndOwnerId(resume.getId(), ownerId).isPresent();
                        Analysis latestAnalysis =
                                analysisRepository.findByIdAndOwnerId(analysisId, ownerId).orElse(null);
                        if (!resumeStillExists || latestAnalysis == null || latestAnalysis.isResumeDeleted()) {
                            throw new HireLensException(
                                    ErrorCode.CONFLICT,
                                    "The source resume was deleted while generating optimization suggestions. "
                                            + "Fixer session creation was aborted so deleted resume text is not persisted.");
                        }
                        ResumeFixerSession persisted = sessionRepository.save(session);
                        usageQuotaService.recordFixerSessionCommitted(ownerId);
                        return persisted;
                    });
            log.info("Created Resume Fixer session sessionId={} analysisId={} suggestions={} filteredByGuardrail={}",
                    saved.getId(), analysisId, saved.getSuggestions().size(), saved.getRejectedByGuardrailCount());
            return FixerSessionResponse.from(saved);
        }
    }

    public FixerSessionListResponse listSessions(String analysisId) {
        return listSessions(analysisId, PaginationUtils.DEFAULT_PAGE, PaginationUtils.DEFAULT_SIZE);
    }

    public FixerSessionListResponse listSessions(String analysisId, int page, int size) {
        Pageable pageable = PaginationUtils.resolveCreatedAtDescPage(page, size);
        String ownerId = ownerContext.getCurrentOwnerId();
        List<ResumeFixerSession> sessions;
        long totalCount;
        if (StringUtils.hasText(analysisId)) {
            String trimmedAnalysisId = analysisId.trim();
            validateObjectId(trimmedAnalysisId, "analysisId");
            sessions = sessionRepository.findByOwnerIdAndAnalysisIdOrderByCreatedAtDesc(
                    ownerId, trimmedAnalysisId, pageable);
            totalCount = sessionRepository.countByOwnerIdAndAnalysisId(ownerId, trimmedAnalysisId);
        } else {
            sessions = sessionRepository.findByOwnerIdOrderByCreatedAtDesc(ownerId, pageable);
            totalCount = sessionRepository.countByOwnerId(ownerId);
        }
        List<FixerSessionSummary> summaries = sessions.stream()
                .map(FixerSessionSummary::from)
                .toList();
        if (totalCount == 0 && !summaries.isEmpty()) {
            totalCount = summaries.size();
        }
        boolean hasMore = PaginationUtils.hasMore(pageable.getPageNumber(), pageable.getPageSize(), totalCount);
        return new FixerSessionListResponse(
                summaries, totalCount, pageable.getPageNumber(), pageable.getPageSize(), hasMore);
    }

    public FixerSessionResponse getSession(String sessionId) {
        ResumeFixerSession session = loadOwnedSession(sessionId);
        return FixerSessionResponse.from(session);
    }

    public FixerSessionResponse approveSuggestion(String sessionId, String suggestionId) {
        ResumeFixerSession session = loadOwnedSession(sessionId);
        assertSessionActive(session);
        FixerSuggestion suggestion = findSuggestion(session, suggestionId);
        Instant now = Instant.now();
        SuggestionRevision revision = new SuggestionRevision(
                suggestion.getRevisionHistory().size() + 1,
                "APPROVED",
                suggestion.getActiveText(),
                suggestion.getActiveText(),
                now);
        ResumeFixerSession saved = mutationStore.approveSuggestion(
                        session.getId(), session.getOwnerId(), suggestionId, revision, now)
                .orElseThrow(this::invalidatedConflict);
        log.info("Approved suggestion sessionId={} suggestionId={} revision={}",
                saved.getId(), suggestionId, saved.getRevisionNumber());
        return FixerSessionResponse.from(saved);
    }

    public FixerSessionResponse rejectSuggestion(String sessionId, String suggestionId) {
        ResumeFixerSession session = loadOwnedSession(sessionId);
        assertSessionActive(session);
        FixerSuggestion suggestion = findSuggestion(session, suggestionId);
        Instant now = Instant.now();
        SuggestionRevision revision = new SuggestionRevision(
                suggestion.getRevisionHistory().size() + 1,
                "REJECTED",
                suggestion.getActiveText(),
                suggestion.getActiveText(),
                now);
        ResumeFixerSession saved = mutationStore.rejectSuggestion(
                        session.getId(), session.getOwnerId(), suggestionId, revision, now)
                .orElseThrow(this::invalidatedConflict);
        log.info("Rejected suggestion sessionId={} suggestionId={} revision={}",
                saved.getId(), suggestionId, saved.getRevisionNumber());
        return FixerSessionResponse.from(saved);
    }

    public FixerSessionResponse updateSuggestion(
            String sessionId, String suggestionId, UpdateSuggestionRequest request) {
        ResumeFixerSession session = loadOwnedSession(sessionId);
        assertSessionActive(session);
        FixerSuggestion suggestion = findSuggestion(session, suggestionId);
        Instant now = Instant.now();
        String updatedText = request.updatedText().trim();
        int nextVersion = suggestion.getRevisionHistory().size() + 1;
        List<SuggestionRevision> revisions = new ArrayList<>();
        revisions.add(new SuggestionRevision(
                nextVersion, "EDITED", suggestion.getActiveText(), updatedText, now));
        if (request.approve()) {
            revisions.add(new SuggestionRevision(
                    nextVersion + 1, "APPROVED", updatedText, updatedText, now));
        }
        ResumeFixerSession saved = mutationStore.editSuggestion(
                        session.getId(), session.getOwnerId(), suggestionId,
                        updatedText, request.approve(), revisions, now)
                .orElseThrow(this::invalidatedConflict);
        log.info("Updated suggestion sessionId={} suggestionId={} approve={} revision={}",
                saved.getId(), suggestionId, request.approve(), saved.getRevisionNumber());
        return FixerSessionResponse.from(saved);
    }

    public ResumePreviewResponse previewSession(String sessionId) {
        return previewSession(sessionId, ExportMode.PRESERVE_ORIGINAL_DESIGN);
    }

    public ResumePreviewResponse previewSession(String sessionId, ExportMode requestedMode) {
        ExportMode mode = requestedMode != null ? requestedMode : ExportMode.PRESERVE_ORIGINAL_DESIGN;
        ResumeFixerSession session = loadOwnedSession(sessionId);
        assertSessionActive(session);
        ResumePreviewResult preview = previewAssembler.assemble(session);
        Resume sourceResume = loadSourceResumeIfPresent(session);
        ExportPreservationReport report = buildPreservationReport(session, sourceResume, preview, mode);
        return ResumePreviewResponse.from(preview, session.getOriginalResumeText(), mode, report);
    }

    public ExportedResumeFile exportPdf(String sessionId) {
        return exportPdf(sessionId, ExportMode.PRESERVE_ORIGINAL_DESIGN);
    }

    public ExportedResumeFile exportPdf(String sessionId, ExportMode requestedMode) {
        ExportMode mode = requestedMode != null ? requestedMode : ExportMode.PRESERVE_ORIGINAL_DESIGN;
        if (mode == ExportMode.ATS_FRIENDLY_TEMPLATE) {
            return exportWithTemplate(sessionId, pdfExporter);
        }

        ResumeFixerSession session = loadOwnedSession(sessionId);
        assertSessionActive(session);
        Resume sourceResume = loadSourceResumeIfPresent(session);
        String sourceType = resolveSourceDocumentType(session, sourceResume);

        if ("DOCX".equalsIgnoreCase(sourceType)) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Preserve Original Design keeps DOCX resumes in DOCX format so native styles and alignment remain intact. "
                            + "Export DOCX in Preserve Original Design mode, or explicitly switch to ATS-Friendly Template mode for a rebuilt PDF.");
        }
        if (sourceResume == null || !sourceResume.hasOriginalFileBytes()) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Original PDF binary is unavailable for this resume (uploaded before original-file preservation was enabled). "
                            + "Re-upload your original PDF to use Preserve Original Design mode, or explicitly switch to ATS-Friendly Template mode.");
        }

        PreservePdfExporter.PreservationOutcome outcome =
                preservePdfExporter.evaluateAndExport(sourceResume.getOriginalFileBytes(), session);
        if (outcome.exportedBytes() == null) {
            throw buildManualReviewConflict(outcome.report());
        }

        String fileName = buildDownloadFileName(session.getOriginalFileName(), "pdf");
        log.info("Exported design-preserved PDF sessionId={} bytes={} linksPreserved={}",
                session.getId(), outcome.exportedBytes().length, outcome.report().hyperlinkAudit().preservedLinkCount());
        return new ExportedResumeFile(outcome.exportedBytes(), pdfExporter.contentType(), fileName);
    }

    public ExportedResumeFile exportDocx(String sessionId) {
        return exportDocx(sessionId, ExportMode.PRESERVE_ORIGINAL_DESIGN);
    }

    public ExportedResumeFile exportDocx(String sessionId, ExportMode requestedMode) {
        ExportMode mode = requestedMode != null ? requestedMode : ExportMode.PRESERVE_ORIGINAL_DESIGN;
        if (mode == ExportMode.ATS_FRIENDLY_TEMPLATE) {
            return exportWithTemplate(sessionId, docxExporter);
        }

        ResumeFixerSession session = loadOwnedSession(sessionId);
        assertSessionActive(session);
        Resume sourceResume = loadSourceResumeIfPresent(session);
        String sourceType = resolveSourceDocumentType(session, sourceResume);

        if ("PDF".equalsIgnoreCase(sourceType)) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Preserve Original Design keeps PDF resumes in PDF format rather than converting them to a different layout. "
                            + "Export PDF in Preserve Original Design mode, use the optional LaTeX (.tex) patcher, or explicitly switch to ATS-Friendly Template mode for a rebuilt DOCX.");
        }
        if (sourceResume == null || !sourceResume.hasOriginalFileBytes()) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Original DOCX binary is unavailable for this resume (uploaded before original-file preservation was enabled). "
                            + "Re-upload your original DOCX to use Preserve Original Design mode, or explicitly switch to ATS-Friendly Template mode.");
        }

        PreserveDocxExporter.PreservationOutcome outcome =
                preserveDocxExporter.evaluateAndExport(sourceResume.getOriginalFileBytes(), session);
        if (outcome.exportedBytes() == null) {
            throw buildManualReviewConflict(outcome.report());
        }

        String fileName = buildDownloadFileName(session.getOriginalFileName(), "docx");
        log.info("Exported design-preserved DOCX sessionId={} bytes={} linksPreserved={}",
                session.getId(), outcome.exportedBytes().length, outcome.report().hyperlinkAudit().preservedLinkCount());
        return new ExportedResumeFile(outcome.exportedBytes(), docxExporter.contentType(), fileName);
    }

    public ExportedResumeFile exportOriginal(String sessionId) {
        ResumeFixerSession session = loadOwnedSession(sessionId);
        assertSessionActive(session);
        Resume sourceResume = loadSourceResumeIfPresent(session);
        if (sourceResume == null || !sourceResume.hasOriginalFileBytes()) {
            throw new HireLensException(
                    ErrorCode.RESOURCE_NOT_FOUND,
                    "Original uploaded binary is not stored for this legacy resume. Re-upload the resume to retain the original file.");
        }
        String contentType = StringUtils.hasText(sourceResume.getMimeType())
                ? sourceResume.getMimeType()
                : ("DOCX".equalsIgnoreCase(sourceResume.getDocumentType())
                        ? docxExporter.contentType()
                        : pdfExporter.contentType());
        String fileName = StringUtils.hasText(sourceResume.getOriginalFileName())
                ? sourceResume.getOriginalFileName().replaceAll("[^a-zA-Z0-9._-]", "_")
                : "original_resume." + ("DOCX".equalsIgnoreCase(sourceResume.getDocumentType()) ? "docx" : "pdf");
        return new ExportedResumeFile(sourceResume.getOriginalFileBytes(), contentType, fileName);
    }

    public LatexPatchResult patchLatexSource(String sessionId, String latexSource) {
        ResumeFixerSession session = loadOwnedSession(sessionId);
        assertSessionActive(session);
        return latexSourcePatcher.patch(latexSource, session);
    }

    private ExportedResumeFile exportWithTemplate(String sessionId, ResumeDocumentExporter exporter) {
        ResumeFixerSession session = loadOwnedSession(sessionId);
        assertSessionActive(session);
        // Deterministic assembly guarantees ONLY approved changes ever reach ATS-template exports
        ResumePreviewResult preview = previewAssembler.assemble(session);
        byte[] bytes = exporter.export(preview);
        String fileName = buildDownloadFileName(session.getOriginalFileName(), exporter.fileExtension(), "_ats_template");
        log.info("Exported ATS-template resume sessionId={} format={} appliedSuggestions={} bytes={}",
                session.getId(), exporter.fileExtension(), preview.appliedSuggestionCount(), bytes.length);
        return new ExportedResumeFile(bytes, exporter.contentType(), fileName);
    }

    private Resume loadSourceResumeIfPresent(ResumeFixerSession session) {
        if (!StringUtils.hasText(session.getResumeId()) || !StringUtils.hasText(session.getOwnerId())) {
            return null;
        }
        return resumeRepository.findByIdAndOwnerId(session.getResumeId(), session.getOwnerId()).orElse(null);
    }

    private String resolveSourceDocumentType(ResumeFixerSession session, Resume sourceResume) {
        if (sourceResume != null && StringUtils.hasText(sourceResume.getDocumentType())) {
            return sourceResume.getDocumentType().trim().toUpperCase();
        }
        if (StringUtils.hasText(session.getOriginalDocumentType())) {
            return session.getOriginalDocumentType().trim().toUpperCase();
        }
        if (StringUtils.hasText(session.getOriginalFileName())
                && session.getOriginalFileName().toLowerCase().endsWith(".docx")) {
            return "DOCX";
        }
        return "PDF";
    }

    private ExportPreservationReport buildPreservationReport(
            ResumeFixerSession session,
            Resume sourceResume,
            ResumePreviewResult preview,
            ExportMode mode) {
        String sourceType = resolveSourceDocumentType(session, sourceResume);
        boolean hasOriginalBytes = sourceResume != null && sourceResume.hasOriginalFileBytes();
        int originalPages = resolveOriginalPageCount(session, sourceResume);
        int originalLinks = resolveOriginalLinkCount(sourceResume);

        if (mode == ExportMode.ATS_FRIENDLY_TEMPLATE) {
            int estimatedPages = originalPages;
            try {
                byte[] templatePdf = pdfExporter.export(preview);
                ParsedDocument parsedTemplate = pdfBoxParser.parse(templatePdf, session.getOriginalFileName());
                estimatedPages = Math.max(1, parsedTemplate.pageCount());
            } catch (RuntimeException ignored) {
                // Keep original estimate if template measurement fails
            }
            boolean pageChanged = estimatedPages != originalPages;
            List<String> warnings = new ArrayList<>();
            warnings.add("ATS-Friendly Template mode regenerates the document in a standard single-column Helvetica/Calibri layout. Original typography, centered headers, right-aligned dates/tech stacks, section rules, and custom spacing will NOT be preserved.");
            if (pageChanged) {
                warnings.add("Page count changes from " + originalPages + " page(s) in your original resume to "
                        + estimatedPages + " page(s) in ATS-Friendly Template mode.");
            }
            if (originalLinks > 0) {
                warnings.add("Clickable PDF/DOCX hyperlink annotations (" + originalLinks
                        + " link(s)) are not preserved as clickable annotations in ATS-Friendly Template mode.");
            }
            List<SuggestionPreservationStatus> checks = buildTemplateSuggestionChecks(session, preview);
            return new ExportPreservationReport(
                    ExportMode.ATS_FRIENDLY_TEMPLATE,
                    sourceType,
                    hasOriginalBytes,
                    PreservationStatus.ATS_TEMPLATE_REBUILD,
                    true,
                    false,
                    false,
                    originalPages,
                    estimatedPages,
                    pageChanged,
                    pageChanged && estimatedPages > originalPages,
                    true,
                    new HyperlinkAudit(
                            originalLinks,
                            0,
                            originalLinks > 0,
                            originalLinks > 0
                                    ? "Embedded clickable hyperlinks are omitted in ATS-Friendly Template mode."
                                    : "Original resume contains no embedded hyperlinks."),
                    List.copyOf(warnings),
                    checks);
        }

        // Mode A: PRESERVE_ORIGINAL_DESIGN
        if (!hasOriginalBytes) {
            List<String> warnings = List.of(
                    "Original uploaded binary is not available for this resume (uploaded before binary retention was enabled). Re-upload the original "
                            + sourceType
                            + " to enable Preserve Original Design mode, or switch to ATS-Friendly Template mode.");
            return new ExportPreservationReport(
                    ExportMode.PRESERVE_ORIGINAL_DESIGN,
                    sourceType,
                    false,
                    PreservationStatus.ORIGINAL_BINARY_UNAVAILABLE,
                    false,
                    false,
                    false,
                    originalPages,
                    originalPages,
                    false,
                    false,
                    true,
                    new HyperlinkAudit(originalLinks, 0, originalLinks > 0, "Original binary unavailable."),
                    warnings,
                    buildTemplateSuggestionChecks(session, preview));
        }

        if ("DOCX".equalsIgnoreCase(sourceType)) {
            return preserveDocxExporter.evaluateAndExport(sourceResume.getOriginalFileBytes(), session).report();
        }
        return preservePdfExporter.evaluateAndExport(sourceResume.getOriginalFileBytes(), session).report();
    }

    private List<SuggestionPreservationStatus> buildTemplateSuggestionChecks(
            ResumeFixerSession session, ResumePreviewResult preview) {
        Set<String> appliedSet = new LinkedHashSet<>(preview.appliedSuggestionIds());
        List<SuggestionPreservationStatus> checks = new ArrayList<>();
        for (FixerSuggestion s : session.getSuggestions()) {
            if (s.getStatus() != SuggestionStatus.APPROVED) {
                checks.add(new SuggestionPreservationStatus(
                        s.getId(), s.getSectionId(), s.getOriginalText(), null,
                        SuggestionApplyStatus.EXCLUDED_UNAPPROVED,
                        "Excluded because status is " + s.getStatus() + "."));
            } else if (appliedSet.contains(s.getId())) {
                checks.add(new SuggestionPreservationStatus(
                        s.getId(), s.getSectionId(), s.getOriginalText(), s.getActiveText(),
                        SuggestionApplyStatus.APPLIED_IN_PLACE,
                        "Applied in ATS-Friendly Template preview."));
            } else {
                checks.add(new SuggestionPreservationStatus(
                        s.getId(), s.getSectionId(), s.getOriginalText(), s.getActiveText(),
                        SuggestionApplyStatus.MANUAL_REVIEW_REQUIRED,
                        "Original text anchor did not match verbatim; skipped rather than duplicating content."));
            }
        }
        return List.copyOf(checks);
    }

    private HireLensException buildManualReviewConflict(ExportPreservationReport report) {
        List<String> blockedReasons = report.suggestionChecks().stream()
                .filter(c -> c.status() == SuggestionApplyStatus.MANUAL_REVIEW_REQUIRED)
                .map(c -> c.suggestionId() + ": " + c.reason())
                .toList();
        String detail = blockedReasons.isEmpty()
                ? "Export was blocked in Preserve Original Design mode to protect your original layout. Review layout warnings, use the optional LaTeX (.tex) patcher, download the untouched original file, or explicitly select ATS-Friendly Template mode."
                : "Blocked silent layout corruption in Preserve Original Design mode ("
                        + blockedReasons.size() + " approved edit(s) require manual review): "
                        + String.join(" | ", blockedReasons);
        return new HireLensException(ErrorCode.CONFLICT, detail);
    }

    private int resolveOriginalPageCount(ResumeFixerSession session, Resume sourceResume) {
        if (sourceResume != null && sourceResume.getStructuralAtsReport() != null
                && sourceResume.getStructuralAtsReport().pageCount() > 0) {
            return sourceResume.getStructuralAtsReport().pageCount();
        }
        if (session.getOriginalPageCount() != null && session.getOriginalPageCount() > 0) {
            return session.getOriginalPageCount();
        }
        return 1;
    }

    private int resolveOriginalLinkCount(Resume sourceResume) {
        if (sourceResume == null || sourceResume.getStructuralAtsReport() == null) {
            return 0;
        }
        if (sourceResume.getStructuralAtsReport().extractedLinks() != null
                && !sourceResume.getStructuralAtsReport().extractedLinks().isEmpty()) {
            return sourceResume.getStructuralAtsReport().extractedLinks().size();
        }
        return sourceResume.getStructuralAtsReport().detectedLinks() != null
                ? sourceResume.getStructuralAtsReport().detectedLinks().size()
                : 0;
    }

    private void assertSessionActive(ResumeFixerSession session) {
        if (session.isInvalidated() || !StringUtils.hasText(session.getOriginalResumeText())) {
            throw invalidatedConflict();
        }
    }

    private HireLensException invalidatedConflict() {
        return new HireLensException(
                ErrorCode.CONFLICT,
                "This Resume Fixer session has been invalidated because its source resume was deleted.");
    }

    private ResumeFixerSession loadOwnedSession(String sessionId) {
        validateObjectId(sessionId, "sessionId");
        String ownerId = ownerContext.getCurrentOwnerId();
        return sessionRepository.findByIdAndOwnerId(sessionId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND, "Resume fixer session not found."));
    }

    private FixerSuggestion findSuggestion(ResumeFixerSession session, String suggestionId) {
        if (!StringUtils.hasText(suggestionId)) {
            throw new HireLensException(ErrorCode.BAD_REQUEST, "suggestionId is required.");
        }
        return session.getSuggestions().stream()
                .filter(s -> suggestionId.equals(s.getId()))
                .findFirst()
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Suggestion '" + suggestionId + "' not found in this fixer session."));
    }

    private void validateObjectId(String id, String fieldName) {
        if (!StringUtils.hasText(id) || !ObjectId.isValid(id)) {
            throw new HireLensException(
                    ErrorCode.INVALID_IDENTIFIER,
                    "Invalid " + fieldName + " format.");
        }
    }

    private String buildDownloadFileName(String originalFileName, String extension) {
        return buildDownloadFileName(originalFileName, extension, "_optimized");
    }

    private String buildDownloadFileName(String originalFileName, String extension, String suffix) {
        String base = StringUtils.hasText(originalFileName) ? originalFileName : "resume";
        base = base.replaceAll("\\.(pdf|docx)$", "");
        base = base.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (base.isBlank()) {
            base = "resume";
        }
        return base + suffix + "." + extension;
    }

    @SuppressWarnings("unchecked")
    private Set<String> extractKnownMissingSkills(Analysis analysis) {
        Set<String> missing = new LinkedHashSet<>();

        AtsGatekeeperReport ats = analysis.getAtsGatekeeperReport();
        if (ats != null && ats.missingSkills() != null) {
            for (SkillFinding finding : ats.missingSkills()) {
                if (finding != null && StringUtils.hasText(finding.skill())) {
                    missing.add(finding.skill().trim());
                }
            }
        }

        if (analysis.getAgentReports() != null) {
            Object rawAts = analysis.getAgentReports().get("ATS_GATEKEEPER");
            if (rawAts instanceof AtsGatekeeperReport typedAts && typedAts.missingSkills() != null) {
                for (SkillFinding finding : typedAts.missingSkills()) {
                    if (finding != null && StringUtils.hasText(finding.skill())) {
                        missing.add(finding.skill().trim());
                    }
                }
            } else if (rawAts instanceof Map<?, ?> map) {
                Object ms = map.get("missingSkills");
                if (ms instanceof Collection<?> items) {
                    for (Object item : items) {
                        if (item instanceof Map<?, ?> skillMap) {
                            Object name = skillMap.get("skill");
                            if (name != null && StringUtils.hasText(name.toString())) {
                                missing.add(name.toString().trim());
                            }
                        } else if (item != null && StringUtils.hasText(item.toString())) {
                            missing.add(item.toString().trim());
                        }
                    }
                }
                Object kw = map.get("keywordAnalysis");
                if (kw instanceof Map<?, ?> kwMap && kwMap.get("missingImportantKeywords") instanceof Collection<?> kws) {
                    for (Object k : kws) {
                        if (k != null && StringUtils.hasText(k.toString())) {
                            missing.add(k.toString().trim());
                        }
                    }
                }
            }
        }
        return missing;
    }

    private List<String> extractReviewerHighlights(Analysis analysis) {
        List<String> highlights = new ArrayList<>();
        if (analysis.getAgentReports() == null || analysis.getAgentReports().isEmpty()) {
            return highlights;
        }
        for (Map.Entry<String, Object> entry : analysis.getAgentReports().entrySet()) {
            String agentKey = entry.getKey();
            Object report = entry.getValue();
            if (report instanceof Map<?, ?> map) {
                appendLimitedList(highlights, agentKey + " concerns", map.get("keyConcernsAndGaps"), 2);
                appendLimitedList(highlights, agentKey + " recommendations", map.get("actionableRecommendations"), 2);
                appendLimitedList(highlights, agentKey + " improvements", map.get("improvementAreas"), 2);
            }
        }
        return highlights;
    }

    private void appendLimitedList(List<String> target, String prefix, Object rawList, int limit) {
        if (!(rawList instanceof Collection<?> collection)) {
            return;
        }
        int added = 0;
        for (Object item : collection) {
            if (added >= limit) {
                break;
            }
            if (item != null && StringUtils.hasText(item.toString())) {
                target.add(prefix + ": " + item.toString().trim());
                added++;
            }
        }
    }
}
