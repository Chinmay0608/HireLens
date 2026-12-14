package com.hirelens.apply.outreach.dto;

import com.hirelens.apply.outreach.model.OutreachDraft;
import com.hirelens.apply.outreach.model.OutreachStatus;
import com.hirelens.apply.outreach.model.OutreachType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.springframework.util.StringUtils;

public final class OutreachDtos {

    private OutreachDtos() {
    }

    public record ExtractContactRequest(
            @NotBlank(message = "postText is required.")
            @Size(max = 12000, message = "postText must be at most 12000 characters.")
            String postText) {
    }

    public record ExtractedContactResponse(
            List<String> emails,
            String primaryEmail,
            String postUrl,
            String inferredCompany,
            String inferredRole,
            OutreachType suggestedType) {
    }

    public record OutreachLeadItemResponse(
            String jobId,
            String company,
            String title,
            String applyUrl,
            int fitScore,
            String salaryClassification,
            List<String> extractedEmails) {
    }

    public record AutoPrepareOutreachRequest(
            @Size(max = 500, message = "command must be at most 500 characters.")
            String command,

            OutreachType outreachType,

            @Min(value = 1, message = "maxDrafts must be at least 1.")
            @Max(value = 25, message = "maxDrafts must be at most 25.")
            Integer maxDrafts,

            String resumeId) {
    }

    public record AutoPrepareResultResponse(
            int scannedJobsCount,
            int createdCount,
            int skippedExistingCount,
            List<OutreachDraftResponse> createdDrafts) {
    }

    public record GenerateOutreachRequest(
            OutreachType outreachType,

            String sourceJobId,

            @Size(max = 160, message = "recipientName must be at most 160 characters.")
            String recipientName,

            @Size(max = 320, message = "recipientEmail must be at most 320 characters.")
            String recipientEmail,

            @Size(max = 160, message = "company must be at most 160 characters.")
            String company,

            @Size(max = 220, message = "roleTitle must be at most 220 characters.")
            String roleTitle,

            @Size(max = 1000, message = "sourcePostUrl must be at most 1000 characters.")
            String sourcePostUrl,

            @Size(max = 12000, message = "sourcePostText must be at most 12000 characters.")
            String sourcePostText,

            String resumeId,

            @Size(max = 1000, message = "customNote must be at most 1000 characters.")
            String customNote) {
    }

    public record UpdateOutreachDraftRequest(
            @Size(max = 160, message = "recipientName must be at most 160 characters.")
            String recipientName,

            @Size(max = 320, message = "recipientEmail must be at most 320 characters.")
            String recipientEmail,

            @Size(max = 160, message = "company must be at most 160 characters.")
            String company,

            @Size(max = 220, message = "roleTitle must be at most 220 characters.")
            String roleTitle,

            @NotBlank(message = "subject is required.")
            @Size(max = 240, message = "subject must be at most 240 characters.")
            String subject,

            @NotBlank(message = "body is required.")
            @Size(max = 8000, message = "body must be at most 8000 characters.")
            String body) {
    }

    public record UpdateOutreachStatusRequest(
            @NotNull(message = "status is required.")
            OutreachStatus status) {
    }

    public record OutreachDraftResponse(
            String id,
            OutreachType outreachType,
            OutreachStatus status,
            String company,
            String roleTitle,
            String recipientName,
            String recipientEmail,
            String contactSource,
            String contactSearchUrl,
            String sourceJobId,
            String sourcePostUrl,
            String sourcePostSnippet,
            String resumeId,
            String resumeFilename,
            String subject,
            String body,
            List<String> groundingHighlights,
            String generationMode,
            String gmailComposeUrl,
            String mailtoUrl,
            Instant sentAt,
            Instant repliedAt,
            Instant createdAt,
            Instant updatedAt) {

        public static OutreachDraftResponse from(OutreachDraft draft) {
            return new OutreachDraftResponse(
                    draft.getId(),
                    draft.getOutreachType(),
                    draft.getStatus(),
                    draft.getCompany(),
                    draft.getRoleTitle(),
                    draft.getRecipientName(),
                    draft.getRecipientEmail(),
                    draft.getContactSource(),
                    draft.getContactSearchUrl(),
                    draft.getSourceJobId(),
                    draft.getSourcePostUrl(),
                    draft.getSourcePostSnippet(),
                    draft.getResumeId(),
                    draft.getResumeFilename(),
                    draft.getSubject(),
                    draft.getBody(),
                    draft.getGroundingHighlights(),
                    draft.getGenerationMode(),
                    buildGmailComposeUrl(draft.getRecipientEmail(), draft.getSubject(), draft.getBody()),
                    buildMailtoUrl(draft.getRecipientEmail(), draft.getSubject(), draft.getBody()),
                    draft.getSentAt(),
                    draft.getRepliedAt(),
                    draft.getCreatedAt(),
                    draft.getUpdatedAt());
        }

        private static String buildGmailComposeUrl(String email, String subject, String body) {
            StringBuilder url = new StringBuilder("https://mail.google.com/mail/?view=cm&fs=1");
            if (StringUtils.hasText(email)) {
                url.append("&to=").append(urlEncode(email.trim()));
            }
            if (StringUtils.hasText(subject)) {
                url.append("&su=").append(urlEncode(subject.trim()));
            }
            if (StringUtils.hasText(body)) {
                url.append("&body=").append(urlEncode(body.trim()));
            }
            return url.toString();
        }

        private static String buildMailtoUrl(String email, String subject, String body) {
            String to = StringUtils.hasText(email) ? urlEncode(email.trim()) : "";
            StringBuilder url = new StringBuilder("mailto:").append(to).append("?");
            url.append("subject=").append(urlEncode(subject == null ? "" : subject.trim()));
            url.append("&body=").append(urlEncode(body == null ? "" : body.trim()));
            return url.toString();
        }

        private static String urlEncode(String raw) {
            return URLEncoder.encode(raw, StandardCharsets.UTF_8).replace("+", "%20");
        }
    }

    public record OutreachStatsResponse(
            long totalCount,
            long draftCount,
            long openedCount,
            long sentCount,
            long repliedCount) {
    }

    public record OutreachListResponse(
            List<OutreachDraftResponse> drafts,
            OutreachStatsResponse stats) {
    }
}
