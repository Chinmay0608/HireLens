package com.hirelens.fixer.dto;

import com.hirelens.fixer.export.ExportMode;
import com.hirelens.fixer.export.ExportPreservationReport;
import com.hirelens.fixer.service.ResumePreviewAssembler.ResumePreviewResult;
import com.hirelens.fixer.service.ResumePreviewAssembler.ResumeSectionBlock;
import java.util.List;

public record ResumePreviewResponse(
        String sessionId,
        String analysisId,
        String resumeId,
        String originalFileName,
        String jobTitle,
        int revisionNumber,
        String originalResumeText,
        String previewText,
        List<ResumeSectionBlock> sections,
        int totalSuggestions,
        int approvedCount,
        int pendingCount,
        int rejectedCount,
        int appliedSuggestionCount,
        List<String> appliedSuggestionIds,
        boolean originalResumeUnchanged,
        ExportMode exportMode,
        ExportPreservationReport preservationReport) {

    public static ResumePreviewResponse from(ResumePreviewResult result) {
        return from(result, null, ExportMode.PRESERVE_ORIGINAL_DESIGN, null);
    }

    public static ResumePreviewResponse from(
            ResumePreviewResult result,
            String originalResumeText,
            ExportMode exportMode,
            ExportPreservationReport preservationReport) {
        return new ResumePreviewResponse(
                result.sessionId(),
                result.analysisId(),
                result.resumeId(),
                result.originalFileName(),
                result.jobTitle(),
                result.revisionNumber(),
                originalResumeText,
                result.previewText(),
                result.sections(),
                result.totalSuggestions(),
                result.approvedCount(),
                result.pendingCount(),
                result.rejectedCount(),
                result.appliedSuggestionCount(),
                result.appliedSuggestionIds(),
                result.originalResumeUnchanged(),
                exportMode != null ? exportMode : ExportMode.PRESERVE_ORIGINAL_DESIGN,
                preservationReport);
    }
}
