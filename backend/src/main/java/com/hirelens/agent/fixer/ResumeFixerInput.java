package com.hirelens.agent.fixer;

import com.hirelens.analysis.model.FinalHiringReport;
import com.hirelens.resume.model.StructuralAtsReport;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record ResumeFixerInput(
        String extractedResumeText,
        StructuralAtsReport structuralAtsReport,
        String jobTitle,
        String seniorityLevel,
        String jobDescription,
        FinalHiringReport finalHiringReport,
        Map<String, Object> reviewerReports,
        Set<String> knownMissingSkills,
        List<String> reviewerActionHighlights) {
}
