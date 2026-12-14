package com.hirelens.apply.draft.dto;

import com.hirelens.apply.draft.model.ApplicationDraft;
import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import java.time.Instant;
import java.util.List;

/**
 * Full metadata representation of an {@link ApplicationDraft} (never exposes raw binary bytes).
 */
public record ApplicationDraftResponse(
        String id,
        String jobId,
        String canonicalJobFingerprint,
        String company,
        String jobTitle,
        String canonicalApplyUrl,
        DraftWorkflowStatus workflowStatus,
        int version,
        String contentHash,
        ResumeArtifactSnapshotDto resumeSnapshot,
        List<DraftQuestionAnswerDto> questionAnswers,
        List<String> reviewBlockers,
        String activeApprovalTokenId,
        Integer approvedVersion,
        String approvedContentHash,
        String lastSubmissionError,
        String manualActionReason,
        Instant createdAt,
        Instant updatedAt) {

    public static ApplicationDraftResponse from(ApplicationDraft draft) {
        List<DraftQuestionAnswerDto> qas = draft.getQuestionAnswers() == null
                ? List.of()
                : draft.getQuestionAnswers().stream().map(DraftQuestionAnswerDto::from).toList();
        List<String> blockers = draft.getReviewBlockers() == null
                ? List.of()
                : List.copyOf(draft.getReviewBlockers());
        return new ApplicationDraftResponse(
                draft.getId(),
                draft.getJobId(),
                draft.getCanonicalJobFingerprint(),
                draft.getCompany(),
                draft.getJobTitle(),
                draft.getCanonicalApplyUrl(),
                draft.getWorkflowStatus(),
                draft.getVersion(),
                draft.getContentHash(),
                ResumeArtifactSnapshotDto.from(draft.getResumeSnapshot()),
                qas,
                blockers,
                draft.getActiveApprovalTokenId(),
                draft.getApprovedVersion(),
                draft.getApprovedContentHash(),
                draft.getLastSubmissionError(),
                draft.getManualActionReason(),
                draft.getCreatedAt(),
                draft.getUpdatedAt());
    }
}
