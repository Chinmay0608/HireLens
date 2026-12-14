package com.hirelens.agent.reviewer;

import java.util.List;

public record AtsGatekeeperReport(
        OverallAssessment overallAssessment,
        List<SkillFinding> matchedSkills,
        List<SkillFinding> partiallyMatchedSkills,
        List<SkillFinding> missingSkills,
        ExperienceAlignment experienceAlignment,
        EducationAlignment educationAlignment,
        KeywordAnalysis keywordAnalysis,
        List<String> strengths,
        List<String> improvementAreas,
        List<String> recommendations,
        List<EvidenceReference> evidenceReferences) {

    public enum MatchStatus {
        MATCHED,
        PARTIAL,
        MISSING
    }

    public enum RequirementType {
        REQUIRED,
        PREFERRED,
        OTHER
    }

    public enum ConfidenceLevel {
        HIGH,
        MEDIUM,
        LOW
    }

    public enum FitVerdict {
        STRONG_FIT,
        MODERATE_FIT,
        PARTIAL_FIT,
        WEAK_FIT
    }

    public enum ScreeningRisk {
        LOW,
        MODERATE,
        HIGH
    }

    public enum AlignmentLevel {
        STRONG,
        MODERATE,
        PARTIAL,
        WEAK,
        NOT_SPECIFIED
    }

    public record OverallAssessment(
            int alignmentScore,
            FitVerdict verdict,
            ScreeningRisk atsScreeningRisk,
            String summary) {
    }

    public record SkillFinding(
            String skill,
            RequirementType requirementType,
            MatchStatus matchStatus,
            String resumeEvidence,
            String explanation,
            ConfidenceLevel confidence) {
    }

    public record ExperienceAlignment(
            AlignmentLevel alignmentLevel,
            String relevantExperienceSummary,
            String responsibilityAlignmentSummary,
            List<String> alignedResponsibilities,
            List<String> experienceGaps,
            List<String> evidenceQuotes) {
    }

    public record EducationAlignment(
            AlignmentLevel alignmentLevel,
            String requiredQualifications,
            String observedQualifications,
            String explanation,
            String evidenceQuote) {
    }

    public record KeywordAnalysis(
            int estimatedCoveragePercent,
            List<String> contextuallyMatchedKeywords,
            List<String> missingPriorityKeywords,
            String contextNotes) {
    }

    public record EvidenceReference(
            String claim,
            String resumeExcerpt,
            String sectionHint) {
    }
}
