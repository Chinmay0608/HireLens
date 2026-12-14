package com.hirelens.apply.draft.dto;

import com.hirelens.apply.draft.model.DraftResumeSourceType;
import com.hirelens.apply.draft.model.ResumeArtifactSnapshot;
import java.time.Instant;
import java.util.List;

public record ResumeArtifactSnapshotDto(
        String resumeId,
        String fixerSessionId,
        DraftResumeSourceType sourceType,
        String filename,
        String mimeType,
        String artifactSha256,
        Integer structuralAtsScore,
        int detectedLinkCount,
        boolean preservationSafe,
        List<String> preservationWarnings,
        Instant snapshotCreatedAt) {

    public static ResumeArtifactSnapshotDto from(ResumeArtifactSnapshot snapshot) {
        if (snapshot == null) {
            return null;
        }
        return new ResumeArtifactSnapshotDto(
                snapshot.getResumeId(),
                snapshot.getFixerSessionId(),
                snapshot.getSourceType(),
                snapshot.getFilename(),
                snapshot.getMimeType(),
                snapshot.getArtifactSha256(),
                snapshot.getStructuralAtsScore(),
                snapshot.getDetectedLinkCount(),
                snapshot.isPreservationSafe(),
                snapshot.getPreservationWarnings() == null
                        ? List.of()
                        : List.copyOf(snapshot.getPreservationWarnings()),
                snapshot.getSnapshotCreatedAt());
    }
}
