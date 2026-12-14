package com.hirelens.resume.service;

import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.HashUtils;
import com.hirelens.common.util.PaginationUtils;
import com.hirelens.common.util.TextSanitizer;
import com.hirelens.config.ResumeIngestionProperties;
import com.hirelens.config.StructuralAtsProperties;
import com.hirelens.limits.service.UsageQuotaService;
import com.hirelens.resume.dto.DeleteResumeResponse;
import com.hirelens.resume.dto.ResumeDetailResponse;
import com.hirelens.resume.dto.ResumeListResponse;
import com.hirelens.resume.dto.ResumeSummaryResponse;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.model.StructuralAtsReport;
import com.hirelens.resume.parser.DocumentParser;
import com.hirelens.resume.parser.DocumentParserFactory;
import com.hirelens.resume.parser.ParsedDocument;
import com.hirelens.resume.parser.StructuralAtsAnalyzer;
import com.hirelens.resume.repository.ResumeRepository;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ResumeService {

    private final FileValidationService fileValidationService;
    private final DocumentParserFactory documentParserFactory;
    private final StructuralAtsAnalyzer structuralAtsAnalyzer;
    private final ResumeRepository resumeRepository;
    private final ResumeDeletionPolicyHandler deletionPolicyHandler;
    private final OwnerContext ownerContext;
    private final ResumeIngestionProperties ingestionProperties;
    private final StructuralAtsProperties atsProperties;
    private final UsageQuotaService usageQuotaService;

    public ResumeService(
            FileValidationService fileValidationService,
            DocumentParserFactory documentParserFactory,
            StructuralAtsAnalyzer structuralAtsAnalyzer,
            ResumeRepository resumeRepository,
            ResumeDeletionPolicyHandler deletionPolicyHandler,
            OwnerContext ownerContext,
            ResumeIngestionProperties ingestionProperties,
            StructuralAtsProperties atsProperties) {
        this(
                fileValidationService,
                documentParserFactory,
                structuralAtsAnalyzer,
                resumeRepository,
                deletionPolicyHandler,
                ownerContext,
                ingestionProperties,
                atsProperties,
                UsageQuotaService.unlimited());
    }

    @Autowired
    public ResumeService(
            FileValidationService fileValidationService,
            DocumentParserFactory documentParserFactory,
            StructuralAtsAnalyzer structuralAtsAnalyzer,
            ResumeRepository resumeRepository,
            ResumeDeletionPolicyHandler deletionPolicyHandler,
            OwnerContext ownerContext,
            ResumeIngestionProperties ingestionProperties,
            StructuralAtsProperties atsProperties,
            UsageQuotaService usageQuotaService) {
        this.fileValidationService = fileValidationService;
        this.documentParserFactory = documentParserFactory;
        this.structuralAtsAnalyzer = structuralAtsAnalyzer;
        this.resumeRepository = resumeRepository;
        this.deletionPolicyHandler = deletionPolicyHandler;
        this.ownerContext = ownerContext;
        this.ingestionProperties = ingestionProperties;
        this.atsProperties = atsProperties;
        this.usageQuotaService = usageQuotaService;
    }

    public ResumeDetailResponse uploadResume(MultipartFile file, String requestedSeniorityProfile) {
        String resolvedProfile = validateAndResolveSeniorityProfile(requestedSeniorityProfile);
        String ownerId = ownerContext.getCurrentOwnerId();
        usageQuotaService.assertResumeStorageAvailableFast(ownerId);
        FileValidationService.ValidatedFile validated = fileValidationService.validate(file);

        DocumentParser parser = documentParserFactory.getParser(validated.documentType());
        ParsedDocument parsed = parser.parse(validated.bytes(), validated.originalFileName());

        int nonWhitespaceChars = TextSanitizer.countNonWhitespaceChars(parsed.extractedText());
        if (nonWhitespaceChars < ingestionProperties.getMinExtractedChars()) {
            if (parsed.likelyScanned() || parsed.hasEmbeddedImages()) {
                throw new HireLensException(
                        ErrorCode.UNPROCESSABLE_DOCUMENT,
                        "This PDF appears to be scanned or image-only with insufficient selectable text ("
                                + nonWhitespaceChars + " characters). Please upload a text-based PDF or DOCX resume.");
            }
            throw new HireLensException(
                    ErrorCode.UNPROCESSABLE_DOCUMENT,
                    "Uploaded document contains no meaningful extractable text (found "
                            + nonWhitespaceChars + " non-whitespace characters).");
        }

        String contentHash = HashUtils.sha256Hex(parsed.extractedText());
        boolean duplicateContent = resumeRepository.existsByOwnerIdAndContentHash(ownerId, contentHash);

        StructuralAtsReport atsReport = structuralAtsAnalyzer.analyze(parsed, resolvedProfile);

        Resume entity = new Resume(
                ownerId,
                validated.originalFileName(),
                validated.canonicalMimeType(),
                validated.documentType().name(),
                validated.fileSizeBytes(),
                contentHash,
                parsed.extractedText(),
                atsReport);
        entity.setOriginalFileBytes(validated.bytes());
        if (entity.getCreatedAt() == null) {
            entity.setCreatedAt(Instant.now());
        }

        Resume saved = usageQuotaService.executeWithResumeStorageGuard(
                ownerId, () -> resumeRepository.save(entity));
        return ResumeDetailResponse.from(saved, duplicateContent);
    }

    public ResumeListResponse listResumes() {
        return listResumes(PaginationUtils.DEFAULT_PAGE, PaginationUtils.DEFAULT_SIZE);
    }

    public ResumeListResponse listResumes(int page, int size) {
        Pageable pageable = PaginationUtils.resolveCreatedAtDescPage(page, size);
        String ownerId = ownerContext.getCurrentOwnerId();
        List<ResumeSummaryResponse> items = resumeRepository
                .findSummariesByOwnerIdOrderByCreatedAtDesc(ownerId, pageable)
                .stream()
                .map(ResumeSummaryResponse::from)
                .toList();
        long totalCount = resumeRepository.countByOwnerId(ownerId);
        if (totalCount == 0 && !items.isEmpty()) {
            totalCount = items.size();
        }
        boolean hasMore = PaginationUtils.hasMore(pageable.getPageNumber(), pageable.getPageSize(), totalCount);
        return new ResumeListResponse(items, totalCount, pageable.getPageNumber(), pageable.getPageSize(), hasMore);
    }

    public ResumeDetailResponse getResume(String id) {
        validateObjectId(id);
        String ownerId = ownerContext.getCurrentOwnerId();
        Resume resume = resumeRepository.findByIdAndOwnerId(id, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Resume not found for id: " + id));
        return ResumeDetailResponse.from(resume, false);
    }

    public DeleteResumeResponse deleteResume(String id, boolean cascade) {
        validateObjectId(id);
        String ownerId = ownerContext.getCurrentOwnerId();
        return usageQuotaService.executeWithResumeLifecycleLock(ownerId, id, () -> {
            Resume resume = resumeRepository.findByIdAndOwnerId(id, ownerId)
                    .orElseThrow(() -> new HireLensException(
                            ErrorCode.RESOURCE_NOT_FOUND,
                            "Resume not found for id: " + id));

            Instant deletedAt = Instant.now();
            long affectedAnalyses = deletionPolicyHandler.handleReferencingAnalyses(resume, cascade, deletedAt);
            long affectedFixerSessions = deletionPolicyHandler.handleReferencingFixerSessions(resume, cascade, deletedAt);
            long affectedApplyDrafts = deletionPolicyHandler.handleReferencingApplyDrafts(resume, cascade, deletedAt);
            resumeRepository.deleteByIdAndOwnerId(id, ownerId);

            return new DeleteResumeResponse(
                    id,
                    cascade ? "CASCADE" : "PRESERVE_ANALYSES",
                    affectedAnalyses,
                    affectedFixerSessions,
                    affectedApplyDrafts,
                    deletedAt);
        });
    }

    private void validateObjectId(String id) {
        if (id == null || !ObjectId.isValid(id)) {
            throw new HireLensException(
                    ErrorCode.INVALID_IDENTIFIER,
                    "Invalid resume id format: '" + id + "'. Expected a 24-character hex identifier.");
        }
    }

    private String validateAndResolveSeniorityProfile(String requestedProfile) {
        if (requestedProfile == null || requestedProfile.isBlank()) {
            return atsProperties.getDefaultSeniorityProfile();
        }
        String normalized = requestedProfile.trim().toUpperCase(Locale.ROOT);
        if (!atsProperties.getProfiles().containsKey(normalized)) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Unsupported seniorityProfile '" + requestedProfile + "'. Allowed values: "
                            + atsProperties.getProfiles().keySet());
        }
        return normalized;
    }
}
