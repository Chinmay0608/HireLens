package com.hirelens.apply.discovery.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;

public record NormalizedJobBatchV1Request(
        @NotBlank(message = "schemaVersion is required")
        @Size(max = 20)
        String schemaVersion,

        @NotBlank(message = "batchId is required")
        @Size(max = 120)
        String batchId,

        @NotBlank(message = "sourceSystem is required")
        @Size(max = 80)
        String sourceSystem,

        @Size(max = 64)
        String sourceCommit,

        String startedAt,
        String completedAt,
        BatchStatsDto stats,

        @NotNull(message = "jobs list is required")
        @Size(max = 100, message = "A single batch may contain at most 100 jobs")
        List<NormalizedJobV1Dto> jobs) {

    public record BatchStatsDto(
            int companiesScanned,
            int companiesSkippedDormant,
            int rawPostingsFetched,
            int normalizedPostingsEmitted,
            int providerErrorCount) {
    }

    public record NormalizedJobV1Dto(
            String externalId,
            String provider,
            String boardToken,
            String company,
            String title,
            List<String> locations,
            String locationRaw,
            String workplaceType,
            Boolean isRemoteClaimed,
            String canonicalApplyUrl,
            String rawApplyUrl,
            String publishedAt,
            String applicationDeadline,
            String descriptionText,
            String descriptionFetchStatus,
            List<String> compensationRawSnippets,
            Map<String, Object> sourceMetadata) {
    }
}
