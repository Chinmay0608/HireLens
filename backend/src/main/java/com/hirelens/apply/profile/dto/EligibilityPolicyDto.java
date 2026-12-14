package com.hirelens.apply.profile.dto;

import com.hirelens.apply.profile.model.EligibilityPolicy;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;

public record EligibilityPolicyDto(
        @Size(max = 30, message = "targetRoles must contain at most 30 items")
        List<@Size(max = 100) String> targetRoles,

        @Size(max = 30, message = "excludedRoleKeywords must contain at most 30 items")
        List<@Size(max = 100) String> excludedRoleKeywords,

        @Size(max = 50, message = "coreSkills must contain at most 50 items")
        List<@Size(max = 80) String> coreSkills,

        @Size(max = 50, message = "adjacentSkills must contain at most 50 items")
        List<@Size(max = 80) String> adjacentSkills,

        @Min(value = 1970, message = "targetGraduationYear must be >= 1970")
        @Max(value = 2100, message = "targetGraduationYear must be <= 2100")
        Integer targetGraduationYear,

        @DecimalMin(value = "0.0", message = "minExperienceYears must be >= 0.0")
        @DecimalMax(value = "50.0", message = "minExperienceYears must be <= 50.0")
        Double minExperienceYears,

        @DecimalMin(value = "0.0", message = "maxExperienceYears must be >= 0.0")
        @DecimalMax(value = "50.0", message = "maxExperienceYears must be <= 50.0")
        Double maxExperienceYears,

        Boolean allowExplicitFresherOverride,
        Boolean indiaRemoteEligible,
        Boolean willingToRelocateIndia,

        @Size(max = 30, message = "preferredIndianCities must contain at most 30 items")
        List<@Size(max = 80) String> preferredIndianCities,

        Boolean allowInternationalRemoteOnlyWhenIndiaExplicit,

        @DecimalMin(value = "0.0", message = "minTargetCompensationInrLpa must be >= 0.0")
        @DecimalMax(value = "500.0", message = "minTargetCompensationInrLpa must be <= 500.0")
        Double minTargetCompensationInrLpa,

        Boolean includeUndisclosedCompensationInReviewQueue) {

    public static EligibilityPolicyDto from(EligibilityPolicy policy) {
        EligibilityPolicy effective = policy == null ? new EligibilityPolicy() : policy;
        return new EligibilityPolicyDto(
                effective.getTargetRoles() == null ? List.of() : List.copyOf(effective.getTargetRoles()),
                effective.getExcludedRoleKeywords() == null ? List.of() : List.copyOf(effective.getExcludedRoleKeywords()),
                effective.getCoreSkills() == null ? List.of() : List.copyOf(effective.getCoreSkills()),
                effective.getAdjacentSkills() == null ? List.of() : List.copyOf(effective.getAdjacentSkills()),
                effective.getTargetGraduationYear(),
                effective.getMinExperienceYears(),
                effective.getMaxExperienceYears(),
                effective.isAllowExplicitFresherOverride(),
                effective.isIndiaRemoteEligible(),
                effective.isWillingToRelocateIndia(),
                effective.getPreferredIndianCities() == null ? List.of() : List.copyOf(effective.getPreferredIndianCities()),
                effective.isAllowInternationalRemoteOnlyWhenIndiaExplicit(),
                effective.getMinTargetCompensationInrLpa(),
                effective.isIncludeUndisclosedCompensationInReviewQueue());
    }
}
