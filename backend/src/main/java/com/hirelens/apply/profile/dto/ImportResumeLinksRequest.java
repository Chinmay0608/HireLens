package com.hirelens.apply.profile.dto;

import jakarta.validation.constraints.NotBlank;

public record ImportResumeLinksRequest(
        @NotBlank(message = "resumeId is required")
        String resumeId) {
}
