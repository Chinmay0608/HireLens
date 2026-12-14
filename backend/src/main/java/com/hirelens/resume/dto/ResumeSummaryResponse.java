package com.hirelens.resume.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.model.StructuralAtsReport;
import java.time.Instant;

public record ResumeSummaryResponse(
        String id,
        String originalFileName,
        String documentType,
        String mimeType,
        long fileSizeBytes,
        String contentHash,
        int structuralScore,
        int pageCount,
        int wordCount,
        @JsonProperty("isLikelyScanned") boolean isLikelyScanned,
        int detectedSectionsCount,
        int detectedLinksCount,
        int formattingWarningsCount,
        String seniorityProfile,
        Instant createdAt) {

    public static ResumeSummaryResponse from(Resume resume) {
        StructuralAtsReport report = resume.getStructuralAtsReport();
        int linksCount = 0;
        if (report != null) {
            if (report.extractedLinks() != null && !report.extractedLinks().isEmpty()) {
                linksCount = report.extractedLinks().size();
            } else if (report.detectedLinks() != null) {
                linksCount = report.detectedLinks().size();
            }
        }
        return new ResumeSummaryResponse(
                resume.getId(),
                resume.getOriginalFileName(),
                resume.getDocumentType(),
                resume.getMimeType(),
                resume.getFileSizeBytes(),
                resume.getContentHash(),
                report != null ? report.structuralScore() : 0,
                report != null ? report.pageCount() : 0,
                report != null ? report.wordCount() : 0,
                report != null && report.isLikelyScanned(),
                report != null && report.detectedSections() != null ? report.detectedSections().size() : 0,
                linksCount,
                report != null && report.formattingWarnings() != null ? report.formattingWarnings().size() : 0,
                report != null ? report.seniorityProfile() : null,
                resume.getCreatedAt());
    }
}
