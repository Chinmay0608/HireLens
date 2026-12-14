package com.hirelens.apply.draft;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.draft.dto.ApplicationDraftResponse;
import com.hirelens.apply.draft.model.ApplicationDraft;
import com.hirelens.apply.draft.model.DraftResumeSourceType;
import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import com.hirelens.apply.draft.repository.ApplicationDraftRepository;
import com.hirelens.apply.draft.service.ApplicationDraftService;
import com.hirelens.apply.draft.service.ApplicationDraftService.DeliverableResumeFile;
import com.hirelens.apply.evaluation.model.JobWorkflowStatus;
import com.hirelens.apply.evaluation.model.UserJobEvaluation;
import com.hirelens.apply.evaluation.repository.UserJobEvaluationRepository;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.HashUtils;
import com.hirelens.fixer.dto.ResumePreviewResponse;
import com.hirelens.fixer.export.ExportMode;
import com.hirelens.fixer.export.ExportPreservationReport;
import com.hirelens.fixer.export.ExportPreservationReport.HyperlinkAudit;
import com.hirelens.fixer.export.ExportPreservationReport.PreservationStatus;
import com.hirelens.fixer.model.FixerSessionStatus;
import com.hirelens.fixer.model.FixerSuggestion;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.model.SuggestionStatus;
import com.hirelens.fixer.repository.ResumeFixerSessionRepository;
import com.hirelens.fixer.service.ResumeFixerService;
import com.hirelens.fixer.service.ResumeFixerService.ExportedResumeFile;
import com.hirelens.resume.model.ExtractedLink;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.model.StructuralAtsReport;
import com.hirelens.resume.repository.ResumeRepository;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ApplicationDraftServiceTest {

    private ApplicationDraftRepository draftRepository;
    private DiscoveredJobRepository discoveredJobRepository;
    private UserJobEvaluationRepository evaluationRepository;
    private ResumeRepository resumeRepository;
    private ResumeFixerSessionRepository fixerSessionRepository;
    private ResumeFixerService resumeFixerService;
    private OwnerContext ownerContext;
    private ApplicationDraftService service;

    private String ownerId;
    private String jobId;
    private String resumeId;
    private String fixerSessionId;

    @BeforeEach
    void setUp() {
        draftRepository = mock(ApplicationDraftRepository.class);
        discoveredJobRepository = mock(DiscoveredJobRepository.class);
        evaluationRepository = mock(UserJobEvaluationRepository.class);
        resumeRepository = mock(ResumeRepository.class);
        fixerSessionRepository = mock(ResumeFixerSessionRepository.class);
        resumeFixerService = mock(ResumeFixerService.class);
        ownerContext = mock(OwnerContext.class);

        ownerId = new ObjectId().toHexString();
        jobId = new ObjectId().toHexString();
        resumeId = new ObjectId().toHexString();
        fixerSessionId = new ObjectId().toHexString();
        when(ownerContext.getCurrentOwnerId()).thenReturn(ownerId);

        service = new ApplicationDraftService(
                draftRepository,
                discoveredJobRepository,
                evaluationRepository,
                resumeRepository,
                fixerSessionRepository,
                resumeFixerService,
                ownerContext);
    }

    @Test
    void createDraftWithOriginalImmutableComputesSha256PromotesShortlistAndNeverMutatesResume() {
        byte[] pdfBytes = "%PDF-1.7 immutable original resume bytes".getBytes(StandardCharsets.UTF_8);
        DiscoveredJob job = buildJob(jobId, "fp-stripe-001", "Stripe", "Software Engineer");
        Resume resume = buildResume(resumeId, ownerId, "candidate_2027.pdf", pdfBytes, 91, 4);
        UserJobEvaluation eval = new UserJobEvaluation();
        eval.setId(new ObjectId().toHexString());
        eval.setOwnerId(ownerId);
        eval.setJobId(jobId);
        eval.setWorkflowStatus(JobWorkflowStatus.EVALUATED);

        when(discoveredJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(draftRepository.findByOwnerIdAndCanonicalJobFingerprint(ownerId, "fp-stripe-001"))
                .thenReturn(Optional.empty());
        when(resumeRepository.findByIdAndOwnerId(resumeId, ownerId)).thenReturn(Optional.of(resume));
        when(draftRepository.save(any(ApplicationDraft.class))).thenAnswer(inv -> {
            ApplicationDraft d = inv.getArgument(0);
            d.setId(new ObjectId().toHexString());
            return d;
        });
        when(evaluationRepository.findByOwnerIdAndJobId(ownerId, jobId)).thenReturn(Optional.of(eval));

        ApplicationDraftResponse response = service.createDraft(jobId, resumeId, null, null);

        String expectedSha = HashUtils.sha256Hex(pdfBytes);
        String expectedContentHash = ApplicationDraftService.computeContentHash("fp-stripe-001", expectedSha, Map.of());

        assertThat(response.workflowStatus()).isEqualTo(DraftWorkflowStatus.PREPARING);
        assertThat(response.version()).isEqualTo(1);
        assertThat(response.contentHash()).isEqualTo(expectedContentHash);
        assertThat(response.resumeSnapshot().sourceType()).isEqualTo(DraftResumeSourceType.ORIGINAL_IMMUTABLE);
        assertThat(response.resumeSnapshot().artifactSha256()).isEqualTo(expectedSha);
        assertThat(response.resumeSnapshot().structuralAtsScore()).isEqualTo(91);
        assertThat(response.resumeSnapshot().detectedLinkCount()).isEqualTo(4);
        assertThat(response.resumeSnapshot().preservationSafe()).isTrue();

        // Auto-promoted EVALUATED -> SHORTLISTED
        ArgumentCaptor<UserJobEvaluation> evalCaptor = ArgumentCaptor.forClass(UserJobEvaluation.class);
        verify(evaluationRepository).save(evalCaptor.capture());
        assertThat(evalCaptor.getValue().getWorkflowStatus()).isEqualTo(JobWorkflowStatus.SHORTLISTED);

        // Master Resume is NEVER mutated or saved
        verify(resumeRepository, never()).save(any());
    }

    @Test
    void createDraftWithFixerPreserveDesignBindsExportedBytesAndSurfacesPreservationWarnings() {
        byte[] origBytes = "%PDF-1.7 original".getBytes(StandardCharsets.UTF_8);
        byte[] tailoredBytes = "%PDF-1.7 tailored preserve-design".getBytes(StandardCharsets.UTF_8);
        DiscoveredJob job = buildJob(jobId, "fp-atlassian-002", "Atlassian", "Backend Engineer");
        Resume resume = buildResume(resumeId, ownerId, "latex_resume.pdf", origBytes, 89, 5);
        ResumeFixerSession session = buildApprovedFixerSession(fixerSessionId, ownerId, resumeId);

        ExportPreservationReport report = new ExportPreservationReport(
                ExportMode.PRESERVE_ORIGINAL_DESIGN,
                "PDF",
                true,
                PreservationStatus.FULL_PRESERVATION,
                true,
                true,
                false,
                1,
                1,
                false,
                false,
                true,
                new HyperlinkAudit(5, 5, false, "All 5 clickable links preserved."),
                List.of("LaTeX micro-kerning hint: verify line wrap on page 1."),
                List.of());
        ResumePreviewResponse preview = new ResumePreviewResponse(
                fixerSessionId, "analysis-1", resumeId, "latex_resume.pdf", "Backend Engineer",
                1, "original", "patched", List.of(), 1, 1, 0, 0, 1, List.of("sug-1"), true,
                ExportMode.PRESERVE_ORIGINAL_DESIGN, report);

        when(discoveredJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(draftRepository.findByOwnerIdAndCanonicalJobFingerprint(ownerId, "fp-atlassian-002"))
                .thenReturn(Optional.empty());
        when(resumeRepository.findByIdAndOwnerId(resumeId, ownerId)).thenReturn(Optional.of(resume));
        when(fixerSessionRepository.findByIdAndOwnerId(fixerSessionId, ownerId))
                .thenReturn(Optional.of(session));
        when(resumeFixerService.previewSession(fixerSessionId, ExportMode.PRESERVE_ORIGINAL_DESIGN))
                .thenReturn(preview);
        when(resumeFixerService.exportPdf(fixerSessionId, ExportMode.PRESERVE_ORIGINAL_DESIGN))
                .thenReturn(new ExportedResumeFile(tailoredBytes, "application/pdf", "latex_resume_optimized.pdf"));
        when(draftRepository.save(any(ApplicationDraft.class))).thenAnswer(inv -> {
            ApplicationDraft d = inv.getArgument(0);
            d.setId(new ObjectId().toHexString());
            return d;
        });
        when(evaluationRepository.findByOwnerIdAndJobId(ownerId, jobId)).thenReturn(Optional.empty());

        ApplicationDraftResponse response = service.createDraft(
                jobId, resumeId, fixerSessionId, DraftResumeSourceType.FIXER_PRESERVE_DESIGN);

        assertThat(response.resumeSnapshot().sourceType()).isEqualTo(DraftResumeSourceType.FIXER_PRESERVE_DESIGN);
        assertThat(response.resumeSnapshot().fixerSessionId()).isEqualTo(fixerSessionId);
        assertThat(response.resumeSnapshot().artifactSha256()).isEqualTo(HashUtils.sha256Hex(tailoredBytes));
        assertThat(response.resumeSnapshot().preservationSafe()).isTrue();
        assertThat(response.resumeSnapshot().preservationWarnings())
                .containsExactly("LaTeX micro-kerning hint: verify line wrap on page 1.");
    }

    @Test
    void createDraftRejectsDuplicateCanonicalJobFingerprintWith409AndExistingDraftId() {
        String existingDraftId = new ObjectId().toHexString();
        DiscoveredJob job = buildJob(jobId, "fp-dup-003", "Stripe", "Software Engineer");
        ApplicationDraft existing = new ApplicationDraft();
        existing.setId(existingDraftId);
        existing.setOwnerId(ownerId);
        existing.setCanonicalJobFingerprint("fp-dup-003");

        when(discoveredJobRepository.findById(jobId)).thenReturn(Optional.of(job));
        when(draftRepository.findByOwnerIdAndCanonicalJobFingerprint(ownerId, "fp-dup-003"))
                .thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.createDraft(
                jobId, resumeId, null, DraftResumeSourceType.ORIGINAL_IMMUTABLE))
                .isInstanceOf(HireLensException.class)
                .satisfies(ex -> {
                    HireLensException hle = (HireLensException) ex;
                    assertThat(hle.getErrorCode()).isEqualTo(ErrorCode.CONFLICT);
                    assertThat(hle.getProperties()).containsEntry("draftId", existingDraftId);
                    assertThat(hle.getProperties()).containsEntry("existingDraftId", existingDraftId);
                });
    }

    @Test
    void updateDraftResumeIncrementsVersionRecomputesContentHashAndRevokesApprovedStatus() {
        String draftId = new ObjectId().toHexString();
        byte[] oldBytes = "%PDF-1.7 version 1".getBytes(StandardCharsets.UTF_8);
        byte[] newBytes = "%PDF-1.7 version 2 updated".getBytes(StandardCharsets.UTF_8);

        ApplicationDraft existing = new ApplicationDraft();
        existing.setId(draftId);
        existing.setOwnerId(ownerId);
        existing.setJobId(jobId);
        existing.setCanonicalJobFingerprint("fp-swap-004");
        existing.setWorkflowStatus(DraftWorkflowStatus.APPROVED);
        existing.setVersion(1);
        existing.setContentHash(ApplicationDraftService.computeContentHash(
                "fp-swap-004", HashUtils.sha256Hex(oldBytes), Map.of()));
        existing.setResumeArtifactBytes(oldBytes);

        Resume newResume = buildResume(resumeId, ownerId, "resume_v2.pdf", newBytes, 94, 6);

        when(draftRepository.findByIdAndOwnerId(draftId, ownerId)).thenReturn(Optional.of(existing));
        when(resumeRepository.findByIdAndOwnerId(resumeId, ownerId)).thenReturn(Optional.of(newResume));
        when(draftRepository.save(any(ApplicationDraft.class))).thenAnswer(inv -> inv.getArgument(0));

        ApplicationDraftResponse updated = service.updateDraftResume(
                draftId, resumeId, null, DraftResumeSourceType.ORIGINAL_IMMUTABLE);

        assertThat(updated.version()).isEqualTo(2);
        assertThat(updated.workflowStatus()).isEqualTo(DraftWorkflowStatus.READY_FOR_REVIEW);
        assertThat(updated.resumeSnapshot().artifactSha256()).isEqualTo(HashUtils.sha256Hex(newBytes));
        assertThat(updated.contentHash()).isEqualTo(ApplicationDraftService.computeContentHash(
                "fp-swap-004", HashUtils.sha256Hex(newBytes), Map.of()));
    }

    @Test
    void loadDeliverableResumeBytesStreamsExactBytesAndEnforcesOwnerIsolation() {
        String draftId = new ObjectId().toHexString();
        byte[] expectedBytes = "%PDF-1.7 deliverable binary payload".getBytes(StandardCharsets.UTF_8);

        ApplicationDraft owned = new ApplicationDraft();
        owned.setId(draftId);
        owned.setOwnerId(ownerId);
        owned.setResumeArtifactBytes(expectedBytes);
        owned.setResumeSnapshot(new com.hirelens.apply.draft.model.ResumeArtifactSnapshot(
                resumeId, null, DraftResumeSourceType.ORIGINAL_IMMUTABLE,
                "candidate_final.pdf", "application/pdf",
                HashUtils.sha256Hex(expectedBytes), 90, 3, true, List.of(), Instant.now()));

        when(draftRepository.findByIdAndOwnerId(draftId, ownerId)).thenReturn(Optional.of(owned));

        DeliverableResumeFile file = service.loadDeliverableResumeBytes(draftId);
        assertThat(file.content()).isEqualTo(expectedBytes);
        assertThat(file.contentType()).isEqualTo("application/pdf");
        assertThat(file.filename()).isEqualTo("candidate_final.pdf");
        assertThat(file.artifactSha256()).isEqualTo(HashUtils.sha256Hex(expectedBytes));

        // Another user cannot download this draft's file
        String otherDraftId = new ObjectId().toHexString();
        when(draftRepository.findByIdAndOwnerId(eq(otherDraftId), eq(ownerId))).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.loadDeliverableResumeBytes(otherDraftId))
                .isInstanceOf(HireLensException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    private static DiscoveredJob buildJob(String id, String fp, String company, String title) {
        DiscoveredJob job = new DiscoveredJob();
        job.setId(id);
        job.setCanonicalJobFingerprint(fp);
        job.setCompany(company);
        job.setTitle(title);
        job.setCanonicalApplyUrl("https://boards.greenhouse.io/example/jobs/1");
        return job;
    }

    private static Resume buildResume(
            String id, String ownerId, String fileName, byte[] bytes, int atsScore, int linkCount) {
        List<ExtractedLink> links = java.util.stream.IntStream.range(0, linkCount)
                .mapToObj(i -> new ExtractedLink(
                        "https://example.com/link-" + i,
                        "Link " + i,
                        ExtractedLink.LinkSource.PDF_ANNOTATION,
                        1,
                        null))
                .toList();
        StructuralAtsReport report = new StructuralAtsReport(
                atsScore, 1, 420, List.of("EXPERIENCE", "SKILLS"), List.of(), List.of(),
                true, true, List.of(), false, List.of(), "FRESHER",
                "disclaimer", List.of(), List.of(), List.of(), links);

        Resume r = new Resume();
        r.setId(id);
        r.setOwnerId(ownerId);
        r.setOriginalFileName(fileName);
        r.setMimeType("application/pdf");
        r.setDocumentType("PDF");
        r.setFileSizeBytes(bytes.length);
        r.setOriginalFileBytes(bytes);
        r.setStructuralAtsReport(report);
        return r;
    }

    private static ResumeFixerSession buildApprovedFixerSession(
            String id, String ownerId, String resumeId) {
        ResumeFixerSession s = new ResumeFixerSession();
        s.setId(id);
        s.setOwnerId(ownerId);
        s.setResumeId(resumeId);
        s.setOriginalFileName("latex_resume.pdf");
        s.setOriginalDocumentType("PDF");
        s.setSessionStatus(FixerSessionStatus.ACTIVE);
        FixerSuggestion sug = new FixerSuggestion();
        sug.setId("sug-1");
        sug.setSectionId("EXPERIENCE");
        sug.setOriginalText("Built API");
        sug.setProposedText("Built Java Spring Boot API");
        sug.setActiveText("Built Java Spring Boot API");
        sug.setStatus(SuggestionStatus.APPROVED);
        s.setSuggestions(List.of(sug));
        return s;
    }
}
