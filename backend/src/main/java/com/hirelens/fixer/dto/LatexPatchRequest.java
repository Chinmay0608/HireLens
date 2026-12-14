package com.hirelens.fixer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LatexPatchRequest(
        @NotBlank(message = "LaTeX source (.tex) is required.")
        @Size(max = 200_000, message = "LaTeX source must not exceed 200,000 characters.")
        String latexSource) {
}
