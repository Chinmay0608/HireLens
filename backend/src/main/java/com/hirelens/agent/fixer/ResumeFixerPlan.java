package com.hirelens.agent.fixer;

import java.util.List;

public record ResumeFixerPlan(
        String optimizationSummary,
        List<GeneratedSuggestion> suggestions,
        List<MissingSkillGuidance> missingSkillGuidance) {

    public record GeneratedSuggestion(
            String sectionId,
            String originalText,
            String proposedText,
            String reason,
            String relatedJobRequirement,
            String supportingEvidence,
            FixerChangeType changeType,
            int confidenceScore,
            boolean safeToAutoApply,
            boolean requiresCandidateConfirmation) {
    }

    public record MissingSkillGuidance(
            String skillName,
            String relatedJobRequirement,
            String recommendation,
            String candidateActionNote) {
    }
}
