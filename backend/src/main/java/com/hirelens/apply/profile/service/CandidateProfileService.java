package com.hirelens.apply.profile.service;

import com.hirelens.apply.profile.dto.CandidateProfileResponse;
import com.hirelens.apply.profile.dto.EligibilityPolicyDto;
import com.hirelens.apply.profile.dto.ImportResumeLinksRequest;
import com.hirelens.apply.profile.dto.ImportResumeLinksResponse;
import com.hirelens.apply.profile.dto.ImportResumeLinksResponse.ProfileLinksDto;
import com.hirelens.apply.profile.dto.NotificationPreferencesDto;
import com.hirelens.apply.profile.dto.UpsertCandidateProfileRequest;
import com.hirelens.apply.profile.model.CandidateProfile;
import com.hirelens.apply.profile.model.EligibilityPolicy;
import com.hirelens.apply.profile.model.NotificationPreferences;
import com.hirelens.apply.profile.repository.CandidateProfileRepository;
import com.hirelens.apply.profile.service.ResumeLinkProfileMapper.MappedResumeLinks;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.resume.model.Resume;
import com.hirelens.resume.repository.ResumeRepository;
import java.time.Instant;
import org.bson.types.ObjectId;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

@Service
public class CandidateProfileService {

    private final CandidateProfileRepository profileRepository;
    private final ResumeRepository resumeRepository;
    private final ResumeLinkProfileMapper resumeLinkProfileMapper;
    private final OwnerContext ownerContext;

    public CandidateProfileService(
            CandidateProfileRepository profileRepository,
            ResumeRepository resumeRepository,
            ResumeLinkProfileMapper resumeLinkProfileMapper,
            OwnerContext ownerContext) {
        this.profileRepository = profileRepository;
        this.resumeRepository = resumeRepository;
        this.resumeLinkProfileMapper = resumeLinkProfileMapper;
        this.ownerContext = ownerContext;
    }

    public CandidateProfileResponse getProfile() {
        String ownerId = ownerContext.getCurrentOwnerId();
        return profileRepository.findByOwnerId(ownerId)
                .map(CandidateProfileResponse::from)
                .orElseGet(CandidateProfileResponse::empty);
    }

    public CandidateProfileResponse upsertProfile(UpsertCandidateProfileRequest request) {
        if (request == null) {
            throw new HireLensException(ErrorCode.BAD_REQUEST, "Profile payload must not be null.");
        }
        String ownerId = ownerContext.getCurrentOwnerId();
        Instant now = Instant.now();

        CandidateProfile entity = profileRepository.findByOwnerId(ownerId)
                .orElseGet(() -> {
                    CandidateProfile created = new CandidateProfile(ownerId);
                    created.setCreatedAt(now);
                    return created;
                });

        applySanitizedFields(entity, request, ownerId, now);

        try {
            CandidateProfile saved = profileRepository.save(entity);
            return CandidateProfileResponse.from(saved);
        } catch (DuplicateKeyException ex) {
            // Concurrent first-time creation for the same owner: reload existing doc and update cleanly
            CandidateProfile existing = profileRepository.findByOwnerId(ownerId)
                    .orElseThrow(() -> new HireLensException(
                            ErrorCode.CONFLICT, "Profile already exists for the current user."));
            applySanitizedFields(existing, request, ownerId, now);
            return CandidateProfileResponse.from(profileRepository.save(existing));
        }
    }

    public ImportResumeLinksResponse importLinksFromResume(ImportResumeLinksRequest request) {
        if (request == null || request.resumeId() == null || !ObjectId.isValid(request.resumeId().trim())) {
            throw new HireLensException(
                    ErrorCode.INVALID_IDENTIFIER,
                    "Invalid resume id format. Expected a 24-character hex identifier.");
        }

        String resumeId = request.resumeId().trim();
        String ownerId = ownerContext.getCurrentOwnerId();

        Resume resume = resumeRepository.findByIdAndOwnerId(resumeId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Resume not found for id: " + resumeId));

        MappedResumeLinks mapped = resumeLinkProfileMapper.mapFromReport(resume.getStructuralAtsReport());

        ProfileLinksDto existingLinks = profileRepository.findByOwnerId(ownerId)
                .map(p -> new ProfileLinksDto(
                        p.getLinkedinUrl(),
                        p.getGithubUrl(),
                        p.getPortfolioUrl(),
                        p.getLeetcodeUrl()))
                .orElse(new ProfileLinksDto(null, null, null, null));

        ProfileLinksDto merged = resumeLinkProfileMapper.mergeWithExisting(existingLinks, mapped.extracted());

        return new ImportResumeLinksResponse(
                resume.getId(),
                resume.getOriginalFileName(),
                mapped.extracted(),
                merged,
                mapped.unmatchedLinks(),
                mapped.totalExtractedLinksCount());
    }

    private void applySanitizedFields(
            CandidateProfile entity,
            UpsertCandidateProfileRequest request,
            String ownerId,
            Instant now) {
        entity.setOwnerId(ownerId);
        entity.setFullName(ProfileInputSanitizer.sanitizeOptionalSingleLine(request.fullName(), 150, "fullName"));
        entity.setEmail(ProfileInputSanitizer.sanitizeOptionalEmail(request.email()));
        entity.setPhone(ProfileInputSanitizer.sanitizeOptionalPhone(request.phone()));
        entity.setCurrentCity(ProfileInputSanitizer.sanitizeOptionalSingleLine(request.currentCity(), 100, "currentCity"));
        entity.setCurrentCountry(ProfileInputSanitizer.sanitizeOptionalSingleLine(request.currentCountry(), 100, "currentCountry"));
        entity.setLinkedinUrl(ProfileInputSanitizer.sanitizeOptionalUrl(request.linkedinUrl(), "linkedinUrl"));
        entity.setGithubUrl(ProfileInputSanitizer.sanitizeOptionalUrl(request.githubUrl(), "githubUrl"));
        entity.setPortfolioUrl(ProfileInputSanitizer.sanitizeOptionalUrl(request.portfolioUrl(), "portfolioUrl"));
        entity.setLeetcodeUrl(ProfileInputSanitizer.sanitizeOptionalUrl(request.leetcodeUrl(), "leetcodeUrl"));

        entity.setDegree(ProfileInputSanitizer.sanitizeOptionalSingleLine(request.degree(), 150, "degree"));
        entity.setBranch(ProfileInputSanitizer.sanitizeOptionalSingleLine(request.branch(), 150, "branch"));
        entity.setInstitution(ProfileInputSanitizer.sanitizeOptionalSingleLine(request.institution(), 200, "institution"));
        entity.setGraduationYear(validateOptionalYear(request.graduationYear(), "graduationYear"));
        entity.setCgpaOrPercentage(ProfileInputSanitizer.sanitizeOptionalSingleLine(
                request.cgpaOrPercentage(), 40, "cgpaOrPercentage"));

        entity.setEligibilityPolicy(buildSanitizedPolicy(request.eligibilityPolicy()));
        if (request.notificationPreferences() != null) {
            entity.setNotificationPreferences(buildSanitizedNotificationPreferences(request.notificationPreferences()));
        } else if (entity.getNotificationPreferences() == null) {
            entity.setNotificationPreferences(new NotificationPreferences());
        }

        if (entity.getCreatedAt() == null) {
            entity.setCreatedAt(now);
        }
        entity.setUpdatedAt(now);
    }

    private EligibilityPolicy buildSanitizedPolicy(EligibilityPolicyDto dto) {
        EligibilityPolicy policy = new EligibilityPolicy();
        if (dto == null) {
            return policy;
        }

        policy.setTargetRoles(ProfileInputSanitizer.sanitizeStringList(dto.targetRoles(), 30, 100, "targetRoles"));
        policy.setExcludedRoleKeywords(ProfileInputSanitizer.sanitizeStringList(
                dto.excludedRoleKeywords(), 30, 100, "excludedRoleKeywords"));
        policy.setCoreSkills(ProfileInputSanitizer.sanitizeStringList(dto.coreSkills(), 50, 80, "coreSkills"));
        policy.setAdjacentSkills(ProfileInputSanitizer.sanitizeStringList(
                dto.adjacentSkills(), 50, 80, "adjacentSkills"));
        policy.setTargetGraduationYear(validateOptionalYear(dto.targetGraduationYear(), "targetGraduationYear"));

        double minExp = dto.minExperienceYears() == null ? 0.0 : dto.minExperienceYears();
        double maxExp = dto.maxExperienceYears() == null ? 1.0 : dto.maxExperienceYears();
        if (minExp < 0.0 || minExp > 50.0 || maxExp < 0.0 || maxExp > 50.0) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Experience years must be between 0.0 and 50.0.");
        }
        if (maxExp < minExp) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "maxExperienceYears must be greater than or equal to minExperienceYears.");
        }
        policy.setMinExperienceYears(minExp);
        policy.setMaxExperienceYears(maxExp);

        policy.setAllowExplicitFresherOverride(
                dto.allowExplicitFresherOverride() == null || dto.allowExplicitFresherOverride());
        policy.setIndiaRemoteEligible(
                dto.indiaRemoteEligible() == null || dto.indiaRemoteEligible());
        policy.setWillingToRelocateIndia(
                dto.willingToRelocateIndia() == null || dto.willingToRelocateIndia());
        policy.setPreferredIndianCities(ProfileInputSanitizer.sanitizeStringList(
                dto.preferredIndianCities(), 30, 80, "preferredIndianCities"));
        policy.setAllowInternationalRemoteOnlyWhenIndiaExplicit(
                dto.allowInternationalRemoteOnlyWhenIndiaExplicit() == null
                        || dto.allowInternationalRemoteOnlyWhenIndiaExplicit());

        if (dto.minTargetCompensationInrLpa() != null) {
            double minComp = dto.minTargetCompensationInrLpa();
            if (Double.isNaN(minComp) || Double.isInfinite(minComp) || minComp < 0.0 || minComp > 500.0) {
                throw new HireLensException(
                        ErrorCode.VALIDATION_FAILED,
                        "minTargetCompensationInrLpa must be between 0.0 and 500.0 LPA.");
            }
            policy.setMinTargetCompensationInrLpa(minComp);
        }

        policy.setIncludeUndisclosedCompensationInReviewQueue(
                dto.includeUndisclosedCompensationInReviewQueue() == null
                        || dto.includeUndisclosedCompensationInReviewQueue());

        return policy;
    }

    private NotificationPreferences buildSanitizedNotificationPreferences(NotificationPreferencesDto dto) {
        NotificationPreferences prefs = new NotificationPreferences();
        if (dto == null) {
            return prefs;
        }
        prefs.setInAppDigestEnabled(dto.inAppDigestEnabled() == null || dto.inAppDigestEnabled());
        int minFit = dto.minFitScoreForDigest() == null ? 70 : dto.minFitScoreForDigest();
        if (minFit < 0 || minFit > 100) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "minFitScoreForDigest must be between 0 and 100.");
        }
        prefs.setMinFitScoreForDigest(minFit);
        prefs.setIncludeUndisclosedInDigest(
                dto.includeUndisclosedInDigest() == null || dto.includeUndisclosedInDigest());
        return prefs;
    }

    private Integer validateOptionalYear(Integer year, String fieldName) {
        if (year == null) {
            return null;
        }
        if (year < 1970 || year > 2100) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Field '" + fieldName + "' must be between 1970 and 2100.");
        }
        return year;
    }
}
