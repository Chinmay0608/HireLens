package com.hirelens.analysis.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateAnalysisRequest(
        @NotBlank(message = "resumeId is required.")
        String resumeId,

        @Size(max = 150, message = "jobTitle must not exceed 150 characters.")
        String jobTitle,

        @NotBlank(message = "jobDescription is required.")
        @Size(min = 50, max = 20000, message = "jobDescription must be between 50 and 20,000 characters.")
        String jobDescription) {
}
