package com.hirelens.fixer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hirelens.agent.fixer.FixerChangeType;
import com.hirelens.agent.fixer.ResumeFixerAgent;
import com.hirelens.agent.fixer.ResumeFixerAgent.FixerExecutionOutput;
import com.hirelens.agent.fixer.ResumeFixerPlan;
import com.hirelens.agent.fixer.ResumeFixerPlan.GeneratedSuggestion;
import com.hirelens.agent.fixer.ResumeFixerPlan.MissingSkillGuidance;
import com.hirelens.ai.AiExecutionMetadata;
import com.hirelens.analysis.model.Analysis;
import com.hirelens.analysis.model.AnalysisStatus;
import com.hirelens.analysis.repository.AnalysisRepository;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.fixer.dto.CreateFixerSessionRequest;
import com.hirelens.fixer.dto.FixerSessionResponse;
import com.hirelens.fixer.dto.ResumePreviewResponse;
import com.hirelens.fixer.dto.UpdateSuggestionRequest;
import com.hirelens.fixer.export.DocxResumeExporter;
import com.hirelens.fixer.export.PdfResumeExporter;
import com.hirelens.fixer.model.FixerSessionStatus;
import com.hirelens.fixer.model.FixerSuggestion;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.model.SuggestionStatus;
import com.hirelens.fixer.repository.ResumeFixerSessionRepository;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.repository.ResumeRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ResumeFixerServiceTest {

    private ResumeFixerSessionRepository sessionRepository;
    private FixerSessionMutationStore mutationStore;
    private AnalysisRepository analysisRepository;
    private ResumeRepository resumeRepository;
    private OwnerContext ownerContext;
    private ResumeFixerAgent fixerAgent;
    private ResumeFixerService service;

    @BeforeEach
    void setUp() {
        sessionRepository = mock(ResumeFixerSessionRepository.class);
        mutationStore = mock(FixerSessionMutationStore.class);
        analysisRepository = mock(AnalysisRepository.class);
        resumeRepository = mock(ResumeRepository.class);
        ownerContext = mock(OwnerContext.class);
        fixerAgent = mock(ResumeFixerAgent.class);
        when(ownerContext.getCurrentOwnerId()).thenReturn("owner-A");

        service = new ResumeFixerService(
                sessionRepository,
                mutationStore,
                analysisRepository,
                resumeRepository,
                ownerContext,
                fixerAgent,
                new ResumePreviewAssembler(),
                new PdfResumeExporter(),
                new DocxResumeExporter());
    }

    @Test
    void createsSessionWithoutModifyingOriginalResumeAndTracksApproveRejectAndManualEdit() {
        String analysisId = new ObjectId().toHexString();
        String resumeId = new ObjectId().toHexString();
        String sessionId = new ObjectId().toHexString();
        String originalText = "Alex Mercer\nSUMMARY\nJava backend developer.\nEXPERIENCE\n- Built APIs with Java 21.";

        Resume resume = new Resume("owner-A", "alex.pdf", "application/pdf", "PDF", 1024L, "h1", originalText, null);
        resume.setId(resumeId);

        Analysis analysis = new Analysis();
        analysis.setId(analysisId);
        analysis.setOwnerId("owner-A");
        analysis.setResumeId(resumeId);
        analysis.setJobTitle("Java Backend Engineer");
        analysis.setJobDescription("Need Java 21 and Spring Boot engineer.");
        analysis.setAnalysisStatus(AnalysisStatus.COMPLETED);

        when(analysisRepository.findByIdAndOwnerId(analysisId, "owner-A")).thenReturn(Optional.of(analysis));
        when(resumeRepository.findByIdAndOwnerId(resumeId, "owner-A")).thenReturn(Optional.of(resume));

        ResumeFixerPlan plan = new ResumeFixerPlan(
                "Improved summary and experience bullet clarity.",
                List.of(
                        new GeneratedSuggestion(
                                "SUMMARY",
                                "Java backend developer.",
                                "Java 21 Backend Engineer specializing in APIs.",
                                "Clarifies role framing",
                                "Java Backend Engineer",
                                "Java backend developer.",
                                FixerChangeType.SUMMARY_IMPROVEMENT,
                                90,
                                true,
                                false),
                        new GeneratedSuggestion(
                                "EXPERIENCE",
                                "- Built APIs with Java 21.",
                                "- Engineered production APIs with Java 21.",
                                "Stronger action verb",
                                "Java 21 APIs",
                                "Built APIs with Java 21.",
                                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                                88,
                                true,
                                false)),
                List.of(new MissingSkillGuidance(
                        "Kafka", "Event streaming", "Add only if genuinely used", "Requires confirmation")));

        AiExecutionMetadata meta = new AiExecutionMetadata(
                "google-gemini", "gemini-3.1-flash-lite", "v1", 900L, 400, 220, 620, 1, "SUCCESS");
        when(fixerAgent.generatePlan(any())).thenReturn(new FixerExecutionOutput(plan, 0, List.of(), meta));

        final ResumeFixerSession[] stored = new ResumeFixerSession[1];
        when(sessionRepository.save(any(ResumeFixerSession.class))).thenAnswer(inv -> {
            ResumeFixerSession s = inv.getArgument(0);
            if (s.getId() == null) {
                s.setId(sessionId);
            }
            stored[0] = s;
            return s;
        });

        FixerSessionResponse created = service.createSession(new CreateFixerSessionRequest(analysisId));
        assertThat(created.id()).isEqualTo(sessionId);
        assertThat(created.sessionStatus()).isEqualTo(FixerSessionStatus.ACTIVE);
        assertThat(created.progress().total()).isEqualTo(2);
        assertThat(created.progress().pending()).isEqualTo(2);
        assertThat(created.originalResumeUnchanged()).isTrue();
        verify(resumeRepository, never()).save(any());
        assertThat(resume.getExtractedText()).isEqualTo(originalText);

        when(sessionRepository.findByIdAndOwnerId(sessionId, "owner-A")).thenAnswer(inv -> Optional.of(stored[0]));

        when(mutationStore.editSuggestion(anyString(), anyString(), anyString(), anyString(), anyBoolean(), anyList(), any()))
                .thenAnswer(inv -> {
                    String sugId = inv.getArgument(2);
                    String updatedText = inv.getArgument(3);
                    boolean approve = inv.getArgument(4);
                    Instant now = inv.getArgument(6);
                    stored[0].getSuggestions().stream()
                            .filter(s -> s.getId().equals(sugId))
                            .findFirst().orElseThrow()
                            .editText(updatedText, approve, now);
                    stored[0].setRevisionNumber(stored[0].getRevisionNumber() + 1);
                    return Optional.of(stored[0]);
                });

        when(mutationStore.rejectSuggestion(anyString(), anyString(), anyString(), any(), any()))
                .thenAnswer(inv -> {
                    String sugId = inv.getArgument(2);
                    Instant now = inv.getArgument(4);
                    stored[0].getSuggestions().stream()
                            .filter(s -> s.getId().equals(sugId))
                            .findFirst().orElseThrow()
                            .reject(now);
                    stored[0].setRevisionNumber(stored[0].getRevisionNumber() + 1);
                    return Optional.of(stored[0]);
                });

        // Manual edit + approve sug-1
        FixerSessionResponse afterEdit = service.updateSuggestion(
                sessionId, "sug-1", new UpdateSuggestionRequest("Java 21 Backend Software Engineer.", true));
        assertThat(afterEdit.revisionNumber()).isEqualTo(2);
        assertThat(afterEdit.suggestions().get(0).manuallyEdited()).isTrue();
        assertThat(afterEdit.suggestions().get(0).activeText()).isEqualTo("Java 21 Backend Software Engineer.");
        assertThat(afterEdit.suggestions().get(0).status()).isEqualTo(SuggestionStatus.APPROVED);
        assertThat(afterEdit.suggestions().get(0).revisionHistory())
                .extracting("action")
                .containsExactly("GENERATED", "EDITED", "APPROVED");

        // Reject sug-2
        FixerSessionResponse afterReject = service.rejectSuggestion(sessionId, "sug-2");
        assertThat(afterReject.progress().approved()).isEqualTo(1);
        assertThat(afterReject.progress().rejected()).isEqualTo(1);
        assertThat(afterReject.progress().pending()).isZero();

        // Preview contains ONLY manually edited & approved sug-1, NOT rejected sug-2
        ResumePreviewResponse preview = service.previewSession(sessionId);
        assertThat(preview.previewText()).contains("Java 21 Backend Software Engineer.");
        assertThat(preview.previewText()).contains("- Built APIs with Java 21.");
        assertThat(preview.previewText()).doesNotContain("Engineered production APIs");
        assertThat(resume.getExtractedText()).isEqualTo(originalText);
    }

    @Test
    void blocksApproveRejectEditPreviewAndExportsWith409WhenSessionIsInvalidated() {
        String sessionId = new ObjectId().toHexString();
        ResumeFixerSession invalidated = new ResumeFixerSession();
        invalidated.setId(sessionId);
        invalidated.setOwnerId("owner-A");
        invalidated.setSessionStatus(FixerSessionStatus.INVALIDATED);
        invalidated.setResumeDeleted(true);
        invalidated.setInvalidatedAt(Instant.now());
        invalidated.setOriginalResumeText(null);
        FixerSuggestion scrubbed = new FixerSuggestion();
        scrubbed.setId("sug-1");
        scrubbed.setStatus(SuggestionStatus.APPROVED);
        invalidated.setSuggestions(List.of(scrubbed));

        when(sessionRepository.findByIdAndOwnerId(sessionId, "owner-A")).thenReturn(Optional.of(invalidated));

        // Reading minimal metadata still succeeds
        FixerSessionResponse detail = service.getSession(sessionId);
        assertThat(detail.sessionStatus()).isEqualTo(FixerSessionStatus.INVALIDATED);
        assertThat(detail.resumeDeleted()).isTrue();

        // Mutating, previewing, and exporting are all blocked with 409 CONFLICT
        assertThatThrownBy(() -> service.approveSuggestion(sessionId, "sug-1"))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
        assertThatThrownBy(() -> service.rejectSuggestion(sessionId, "sug-1"))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
        assertThatThrownBy(() -> service.updateSuggestion(sessionId, "sug-1", new UpdateSuggestionRequest("edit", false)))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
        assertThatThrownBy(() -> service.previewSession(sessionId))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
        assertThatThrownBy(() -> service.exportPdf(sessionId))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
        assertThatThrownBy(() -> service.exportDocx(sessionId))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    void returns409ConflictWhenSessionIsInvalidatedConcurrentlyDuringMutation() {
        String sessionId = new ObjectId().toHexString();
        ResumeFixerSession active = new ResumeFixerSession();
        active.setId(sessionId);
        active.setOwnerId("owner-A");
        active.setSessionStatus(FixerSessionStatus.ACTIVE);
        active.setOriginalResumeText("Alex Mercer\nSUMMARY\nJava dev.");
        active.setSuggestions(List.of(new FixerSuggestion(
                "sug-1", "SUMMARY", "Java dev.", "Java engineer.", "Reason", "Req", "Java dev.",
                FixerChangeType.SUMMARY_IMPROVEMENT, 90, true, false, Instant.now())));

        when(sessionRepository.findByIdAndOwnerId(sessionId, "owner-A")).thenReturn(Optional.of(active));
        // Simulates concurrent DELETE marking session INVALIDATED before atomic findAndModify ran
        when(mutationStore.approveSuggestion(anyString(), anyString(), anyString(), any(), any()))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.approveSuggestion(sessionId, "sug-1"))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    void enforcesOwnershipChecksAcrossDifferentOwners() {
        String sessionId = new ObjectId().toHexString();
        when(ownerContext.getCurrentOwnerId()).thenReturn("owner-B");
        when(sessionRepository.findByIdAndOwnerId(sessionId, "owner-B")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getSession(sessionId))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

        assertThatThrownBy(() -> service.exportPdf(sessionId))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void rejectsFixerCreationWhenSourceResumeWasDeleted() {
        String analysisId = new ObjectId().toHexString();
        Analysis analysis = new Analysis();
        analysis.setId(analysisId);
        analysis.setOwnerId("owner-A");
        analysis.setAnalysisStatus(AnalysisStatus.COMPLETED);
        analysis.setResumeDeleted(true);
        analysis.setResumeDeletedAt(Instant.now());

        when(analysisRepository.findByIdAndOwnerId(analysisId, "owner-A")).thenReturn(Optional.of(analysis));

        assertThatThrownBy(() -> service.createSession(new CreateFixerSessionRequest(analysisId)))
                .isInstanceOf(HireLensException.class)
                .extracting(ex -> ((HireLensException) ex).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }
}
