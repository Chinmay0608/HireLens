package com.hirelens.apply.profile.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record UpsertCandidateProfileRequest(
        @Size(max = 150, message = "fullName must be at most 150 characters")
        String fullName,

        @Size(max = 254, message = "email must be at most 254 characters")
        String email,

        @Size(max = 40, message = "phone must be at most 40 characters")
        String phone,

        @Size(max = 100, message = "currentCity must be at most 100 characters")
        String currentCity,

        @Size(max = 100, message = "currentCountry must be at most 100 characters")
        String currentCountry,

        @Size(max = 2048, message = "linkedinUrl must be at most 2048 characters")
        String linkedinUrl,

        @Size(max = 2048, message = "githubUrl must be at most 2048 characters")
        String githubUrl,

        @Size(max = 2048, message = "portfolioUrl must be at most 2048 characters")
        String portfolioUrl,

        @Size(max = 2048, message = "leetcodeUrl must be at most 2048 characters")
        String leetcodeUrl,

        @Size(max = 150, message = "degree must be at most 150 characters")
        String degree,

        @Size(max = 150, message = "branch must be at most 150 characters")
        String branch,

        @Size(max = 200, message = "institution must be at most 200 characters")
        String institution,

        @Min(value = 1970, message = "graduationYear must be >= 1970")
        @Max(value = 2100, message = "graduationYear must be <= 2100")
        Integer graduationYear,

        @Size(max = 40, message = "cgpaOrPercentage must be at most 40 characters")
        String cgpaOrPercentage,

        @Valid
        EligibilityPolicyDto eligibilityPolicy,

        @Valid
        NotificationPreferencesDto notificationPreferences) {

    public UpsertCandidateProfileRequest(
            String fullName,
            String email,
            String phone,
            String currentCity,
            String currentCountry,
            String linkedinUrl,
            String githubUrl,
            String portfolioUrl,
            String leetcodeUrl,
            String degree,
            String branch,
            String institution,
            Integer graduationYear,
            String cgpaOrPercentage,
            EligibilityPolicyDto eligibilityPolicy) {
        this(
                fullName,
                email,
                phone,
                currentCity,
                currentCountry,
                linkedinUrl,
                githubUrl,
                portfolioUrl,
                leetcodeUrl,
                degree,
                branch,
                institution,
                graduationYear,
                cgpaOrPercentage,
                eligibilityPolicy,
                null);
    }
}
