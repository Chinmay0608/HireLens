package com.hirelens.agent.reviewer;

import com.hirelens.resume.model.StructuralAtsReport;

public record CompetitiveBenchmarkInput(
        String extractedResumeText,
        StructuralAtsReport structuralAtsReport,
        String jobTitle,
        String jobDescription,
        String seniorityLevel) {
}
