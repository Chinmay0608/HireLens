package com.hirelens.fixer.dto;

import jakarta.validation.constraints.NotBlank;

public record CreateFixerSessionRequest(
        @NotBlank(message = "analysisId is required.")
        String analysisId) {
}
