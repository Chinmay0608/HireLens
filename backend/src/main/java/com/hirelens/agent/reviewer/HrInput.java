package com.hirelens.agent.reviewer;

import com.hirelens.resume.model.StructuralAtsReport;

public record HrInput(
        String extractedResumeText,
        StructuralAtsReport structuralAtsReport,
        String jobTitle,
        String jobDescription,
        String seniorityLevel) {
}
