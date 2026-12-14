package com.hirelens.apply.draft.service;

import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.draft.dto.ApplicationDraftListResponse;
import com.hirelens.apply.draft.dto.ApplicationDraftResponse;
import com.hirelens.apply.draft.model.ApplicationDraft;
import com.hirelens.apply.draft.model.DraftQuestionAnswer;
import com.hirelens.apply.draft.model.DraftResumeSourceType;
import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import com.hirelens.apply.draft.model.ResumeArtifactSnapshot;
import com.hirelens.apply.draft.repository.ApplicationDraftRepository;
import com.hirelens.apply.evaluation.model.JobWorkflowStatus;
import com.hirelens.apply.evaluation.repository.UserJobEvaluationRepository;
import com.hirelens.apply.submission.model.AuditActor;
import com.hirelens.apply.submission.model.AuditEventType;
import com.hirelens.apply.submission.service.ApplicationApprovalService;
import com.hirelens.apply.submission.service.ApplicationAuditService;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.HashUtils;
import com.hirelens.common.util.PaginationUtils;
import com.hirelens.fixer.dto.ResumePreviewResponse;
import com.hirelens.fixer.export.ExportMode;
import com.hirelens.fixer.export.ExportPreservationReport;
import com.hirelens.fixer.export.ExportPreservationReport.PreservationStatus;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.model.SuggestionStatus;
import com.hirelens.fixer.repository.ResumeFixerSessionRepository;
import com.hirelens.fixer.service.ResumeFixerService;
import com.hirelens.fixer.service.ResumeFixerService.ExportedResumeFile;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.model.StructuralAtsReport;
import com.hirelens.resume.repository.ResumeRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Manages per-user {@link ApplicationDraft} creation, immutable resume binding, safe Resume Fixer
 * tailoring integration, versioned content hashing, and deliverable artifact streaming.
 */
@Service
public class ApplicationDraftService {

    private static final String PDF_MIME = "application/pdf";
    private static final String DOCX_MIME =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private final ApplicationDraftRepository draftRepository;
    private final DiscoveredJobRepository discoveredJobRepository;
    private final UserJobEvaluationRepository evaluationRepository;
    private final ResumeRepository resumeRepository;
    private final ResumeFixerSessionRepository fixerSessionRepository;
    private final ResumeFixerService resumeFixerService;
    private final OwnerContext ownerContext;
    private final ApplicationApprovalService approvalService;
    private final ApplicationAuditService auditService;

    public ApplicationDraftService(
            ApplicationDraftRepository draftRepository,
            DiscoveredJobRepository discoveredJobRepository,
            UserJobEvaluationRepository evaluationRepository,
            ResumeRepository resumeRepository,
            ResumeFixerSessionRepository fixerSessionRepository,
            ResumeFixerService resumeFixerService,
            OwnerContext ownerContext) {
        this(
                draftRepository,
                discoveredJobRepository,
                evaluationRepository,
                resumeRepository,
                fixerSessionRepository,
                resumeFixerService,
                ownerContext,
                null,
                null);
    }

    @Autowired
    public ApplicationDraftService(
            ApplicationDraftRepository draftRepository,
            DiscoveredJobRepository discoveredJobRepository,
            UserJobEvaluationRepository evaluationRepository,
            ResumeRepository resumeRepository,
            ResumeFixerSessionRepository fixerSessionRepository,
            ResumeFixerService resumeFixerService,
            OwnerContext ownerContext,
            ApplicationApprovalService approvalService,
            ApplicationAuditService auditService) {
        this.draftRepository = draftRepository;
        this.discoveredJobRepository = discoveredJobRepository;
        this.evaluationRepository = evaluationRepository;
        this.resumeRepository = resumeRepository;
        this.fixerSessionRepository = fixerSessionRepository;
        this.resumeFixerService = resumeFixerService;
        this.ownerContext = ownerContext;
        this.approvalService = approvalService;
        this.auditService = auditService;
    }

    public record DeliverableResumeFile(
            byte[] content,
            String contentType,
            String filename,
            String artifactSha256) {
    }

    private record ResolvedResumeArtifact(
            ResumeArtifactSnapshot snapshot,
            byte[] deliverableBytes) {
    }

    public ApplicationDraftResponse createDraft(
            String jobId,
            String resumeId,
            String fixerSessionId,
            DraftResumeSourceType requestedSourceType) {
        String normalizedJobId = requireValidObjectId(jobId, "jobId");
        String normalizedResumeId = requireValidObjectId(resumeId, "resumeId");
        DraftResumeSourceType sourceType = requestedSourceType == null
                ? DraftResumeSourceType.ORIGINAL_IMMUTABLE
                : requestedSourceType;
        String ownerId = ownerContext.getCurrentOwnerId();

        DiscoveredJob job = discoveredJobRepository.findById(normalizedJobId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Discovered job not found for jobId: " + normalizedJobId));

        String fingerprint = job.getCanonicalJobFingerprint();
        if (!StringUtils.hasText(fingerprint)) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Discovered job is missing a canonicalJobFingerprint and cannot be bound to a draft.");
        }

        // Reject duplicate draft for the same (ownerId, canonicalJobFingerprint) with 409 + existing draftId
        Optional<ApplicationDraft> existingOpt =
                draftRepository.findByOwnerIdAndCanonicalJobFingerprint(ownerId, fingerprint);
        if (existingOpt.isPresent()) {
            throw duplicateDraftConflict(existingOpt.get().getId());
        }

        Instant now = Instant.now();
        ResolvedResumeArtifact resolved = resolveResumeArtifact(
                ownerId, normalizedResumeId, fixerSessionId, sourceType, now);

        ApplicationDraft draft = new ApplicationDraft();
        draft.setOwnerId(ownerId);
        draft.setJobId(job.getId());
        draft.setCanonicalJobFingerprint(fingerprint);
        draft.setCompany(job.getCompany());
        draft.setJobTitle(job.getTitle());
        draft.setCanonicalApplyUrl(job.getCanonicalApplyUrl());
        draft.setWorkflowStatus(DraftWorkflowStatus.PREPARING);
        draft.setVersion(1);
        draft.setResumeSnapshot(resolved.snapshot());
        draft.setResumeArtifactBytes(resolved.deliverableBytes());
        draft.setCanonicalAnswers(Map.of());
        draft.setContentHash(computeContentHash(
                fingerprint, resolved.snapshot().getArtifactSha256(), draft.getCanonicalAnswers()));
        draft.setCreatedAt(now);
        draft.setUpdatedAt(now);

        ApplicationDraft saved;
        try {
            saved = draftRepository.save(draft);
        } catch (DuplicateKeyException ex) {
            String existingId = draftRepository
                    .findByOwnerIdAndCanonicalJobFingerprint(ownerId, fingerprint)
                    .map(ApplicationDraft::getId)
                    .orElse(null);
            throw duplicateDraftConflict(existingId);
        }

        // Automatically promote UserJobEvaluation from EVALUATED -> SHORTLISTED
        evaluationRepository.findByOwnerIdAndJobId(ownerId, job.getId()).ifPresent(eval -> {
            if (eval.getWorkflowStatus() == JobWorkflowStatus.EVALUATED) {
                eval.setWorkflowStatus(JobWorkflowStatus.SHORTLISTED);
                eval.setUpdatedAt(now);
                evaluationRepository.save(eval);
            }
        });

        if (auditService != null) {
            auditService.recordEvent(
                    ownerId,
                    saved.getId(),
                    AuditEventType.DRAFT_CREATED,
                    saved.getVersion(),
                    saved.getContentHash(),
                    AuditActor.CANDIDATE_WEB,
                    "Created application draft bound to " + resolved.snapshot().getSourceType().name() + ".",
                    Map.of("sourceType", resolved.snapshot().getSourceType().name()));
        }

        return ApplicationDraftResponse.from(saved);
    }

    public ApplicationDraftListResponse listDrafts(DraftWorkflowStatus status, int page, int size) {
        if (page < 0) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Query parameter 'page' must be greater than or equal to 0.");
        }
        if (page > PaginationUtils.MAX_PAGE) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Query parameter 'page' must not exceed " + PaginationUtils.MAX_PAGE + ".");
        }
        int clampedSize = PaginationUtils.clampSize(size);
        Pageable pageable = PageRequest.of(page, clampedSize, Sort.by(Sort.Direction.DESC, "updatedAt"));
        String ownerId = ownerContext.getCurrentOwnerId();

        List<ApplicationDraft> drafts;
        long totalCount;
        if (status != null) {
            drafts = draftRepository.findSummariesByOwnerIdAndWorkflowStatusOrderByUpdatedAtDesc(
                    ownerId, status, pageable);
            totalCount = draftRepository.countByOwnerIdAndWorkflowStatus(ownerId, status);
        } else {
            drafts = draftRepository.findSummariesByOwnerIdOrderByUpdatedAtDesc(ownerId, pageable);
            totalCount = draftRepository.countByOwnerId(ownerId);
        }

        List<ApplicationDraftResponse> items = drafts.stream()
                .map(ApplicationDraftResponse::from)
                .toList();

        return new ApplicationDraftListResponse(
                items,
                totalCount,
                page,
                clampedSize,
                PaginationUtils.hasMore(page, clampedSize, totalCount));
    }

    public ApplicationDraftResponse getDraft(String draftId) {
        String normalizedDraftId = requireValidObjectId(draftId, "draftId");
        String ownerId = ownerContext.getCurrentOwnerId();

        ApplicationDraft draft = draftRepository.findMetadataByIdAndOwnerId(normalizedDraftId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Application draft not found for draftId: " + normalizedDraftId));

        return ApplicationDraftResponse.from(draft);
    }

    public ApplicationDraftResponse updateDraftResume(
            String draftId,
            String resumeId,
            String fixerSessionId,
            DraftResumeSourceType requestedSourceType) {
        String normalizedDraftId = requireValidObjectId(draftId, "draftId");
        String normalizedResumeId = requireValidObjectId(resumeId, "resumeId");
        DraftResumeSourceType sourceType = requestedSourceType == null
                ? DraftResumeSourceType.ORIGINAL_IMMUTABLE
                : requestedSourceType;
        String ownerId = ownerContext.getCurrentOwnerId();

        ApplicationDraft draft = draftRepository.findByIdAndOwnerId(normalizedDraftId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Application draft not found for draftId: " + normalizedDraftId));

        if (draft.getWorkflowStatus() == DraftWorkflowStatus.SUBMITTED_CONFIRMED
                || draft.getWorkflowStatus() == DraftWorkflowStatus.SUBMISSION_IN_PROGRESS) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Cannot change bound resume while submission is in progress or already confirmed.");
        }

        Instant now = Instant.now();
        ResolvedResumeArtifact resolved = resolveResumeArtifact(
                ownerId, normalizedResumeId, fixerSessionId, sourceType, now);

        draft.setResumeSnapshot(resolved.snapshot());
        draft.setResumeArtifactBytes(resolved.deliverableBytes());
        draft.setVersion(Math.max(1, draft.getVersion()) + 1);
        draft.setContentHash(computeContentHashForDraft(
                draft.getCanonicalJobFingerprint(),
                resolved.snapshot().getArtifactSha256(),
                draft.getQuestionAnswers(),
                draft.getCanonicalAnswers()));
        if (approvalService != null) {
            approvalService.invalidateApprovalOnMutation(
                    draft, "Approval automatically invalidated because bound resume artifact was changed.", now);
        } else if (draft.getWorkflowStatus() == DraftWorkflowStatus.APPROVED) {
            draft.setActiveApprovalTokenId(null);
            draft.setApprovedVersion(null);
            draft.setApprovedContentHash(null);
            draft.setWorkflowStatus(DraftWorkflowStatus.READY_FOR_REVIEW);
        }
        draft.recalculateWorkflowStatus();
        draft.setUpdatedAt(now);

        ApplicationDraft saved = draftRepository.save(draft);
        if (auditService != null) {
            auditService.recordEvent(
                    ownerId,
                    saved.getId(),
                    AuditEventType.RESUME_CHANGED,
                    saved.getVersion(),
                    saved.getContentHash(),
                    AuditActor.CANDIDATE_WEB,
                    "Updated bound resume snapshot to " + resolved.snapshot().getSourceType().name() + ".",
                    Map.of("sourceType", resolved.snapshot().getSourceType().name()));
        }
        return ApplicationDraftResponse.from(saved);
    }

    public DeliverableResumeFile loadDeliverableResumeBytes(String draftId) {
        String normalizedDraftId = requireValidObjectId(draftId, "draftId");
        String ownerId = ownerContext.getCurrentOwnerId();

        ApplicationDraft draft = draftRepository.findByIdAndOwnerId(normalizedDraftId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Application draft not found for draftId: " + normalizedDraftId));

        ResumeArtifactSnapshot snapshot = draft.getResumeSnapshot();
        if (snapshot == null || !draft.hasResumeArtifactBytes()) {
            throw new HireLensException(
                    ErrorCode.RESOURCE_NOT_FOUND,
                    "Bound resume artifact bytes are unavailable for this application draft.");
        }

        byte[] bytes = draft.getResumeArtifactBytes();
        String contentType = StringUtils.hasText(snapshot.getMimeType())
                ? snapshot.getMimeType()
                : PDF_MIME;
        String filename = sanitizeFileName(snapshot.getFilename(), contentType);
        return new DeliverableResumeFile(bytes, contentType, filename, snapshot.getArtifactSha256());
    }

    /**
     * Deterministic SHA-256 content hash over {@code canonicalJobFingerprint | resumeArtifactSha256 | sortedCanonicalAnswers}.
     */
    public static String computeContentHash(
            String canonicalJobFingerprint,
            String resumeArtifactSha256,
            Map<String, String> canonicalAnswers) {
        String fp = canonicalJobFingerprint == null ? "" : canonicalJobFingerprint.trim();
        String sha = resumeArtifactSha256 == null ? "" : resumeArtifactSha256.trim();
        String sortedAnswers = "";
        if (canonicalAnswers != null && !canonicalAnswers.isEmpty()) {
            TreeMap<String, String> sorted = new TreeMap<>();
            canonicalAnswers.forEach((k, v) -> {
                if (k != null) {
                    sorted.put(k.trim(), v == null ? "" : v.trim());
                }
            });
            sortedAnswers = sorted.entrySet().stream()
                    .map(e -> e.getKey() + "=" + e.getValue())
                    .collect(Collectors.joining("&"));
        }
        return HashUtils.sha256Hex(fp + "|" + sha + "|" + sortedAnswers);
    }

    /**
     * Deterministic SHA-256 content hash over {@code canonicalJobFingerprint | resumeArtifactSha256 | sortedCanonicalQuestionAnswers},
     * capturing {@code questionId}, {@code label}, {@code answerText}, {@code source},
     * {@code sensitivityLevel}, and {@code confirmedByCandidate} for every question.
     */
    public static String computeContentHashForDraft(
            String canonicalJobFingerprint,
            String resumeArtifactSha256,
            List<DraftQuestionAnswer> questionAnswers,
            Map<String, String> legacyCanonicalAnswers) {
        if (questionAnswers == null || questionAnswers.isEmpty()) {
            return computeContentHash(canonicalJobFingerprint, resumeArtifactSha256, legacyCanonicalAnswers);
        }
        String fp = canonicalJobFingerprint == null ? "" : canonicalJobFingerprint.trim();
        String sha = resumeArtifactSha256 == null ? "" : resumeArtifactSha256.trim();
        String canonicalQuestions = questionAnswers.stream()
                .filter(qa -> qa != null)
                .sorted(Comparator.comparing(qa -> qa.getQuestionId() == null ? "" : qa.getQuestionId()))
                .map(qa -> String.join(
                        "\u001F",
                        safeTrim(qa.getQuestionId()),
                        safeTrim(qa.getLabel()),
                        safeTrim(qa.getAnswerText()),
                        qa.getSource().name(),
                        qa.getSensitivityLevel().name(),
                        String.valueOf(qa.isConfirmedByCandidate())))
                .collect(Collectors.joining("\u001E"));
        return HashUtils.sha256Hex(fp + "|" + sha + "|" + canonicalQuestions);
    }

    private static String safeTrim(String val) {
        return val == null ? "" : val.trim();
    }

    private ResolvedResumeArtifact resolveResumeArtifact(
            String ownerId,
            String resumeId,
            String fixerSessionId,
            DraftResumeSourceType sourceType,
            Instant now) {
        Resume resume = resumeRepository.findByIdAndOwnerId(resumeId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Resume not found for resumeId: " + resumeId));

        StructuralAtsReport report = resume.getStructuralAtsReport();
        Integer structuralScore = report != null ? report.structuralScore() : null;
        int detectedLinkCount = resolveLinkCount(report);

        if (sourceType == DraftResumeSourceType.ORIGINAL_IMMUTABLE) {
            if (!resume.hasOriginalFileBytes()) {
                throw new HireLensException(
                        ErrorCode.CONFLICT,
                        "Original immutable file bytes are unavailable for this legacy resume. "
                                + "Re-upload your PDF/DOCX resume before creating an application draft.");
            }
            byte[] bytes = resume.getOriginalFileBytes();
            String mimeType = resolveMimeType(resume);
            String filename = sanitizeFileName(resume.getOriginalFileName(), mimeType);
            String sha256 = HashUtils.sha256Hex(bytes);

            ResumeArtifactSnapshot snapshot = new ResumeArtifactSnapshot(
                    resume.getId(),
                    null,
                    DraftResumeSourceType.ORIGINAL_IMMUTABLE,
                    filename,
                    mimeType,
                    sha256,
                    structuralScore,
                    detectedLinkCount,
                    true,
                    List.of(),
                    now);
            return new ResolvedResumeArtifact(snapshot, bytes);
        }

        // FIXER_PRESERVE_DESIGN or FIXER_ATS_TEMPLATE
        if (!StringUtils.hasText(fixerSessionId)) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "fixerSessionId is required when sourceType is " + sourceType.name() + ".");
        }
        String normalizedSessionId = requireValidObjectId(fixerSessionId, "fixerSessionId");
        ResumeFixerSession session = fixerSessionRepository.findByIdAndOwnerId(normalizedSessionId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Resume Fixer session not found for fixerSessionId: " + normalizedSessionId));

        if (session.isInvalidated()) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Selected Resume Fixer session has been invalidated because its source resume was deleted.");
        }
        if (StringUtils.hasText(session.getResumeId()) && !resume.getId().equals(session.getResumeId())) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Selected Resume Fixer session does not belong to the chosen resumeId.");
        }

        long approvedCount = session.getSuggestions().stream()
                .filter(s -> s.getStatus() == SuggestionStatus.APPROVED)
                .count();
        if (approvedCount == 0) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Selected Resume Fixer session has no approved suggestions yet. "
                            + "Approve at least one suggestion or use Original Immutable Resume.");
        }

        ExportMode exportMode = sourceType == DraftResumeSourceType.FIXER_ATS_TEMPLATE
                ? ExportMode.ATS_FRIENDLY_TEMPLATE
                : ExportMode.PRESERVE_ORIGINAL_DESIGN;

        ResumePreviewResponse preview = resumeFixerService.previewSession(session.getId(), exportMode);
        ExportPreservationReport preservationReport = preview != null ? preview.preservationReport() : null;

        boolean isDocx = isDocxResume(resume, session);
        ExportedResumeFile exported = isDocx
                ? resumeFixerService.exportDocx(session.getId(), exportMode)
                : resumeFixerService.exportPdf(session.getId(), exportMode);

        if (exported == null || exported.content() == null || exported.content().length == 0) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Resume Fixer export produced no deliverable bytes.");
        }

        List<String> warnings = collectPreservationWarnings(sourceType, preservationReport);
        boolean preservationSafe = isPreservationSafe(sourceType, preservationReport);
        String sha256 = HashUtils.sha256Hex(exported.content());
        String filename = sanitizeFileName(exported.fileName(), exported.contentType());

        ResumeArtifactSnapshot snapshot = new ResumeArtifactSnapshot(
                resume.getId(),
                session.getId(),
                sourceType,
                filename,
                exported.contentType(),
                sha256,
                structuralScore,
                detectedLinkCount,
                preservationSafe,
                warnings,
                now);
        return new ResolvedResumeArtifact(snapshot, exported.content());
    }

    private static List<String> collectPreservationWarnings(
            DraftResumeSourceType sourceType, ExportPreservationReport report) {
        Set<String> warnings = new LinkedHashSet<>();
        if (report != null) {
            if (report.layoutWarnings() != null) {
                for (String w : report.layoutWarnings()) {
                    if (StringUtils.hasText(w)) {
                        warnings.add(w.trim());
                    }
                }
            }
            if (report.pageCountChanged()) {
                warnings.add("Page count changed from " + report.originalPageCount()
                        + " to " + report.estimatedOutputPageCount() + " page(s).");
            }
            if (report.overflowDetected()) {
                warnings.add("Layout overflow risk detected; verify the exported resume before submission.");
            }
            if (report.hyperlinkAudit() != null && report.hyperlinkAudit().brokenLinkRisk()) {
                warnings.add(StringUtils.hasText(report.hyperlinkAudit().detail())
                        ? report.hyperlinkAudit().detail()
                        : "Hyperlink preservation risk detected.");
            }
        }
        if (sourceType == DraftResumeSourceType.FIXER_ATS_TEMPLATE && warnings.isEmpty()) {
            warnings.add("ATS-Friendly Template mode rebuilds the document layout; original typography and embedded hyperlinks are not preserved.");
        }
        return new ArrayList<>(warnings);
    }

    private static boolean isPreservationSafe(
            DraftResumeSourceType sourceType, ExportPreservationReport report) {
        if (sourceType == DraftResumeSourceType.FIXER_ATS_TEMPLATE) {
            return false;
        }
        if (report == null) {
            return true;
        }
        boolean brokenLinkRisk = report.hyperlinkAudit() != null && report.hyperlinkAudit().brokenLinkRisk();
        return report.status() == PreservationStatus.FULL_PRESERVATION
                && !report.pageCountChanged()
                && !report.overflowDetected()
                && !brokenLinkRisk;
    }

    private static int resolveLinkCount(StructuralAtsReport report) {
        if (report == null) {
            return 0;
        }
        if (report.extractedLinks() != null && !report.extractedLinks().isEmpty()) {
            return report.extractedLinks().size();
        }
        return report.detectedLinks() != null ? report.detectedLinks().size() : 0;
    }

    private static boolean isDocxResume(Resume resume, ResumeFixerSession session) {
        if (resume != null && "DOCX".equalsIgnoreCase(resume.getDocumentType())) {
            return true;
        }
        if (session != null && "DOCX".equalsIgnoreCase(session.getOriginalDocumentType())) {
            return true;
        }
        return resume != null
                && StringUtils.hasText(resume.getOriginalFileName())
                && resume.getOriginalFileName().toLowerCase().endsWith(".docx");
    }

    private static String resolveMimeType(Resume resume) {
        if (StringUtils.hasText(resume.getMimeType())) {
            return resume.getMimeType();
        }
        return "DOCX".equalsIgnoreCase(resume.getDocumentType()) ? DOCX_MIME : PDF_MIME;
    }

    private static String sanitizeFileName(String rawName, String mimeType) {
        String defaultExt = DOCX_MIME.equalsIgnoreCase(mimeType) ? ".docx" : ".pdf";
        if (!StringUtils.hasText(rawName)) {
            return "resume" + defaultExt;
        }
        String sanitized = rawName.trim().replaceAll("[^a-zA-Z0-9._-]", "_");
        if (sanitized.isBlank()) {
            return "resume" + defaultExt;
        }
        return sanitized;
    }

    private static HireLensException duplicateDraftConflict(String existingDraftId) {
        Map<String, Object> props = StringUtils.hasText(existingDraftId)
                ? Map.of("draftId", existingDraftId, "existingDraftId", existingDraftId)
                : Map.of();
        return new HireLensException(
                ErrorCode.CONFLICT,
                "An application draft already exists for this job posting.",
                props);
    }

    private static String requireValidObjectId(String value, String fieldName) {
        if (!StringUtils.hasText(value) || !ObjectId.isValid(value.trim())) {
            throw new HireLensException(
                    ErrorCode.INVALID_IDENTIFIER,
                    "Invalid " + fieldName + " format: '" + value + "'. Expected a 24-character hex identifier.");
        }
        return value.trim();
    }
}
