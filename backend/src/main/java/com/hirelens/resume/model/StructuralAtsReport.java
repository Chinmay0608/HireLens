package com.hirelens.resume.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import org.springframework.data.annotation.PersistenceCreator;

public record StructuralAtsReport(
        int structuralScore,
        int pageCount,
        int wordCount,
        List<String> detectedSections,
        List<String> missingRequiredSections,
        List<String> missingOptionalSections,
        boolean hasEmail,
        boolean hasPhone,
        List<String> detectedLinks,
        @JsonProperty("isLikelyScanned") boolean isLikelyScanned,
        List<String> formattingWarnings,
        String seniorityProfile,
        String disclaimer,
        List<ComponentScore> componentScores,
        List<ScoreDeduction> deductions,
        List<String> recommendations,
        List<ExtractedLink> extractedLinks) {

    @PersistenceCreator
    public StructuralAtsReport {
        detectedSections = detectedSections == null ? List.of() : List.copyOf(detectedSections);
        missingRequiredSections = missingRequiredSections == null ? List.of() : List.copyOf(missingRequiredSections);
        missingOptionalSections = missingOptionalSections == null ? List.of() : List.copyOf(missingOptionalSections);
        detectedLinks = detectedLinks == null ? List.of() : List.copyOf(detectedLinks);
        formattingWarnings = formattingWarnings == null ? List.of() : List.copyOf(formattingWarnings);
        componentScores = componentScores == null ? List.of() : List.copyOf(componentScores);
        deductions = deductions == null ? List.of() : List.copyOf(deductions);
        recommendations = recommendations == null ? List.of() : List.copyOf(recommendations);
        extractedLinks = extractedLinks == null ? List.of() : List.copyOf(extractedLinks);
    }

    /**
     * Backward-compatible 16-argument constructor for callers and tests without structured link metadata.
     */
    public StructuralAtsReport(
            int structuralScore,
            int pageCount,
            int wordCount,
            List<String> detectedSections,
            List<String> missingRequiredSections,
            List<String> missingOptionalSections,
            boolean hasEmail,
            boolean hasPhone,
            List<String> detectedLinks,
            boolean isLikelyScanned,
            List<String> formattingWarnings,
            String seniorityProfile,
            String disclaimer,
            List<ComponentScore> componentScores,
            List<ScoreDeduction> deductions,
            List<String> recommendations) {
        this(
                structuralScore,
                pageCount,
                wordCount,
                detectedSections,
                missingRequiredSections,
                missingOptionalSections,
                hasEmail,
                hasPhone,
                detectedLinks,
                isLikelyScanned,
                formattingWarnings,
                seniorityProfile,
                disclaimer,
                componentScores,
                deductions,
                recommendations,
                List.of());
    }

    public record ComponentScore(
            String key,
            String label,
            int earnedPoints,
            int maxPoints,
            String summary) {
    }

    public record ScoreDeduction(
            String componentKey,
            int pointsDeducted,
            String reason,
            String severity) {
    }
}
