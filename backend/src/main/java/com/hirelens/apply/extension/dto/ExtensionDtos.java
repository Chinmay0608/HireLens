package com.hirelens.apply.extension.dto;

import com.hirelens.apply.draft.model.AnswerSourceType;
import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import com.hirelens.apply.evaluation.dto.ApplyJobSummaryResponse;
import com.hirelens.apply.profile.model.SensitivityLevel;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.util.List;

public final class ExtensionDtos {

    private ExtensionDtos() {
    }

    public record ExtensionExtractJobRequest(
            @NotBlank(message = "Job page URL is required.") String url,
            String company,
            String title,
            String location,
            String jdText,
            String detectedProvider) {
    }

    public record ExtensionExtractJobResponse(
            String jobId,
            String canonicalJobFingerprint,
            ApplyJobSummaryResponse evaluationSummary,
            String existingDraftId) {
    }

    public record ExtensionDraftSummary(
            String id,
            String jobId,
            String company,
            String jobTitle,
            String canonicalApplyUrl,
            DraftWorkflowStatus workflowStatus,
            int version,
            String resumeFilename,
            String resumeDownloadUrl,
            int reviewBlockersCount,
            Instant updatedAt) {
    }

    public record ExtensionDraftListResponse(List<ExtensionDraftSummary> items) {
    }

    public record DetectedFormFieldDto(
            String fieldKey,
            String name,
            String id,
            String label,
            String inputType,
            boolean required,
            List<String> options,
            boolean isFileUpload) {
    }

    public record ExtensionFormSchemaRequest(
            @NotBlank(message = "draftId is required.") String draftId,
            Integer expectedVersion,
            String pageUrl,
            boolean hasCaptchaOrBotChallenge,
            @Valid List<DetectedFormFieldDto> fields) {
    }

    public record FillableFieldDto(
            String fieldKey,
            String name,
            String id,
            String label,
            String value,
            String inputType,
            AnswerSourceType source,
            SensitivityLevel sensitivityLevel) {
    }

    public record BlockedFieldDto(
            String fieldKey,
            String label,
            AnswerSourceType source,
            SensitivityLevel sensitivityLevel,
            String reason,
            String draftReviewUrl) {
    }

    public record FileUploadFieldDto(
            String fieldKey,
            String name,
            String id,
            String label,
            String resumeFilename,
            String resumeDownloadUrl,
            String artifactSha256,
            boolean manualUploadRequired) {
    }

    public record ExtensionFormSchemaResponse(
            boolean blocked,
            String blockReason,
            String draftId,
            int draftVersion,
            DraftWorkflowStatus draftStatus,
            boolean isApproved,
            Integer approvedVersion,
            String approvalTokenId,
            List<FillableFieldDto> fillableFields,
            List<BlockedFieldDto> blockedFieldsRequiringReview,
            List<FileUploadFieldDto> fileUploadFields) {
    }
}
