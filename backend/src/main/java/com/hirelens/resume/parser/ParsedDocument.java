package com.hirelens.resume.parser;

import com.hirelens.resume.model.ExtractedLink;
import java.util.List;

public record ParsedDocument(
        SupportedDocumentType documentType,
        String extractedText,
        int pageCount,
        int emptyOrNearlyEmptyPageCount,
        List<Integer> emptyPageNumbers,
        boolean likelyScanned,
        boolean hasEmbeddedImages,
        int replacementCharCount,
        int tableCount,
        boolean headerFooterTextDetected,
        List<String> extractionWarnings,
        List<ExtractedLink> extractedLinks) {

    public ParsedDocument {
        emptyPageNumbers = emptyPageNumbers == null ? List.of() : List.copyOf(emptyPageNumbers);
        extractionWarnings = extractionWarnings == null ? List.of() : List.copyOf(extractionWarnings);
        extractedLinks = extractedLinks == null ? List.of() : List.copyOf(extractedLinks);
    }

    /**
     * Backward-compatible 11-argument constructor when no structured document links are supplied.
     */
    public ParsedDocument(
            SupportedDocumentType documentType,
            String extractedText,
            int pageCount,
            int emptyOrNearlyEmptyPageCount,
            List<Integer> emptyPageNumbers,
            boolean likelyScanned,
            boolean hasEmbeddedImages,
            int replacementCharCount,
            int tableCount,
            boolean headerFooterTextDetected,
            List<String> extractionWarnings) {
        this(
                documentType,
                extractedText,
                pageCount,
                emptyOrNearlyEmptyPageCount,
                emptyPageNumbers,
                likelyScanned,
                hasEmbeddedImages,
                replacementCharCount,
                tableCount,
                headerFooterTextDetected,
                extractionWarnings,
                List.of());
    }
}
