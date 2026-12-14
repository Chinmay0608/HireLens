package com.hirelens.apply.profile.dto;

import java.util.List;

public record ImportResumeLinksResponse(
        String resumeId,
        String originalFileName,
        ProfileLinksDto extracted,
        ProfileLinksDto merged,
        List<String> unmatchedLinks,
        int totalExtractedLinksCount) {

    public record ProfileLinksDto(
            String linkedinUrl,
            String githubUrl,
            String portfolioUrl,
            String leetcodeUrl) {
    }
}
