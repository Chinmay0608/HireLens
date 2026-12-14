package com.hirelens.fixer.dto;

import com.hirelens.agent.fixer.FixerChangeType;
import com.hirelens.ai.AiExecutionMetadata;
import com.hirelens.fixer.model.FixerSessionStatus;
import com.hirelens.fixer.model.FixerSuggestion;
import com.hirelens.fixer.model.MissingSkillRecommendation;
import com.hirelens.fixer.model.ResumeFixerSession;
import com.hirelens.fixer.model.SuggestionRevision;
import com.hirelens.fixer.model.SuggestionStatus;
import java.time.Instant;
import java.util.List;

public record FixerSessionResponse(
        String id,
        String analysisId,
        String resumeId,
        String originalFileName,
        String jobTitle,
        String optimizationSummary,
        List<SuggestionResponse> suggestions,
        List<MissingSkillRecommendation> missingSkillRecommendations,
        ApprovalProgress progress,
        int rejectedByGuardrailCount,
        int revisionNumber,
        boolean originalResumeUnchanged,
        FixerSessionStatus sessionStatus,
        boolean resumeDeleted,
        Instant invalidatedAt,
        String invalidationReason,
        AiExecutionMetadata modelMetadata,
        Instant createdAt,
        Instant updatedAt) {

    public record ApprovalProgress(
            int total,
            int approved,
            int pending,
            int rejected,
            int safeToAutoApplyCount,
            int requiresConfirmationCount) {
    }

    public record SuggestionResponse(
            String id,
            String sectionId,
            String originalText,
            String proposedText,
            String activeText,
            boolean manuallyEdited,
            String reason,
            String relatedJobRequirement,
            String supportingEvidence,
            FixerChangeType changeType,
            int confidenceScore,
            boolean safeToAutoApply,
            boolean requiresCandidateConfirmation,
            SuggestionStatus status,
            Instant decidedAt,
            List<SuggestionRevision> revisionHistory) {

        public static SuggestionResponse from(FixerSuggestion s) {
            return new SuggestionResponse(
                    s.getId(),
                    s.getSectionId(),
                    s.getOriginalText(),
                    s.getProposedText(),
                    s.getActiveText(),
                    s.isManuallyEdited(),
                    s.getReason(),
                    s.getRelatedJobRequirement(),
                    s.getSupportingEvidence(),
                    s.getChangeType(),
                    s.getConfidenceScore(),
                    s.isSafeToAutoApply(),
                    s.isRequiresCandidateConfirmation(),
                    s.getStatus(),
                    s.getDecidedAt(),
                    List.copyOf(s.getRevisionHistory()));
        }
    }

    public static FixerSessionResponse from(ResumeFixerSession session) {
        List<FixerSuggestion> list = session.getSuggestions();
        int approved = 0;
        int pending = 0;
        int rejected = 0;
        int safeAuto = 0;
        int requiresConfirm = 0;

        for (FixerSuggestion s : list) {
            if (s.getStatus() == SuggestionStatus.APPROVED) {
                approved++;
            } else if (s.getStatus() == SuggestionStatus.REJECTED) {
                rejected++;
            } else {
                pending++;
            }
            if (s.isSafeToAutoApply()) {
                safeAuto++;
            }
            if (s.isRequiresCandidateConfirmation()) {
                requiresConfirm++;
            }
        }

        return new FixerSessionResponse(
                session.getId(),
                session.getAnalysisId(),
                session.getResumeId(),
                session.getOriginalFileName(),
                session.getJobTitle(),
                session.getOptimizationSummary(),
                list.stream().map(SuggestionResponse::from).toList(),
                List.copyOf(session.getMissingSkillRecommendations()),
                new ApprovalProgress(list.size(), approved, pending, rejected, safeAuto, requiresConfirm),
                session.getRejectedByGuardrailCount(),
                session.getRevisionNumber(),
                !session.isInvalidated(),
                session.getSessionStatus(),
                session.isResumeDeleted(),
                session.getInvalidatedAt(),
                session.getInvalidationReason(),
                session.getModelMetadata(),
                session.getCreatedAt(),
                session.getUpdatedAt());
    }
}
