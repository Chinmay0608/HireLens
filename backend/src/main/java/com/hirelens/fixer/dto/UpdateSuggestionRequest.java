package com.hirelens.fixer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateSuggestionRequest(
        @NotBlank(message = "updatedText must not be blank.")
        @Size(max = 4000, message = "updatedText must not exceed 4,000 characters.")
        String updatedText,
        boolean approve) {
}
