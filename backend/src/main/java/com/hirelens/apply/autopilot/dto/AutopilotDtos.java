package com.hirelens.apply.autopilot.dto;

import com.hirelens.apply.autopilot.model.AutopilotJobItemStatus;
import com.hirelens.apply.autopilot.model.AutopilotSession;
import com.hirelens.apply.autopilot.model.AutopilotSession.AutopilotActivityEntry;
import com.hirelens.apply.autopilot.model.AutopilotSession.AutopilotJobItem;
import com.hirelens.apply.autopilot.model.AutopilotSession.AutopilotStats;
import com.hirelens.apply.autopilot.model.AutopilotSession.PendingQuestion;
import com.hirelens.apply.autopilot.model.AutopilotSessionStatus;
import com.hirelens.apply.profile.dto.AnswerBankEntryResponse;
import com.hirelens.apply.profile.dto.CandidateProfileResponse;
import com.hirelens.apply.profile.model.SensitivityLevel;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

public final class AutopilotDtos {

    private AutopilotDtos() {
    }

    public record StartAutopilotRequest(
            @NotBlank(message = "command is required.")
            @Size(max = 500, message = "command must be at most 500 characters.")
            String command,

            @Min(value = 1, message = "dailyTarget must be at least 1.")
            @Max(value = 100, message = "dailyTarget must be at most 100.")
            Integer dailyTarget,

            String resumeId,
            Boolean includeUndisclosed) {
    }

    public record IncomingDomFieldDto(
            String fieldKey,
            String name,
            String id,
            String label,
            String inputType,
            boolean required,
            List<String> options) {
    }

    public record ResolveFieldsRequest(
            @NotNull(message = "fields list is required.")
            List<IncomingDomFieldDto> fields) {
    }

    public record FillableFieldDto(
            String fieldKey,
            String label,
            String inputType,
            String value,
            String source,
            SensitivityLevel sensitivityLevel) {
    }

    public record ResolveFieldsResponse(
            boolean allFieldsResolved,
            AutopilotJobItemStatus itemStatus,
            List<FillableFieldDto> readyToFill,
            List<PendingQuestion> pendingQuestions,
            String statusMessage) {
    }

    public record SubmitAnswerItemDto(
            @NotBlank(message = "questionId is required.")
            String questionId,
            String fieldKey,
            String label,
            @NotBlank(message = "answerValue is required.")
            @Size(max = 4000, message = "answerValue must be at most 4000 characters.")
            String answerValue,
            Boolean saveToMemory) {
    }

    public record SubmitAutopilotAnswersRequest(
            @NotBlank(message = "jobId is required.")
            String jobId,
            @NotEmpty(message = "answers list must not be empty.")
            @Valid
            List<SubmitAnswerItemDto> answers) {
    }

    public record UpdateItemStatusRequest(
            @NotNull(message = "status is required.")
            AutopilotJobItemStatus status,
            @Size(max = 500)
            String statusMessage,
            String confirmationUrl,
            String confirmationCode,
            String confirmationTextSnippet) {
    }

    public record AutopilotSessionResponse(
            String id,
            String commandPrompt,
            String resumeId,
            int dailyTarget,
            boolean includeUndisclosed,
            Double parsedMinCtcLpa,
            List<String> parsedRoleKeywords,
            AutopilotSessionStatus status,
            AutopilotStats stats,
            List<AutopilotJobItem> activeQueue,
            List<AutopilotActivityEntry> activityFeed,
            Instant createdAt,
            Instant updatedAt) {

        public static AutopilotSessionResponse from(AutopilotSession s) {
            return new AutopilotSessionResponse(
                    s.getId(),
                    s.getCommandPrompt(),
                    s.getResumeId(),
                    s.getDailyTarget(),
                    s.isIncludeUndisclosed(),
                    s.getParsedMinCtcLpa(),
                    List.copyOf(s.getParsedRoleKeywords()),
                    s.getStatus(),
                    s.getStats(),
                    List.copyOf(s.getActiveQueue()),
                    List.copyOf(s.getActivityFeed()),
                    s.getCreatedAt(),
                    s.getUpdatedAt());
        }
    }

    public record ActiveAutopilotResponse(
            boolean hasActiveSession,
            AutopilotSessionResponse session) {
    }

    public record NextJobResponse(
            boolean hasJob,
            String sessionId,
            AutopilotSessionStatus sessionStatus,
            AutopilotJobItem jobItem,
            CandidateProfileResponse candidateProfile,
            List<AnswerBankEntryResponse> answerBank,
            String resumeId,
            String resumeFilename,
            String resumeDownloadUrl) {
    }
}
