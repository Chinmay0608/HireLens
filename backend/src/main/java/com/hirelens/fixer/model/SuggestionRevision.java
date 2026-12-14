package com.hirelens.fixer.model;

import java.time.Instant;

public record SuggestionRevision(
        int version,
        String action,
        String previousText,
        String updatedText,
        Instant timestamp) {
}
