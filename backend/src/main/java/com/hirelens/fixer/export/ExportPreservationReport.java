package com.hirelens.fixer.export;

import java.util.List;

/**
 * Pre-export validation and design-preservation fidelity report returned on preview and used
 * to prevent silent visual corruption during Preserve Original Design exports.
 */
public record ExportPreservationReport(
        ExportMode exportMode,
        String sourceDocumentType,
        boolean originalSourceAvailable,
        PreservationStatus status,
        boolean canExportDirectly,
        boolean canExportPdfPreserved,
        boolean canExportDocxPreserved,
        int originalPageCount,
        int estimatedOutputPageCount,
        boolean pageCountChanged,
        boolean overflowDetected,
        boolean unapprovedContentUnchanged,
        HyperlinkAudit hyperlinkAudit,
        List<String> layoutWarnings,
        List<SuggestionPreservationStatus> suggestionChecks) {

    public enum PreservationStatus {
        FULL_PRESERVATION,
        MANUAL_REVIEW_REQUIRED,
        ORIGINAL_BINARY_UNAVAILABLE,
        ATS_TEMPLATE_REBUILD
    }

    public enum SuggestionApplyStatus {
        APPLIED_IN_PLACE,
        MANUAL_REVIEW_REQUIRED,
        EXCLUDED_UNAPPROVED
    }

    public record HyperlinkAudit(
            int originalLinkCount,
            int preservedLinkCount,
            boolean brokenLinkRisk,
            String detail) {
    }

    public record SuggestionPreservationStatus(
            String suggestionId,
            String sectionId,
            String originalText,
            String approvedText,
            SuggestionApplyStatus status,
            String reason) {
    }
}
