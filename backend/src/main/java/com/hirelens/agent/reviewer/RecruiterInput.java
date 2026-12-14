package com.hirelens.agent.reviewer;

import com.hirelens.resume.model.StructuralAtsReport;

public record RecruiterInput(
        String extractedResumeText,
        StructuralAtsReport structuralAtsReport,
        String jobTitle,
        String jobDescription,
        String seniorityLevel) {
}
