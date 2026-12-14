package com.hirelens.agent.reviewer;

import com.hirelens.resume.model.StructuralAtsReport;

public record AtsGatekeeperInput(
        String extractedResumeText,
        StructuralAtsReport structuralAtsReport,
        String jobTitle,
        String jobDescription) {
}
