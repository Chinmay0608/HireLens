package com.hirelens.resume.dto;

import java.time.Instant;

public record DeleteResumeResponse(
        String deletedResumeId,
        String deletionMode,
        long affectedAnalysesCount,
        long affectedFixerSessionsCount,
        long affectedApplyDraftsCount,
        Instant deletedAt) {

    public DeleteResumeResponse(
            String deletedResumeId,
            String deletionMode,
            long affectedAnalysesCount,
            long affectedFixerSessionsCount,
            Instant deletedAt) {
        this(deletedResumeId, deletionMode, affectedAnalysesCount, affectedFixerSessionsCount, 0L, deletedAt);
    }

    public DeleteResumeResponse(
            String deletedResumeId,
            String deletionMode,
            long affectedAnalysesCount,
            Instant deletedAt) {
        this(deletedResumeId, deletionMode, affectedAnalysesCount, 0L, 0L, deletedAt);
    }
}
