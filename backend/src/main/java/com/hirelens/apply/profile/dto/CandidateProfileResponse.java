package com.hirelens.apply.profile.dto;

import com.hirelens.apply.profile.model.CandidateProfile;
import com.hirelens.apply.profile.model.EligibilityPolicy;
import com.hirelens.apply.profile.model.NotificationPreferences;
import java.time.Instant;

public record CandidateProfileResponse(
        boolean initialized,
        String id,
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
        EligibilityPolicyDto eligibilityPolicy,
        NotificationPreferencesDto notificationPreferences,
        Instant createdAt,
        Instant updatedAt) {

    public static CandidateProfileResponse empty() {
        return new CandidateProfileResponse(
                false,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                EligibilityPolicyDto.from(new EligibilityPolicy()),
                NotificationPreferencesDto.from(new NotificationPreferences()),
                null,
                null);
    }

    public static CandidateProfileResponse from(CandidateProfile profile) {
        return new CandidateProfileResponse(
                true,
                profile.getId(),
                profile.getFullName(),
                profile.getEmail(),
                profile.getPhone(),
                profile.getCurrentCity(),
                profile.getCurrentCountry(),
                profile.getLinkedinUrl(),
                profile.getGithubUrl(),
                profile.getPortfolioUrl(),
                profile.getLeetcodeUrl(),
                profile.getDegree(),
                profile.getBranch(),
                profile.getInstitution(),
                profile.getGraduationYear(),
                profile.getCgpaOrPercentage(),
                EligibilityPolicyDto.from(profile.getEligibilityPolicy()),
                NotificationPreferencesDto.from(profile.getNotificationPreferences()),
                profile.getCreatedAt(),
                profile.getUpdatedAt());
    }
}
