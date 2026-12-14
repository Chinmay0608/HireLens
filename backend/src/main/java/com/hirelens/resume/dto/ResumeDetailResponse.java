package com.hirelens.resume.dto;

import com.hirelens.resume.model.Resume;
import com.hirelens.resume.model.StructuralAtsReport;
import java.time.Instant;

public record ResumeDetailResponse(
        String id,
        String originalFileName,
        String documentType,
        String mimeType,
        long fileSizeBytes,
        String contentHash,
        boolean duplicateContentDetected,
        String extractedTextPreview,
        String extractedText,
        StructuralAtsReport structuralAtsReport,
        Instant createdAt) {

    private static final int PREVIEW_CHAR_LIMIT = 800;

    public static ResumeDetailResponse from(Resume resume, boolean duplicateContentDetected) {
        String text = resume.getExtractedText() == null ? "" : resume.getExtractedText();
        String preview = text.length() <= PREVIEW_CHAR_LIMIT
                ? text
                : text.substring(0, PREVIEW_CHAR_LIMIT).trim() + "...";
        return new ResumeDetailResponse(
                resume.getId(),
                resume.getOriginalFileName(),
                resume.getDocumentType(),
                resume.getMimeType(),
                resume.getFileSizeBytes(),
                resume.getContentHash(),
                duplicateContentDetected,
                preview,
                text,
                resume.getStructuralAtsReport(),
                resume.getCreatedAt());
    }
}
