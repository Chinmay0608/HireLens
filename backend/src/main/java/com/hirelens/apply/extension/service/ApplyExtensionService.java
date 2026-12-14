package com.hirelens.apply.extension.service;

import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.discovery.repository.DiscoveredJobRepository;
import com.hirelens.apply.discovery.service.JobDiscoveryIngestionService;
import com.hirelens.apply.draft.model.AnswerSourceType;
import com.hirelens.apply.draft.model.ApplicationDraft;
import com.hirelens.apply.draft.model.DraftQuestionAnswer;
import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import com.hirelens.apply.draft.model.ResumeArtifactSnapshot;
import com.hirelens.apply.draft.repository.ApplicationDraftRepository;
import com.hirelens.apply.draft.service.ApplicationQuestionService;
import com.hirelens.apply.evaluation.dto.ApplyJobSummaryResponse;
import com.hirelens.apply.evaluation.model.UserJobEvaluation;
import com.hirelens.apply.evaluation.service.UserJobEvaluationService;
import com.hirelens.apply.extension.dto.ExtensionDtos.BlockedFieldDto;
import com.hirelens.apply.extension.dto.ExtensionDtos.DetectedFormFieldDto;
import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionDraftListResponse;
import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionDraftSummary;
import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionExtractJobRequest;
import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionExtractJobResponse;
import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionFormSchemaRequest;
import com.hirelens.apply.extension.dto.ExtensionDtos.ExtensionFormSchemaResponse;
import com.hirelens.apply.extension.dto.ExtensionDtos.FileUploadFieldDto;
import com.hirelens.apply.extension.dto.ExtensionDtos.FillableFieldDto;
import com.hirelens.apply.profile.model.CandidateProfile;
import com.hirelens.apply.profile.model.SensitivityLevel;
import com.hirelens.apply.profile.repository.CandidateProfileRepository;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.TextSanitizer;
import com.hirelens.resume.parser.ResumeLinkNormalizer;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.bson.types.ObjectId;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Authenticated browser-extension orchestration service for live job extraction, active draft
 * discovery, and strict safety-gated ATS form-schema mapping.
 */
@Service
public class ApplyExtensionService {

    public static final String CAPTCHA_BLOCK_REASON = "CAPTCHA_OR_BOT_CHALLENGE_DETECTED";
    public static final String DISCOVERED_VIA_EXTENSION = "CHROME_EXTENSION";

    private static final List<DraftWorkflowStatus> ACTIVE_DRAFT_STATUSES = List.of(
            DraftWorkflowStatus.PREPARING,
            DraftWorkflowStatus.NEEDS_CANDIDATE_INPUT,
            DraftWorkflowStatus.READY_FOR_REVIEW,
            DraftWorkflowStatus.APPROVED);

    private static final Set<String> TRACKING_QUERY_PARAMS = Set.of(
            "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
            "gh_src", "ref", "source", "trk", "trkinfo", "refid", "trackingid", "fbclid", "gclid");

    private static final Pattern NON_ALNUM_SPACE = Pattern.compile("[^a-z0-9]+");

    private final DiscoveredJobRepository discoveredJobRepository;
    private final UserJobEvaluationService evaluationService;
    private final ApplicationDraftRepository draftRepository;
    private final CandidateProfileRepository profileRepository;
    private final OwnerContext ownerContext;

    public ApplyExtensionService(
            DiscoveredJobRepository discoveredJobRepository,
            UserJobEvaluationService evaluationService,
            ApplicationDraftRepository draftRepository,
            CandidateProfileRepository profileRepository,
            OwnerContext ownerContext) {
        this.discoveredJobRepository = discoveredJobRepository;
        this.evaluationService = evaluationService;
        this.draftRepository = draftRepository;
        this.profileRepository = profileRepository;
        this.ownerContext = ownerContext;
    }

    public ExtensionExtractJobResponse extractAndEvaluateJob(ExtensionExtractJobRequest request) {
        String ownerId = ownerContext.getCurrentOwnerId();
        String canonicalUrl = canonicalizeJobUrl(request.url());
        String provider = normalizeProvider(request.detectedProvider(), canonicalUrl);
        String company = ApplicationQuestionService.sanitizeUntrustedText(
                StringUtils.hasText(request.company()) ? request.company() : "Unknown Company", 150, "company");
        String title = ApplicationQuestionService.sanitizeUntrustedText(
                StringUtils.hasText(request.title()) ? request.title() : "Software Role", 200, "title");
        String location = ApplicationQuestionService.sanitizeUntrustedText(request.location(), 200, "location");
        String jdText = request.jdText() == null
                ? ""
                : TextSanitizer.normalizeExtractedText(request.jdText());
        if (jdText.length() > 25_000) {
            jdText = jdText.substring(0, 25_000);
        }

        String companySlug = normalizeForMatch(company).replace(' ', '-');
        String fingerprint = JobDiscoveryIngestionService.computeCanonicalFingerprint(
                canonicalUrl, provider, companySlug, canonicalUrl);

        Instant now = Instant.now();
        DiscoveredJob job = discoveredJobRepository.findByCanonicalJobFingerprint(fingerprint)
                .orElseGet(DiscoveredJob::new);

        boolean isNew = job.getId() == null;
        if (isNew) {
            job.setCanonicalJobFingerprint(fingerprint);
            job.setFirstSeenAt(now);
            job.setIngestedAt(now);
            job.setDiscoveredVia(DISCOVERED_VIA_EXTENSION);
        }
        job.setExternalId(canonicalUrl);
        job.setProvider(provider);
        job.setCompany(company);
        job.setCompanyLower(company.toLowerCase(Locale.ROOT));
        job.setTitle(title);
        if (StringUtils.hasText(location)) {
            job.setLocationRaw(location);
            job.setLocations(List.of(location));
        }
        job.setWorkplaceType(inferWorkplaceType(location, jdText));
        job.setRemoteClaimed("REMOTE".equals(job.getWorkplaceType()));
        job.setCanonicalApplyUrl(canonicalUrl);
        job.setRawApplyUrl(request.url().trim());
        if (StringUtils.hasText(jdText)) {
            job.setDescriptionText(jdText);
            job.setDescriptionFetchStatus("EXTENSION_DOM");
        }
        job.setActive(true);
        job.setLastSeenAt(now);

        DiscoveredJob savedJob = discoveredJobRepository.save(job);
        UserJobEvaluation evaluation = evaluationService.evaluateSingleJobForOwner(ownerId, savedJob);

        String existingDraftId = draftRepository
                .findByOwnerIdAndCanonicalJobFingerprint(ownerId, fingerprint)
                .map(ApplicationDraft::getId)
                .orElse(null);

        return new ExtensionExtractJobResponse(
                savedJob.getId(),
                fingerprint,
                ApplyJobSummaryResponse.from(evaluation),
                existingDraftId);
    }

    public ExtensionDraftListResponse listActiveDrafts() {
        String ownerId = ownerContext.getCurrentOwnerId();
        List<ApplicationDraft> drafts = draftRepository
                .findSummariesByOwnerIdAndWorkflowStatusInOrderByUpdatedAtDesc(
                        ownerId,
                        ACTIVE_DRAFT_STATUSES,
                        PageRequest.of(0, 50, Sort.by(Sort.Direction.DESC, "updatedAt")));

        List<ExtensionDraftSummary> items = drafts.stream()
                .map(d -> new ExtensionDraftSummary(
                        d.getId(),
                        d.getJobId(),
                        d.getCompany(),
                        d.getJobTitle(),
                        d.getCanonicalApplyUrl(),
                        d.getWorkflowStatus(),
                        d.getVersion(),
                        d.getResumeSnapshot() != null ? d.getResumeSnapshot().getFilename() : null,
                        "/api/v1/apply/drafts/" + d.getId() + "/resume-file",
                        d.getReviewBlockers() != null ? d.getReviewBlockers().size() : 0,
                        d.getUpdatedAt()))
                .toList();

        return new ExtensionDraftListResponse(items);
    }

    public ExtensionFormSchemaResponse mapFormSchema(ExtensionFormSchemaRequest request) {
        String normalizedDraftId = requireValidObjectId(request.draftId(), "draftId");
        String ownerId = ownerContext.getCurrentOwnerId();

        ApplicationDraft draft = draftRepository.findMetadataByIdAndOwnerId(normalizedDraftId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Application draft not found for draftId: " + normalizedDraftId));

        // Reject stale draft version with 409 Conflict
        if (request.expectedVersion() == null || !request.expectedVersion().equals(draft.getVersion())) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Draft version mismatch: expected v" + request.expectedVersion()
                            + " but current draft is v" + draft.getVersion()
                            + ". Refresh your draft before autofilling.",
                    Map.of(
                            "draftId", draft.getId(),
                            "currentVersion", draft.getVersion(),
                            "expectedVersion", request.expectedVersion() == null ? -1 : request.expectedVersion()));
        }

        boolean isApproved = isDraftCryptographicallyApproved(draft);
        Integer approvedVersion = isApproved ? draft.getApprovedVersion() : null;
        String approvalTokenId = isApproved ? draft.getActiveApprovalTokenId() : null;

        // Hard guardrail: halt immediately if CAPTCHA or bot challenge is detected
        if (request.hasCaptchaOrBotChallenge()) {
            return new ExtensionFormSchemaResponse(
                    true,
                    CAPTCHA_BLOCK_REASON,
                    draft.getId(),
                    draft.getVersion(),
                    draft.getWorkflowStatus(),
                    isApproved,
                    approvedVersion,
                    approvalTokenId,
                    List.of(),
                    List.of(),
                    List.of());
        }

        CandidateProfile profile = profileRepository.findByOwnerId(ownerId).orElse(null);
        List<DraftQuestionAnswer> draftAnswers = draft.getQuestionAnswers() != null
                ? draft.getQuestionAnswers()
                : List.of();
        ResumeArtifactSnapshot snapshot = draft.getResumeSnapshot();
        String draftReviewUrl = "/apply/drafts/" + draft.getId();
        String resumeDownloadUrl = "/api/v1/apply/drafts/" + draft.getId() + "/resume-file";

        List<FillableFieldDto> fillable = new ArrayList<>();
        List<BlockedFieldDto> blocked = new ArrayList<>();
        List<FileUploadFieldDto> fileUploads = new ArrayList<>();

        List<DetectedFormFieldDto> fields = request.fields() != null ? request.fields() : List.of();
        for (int i = 0; i < Math.min(fields.size(), 100); i++) {
            DetectedFormFieldDto field = fields.get(i);
            if (field == null) {
                continue;
            }
            String fieldKey = StringUtils.hasText(field.fieldKey())
                    ? field.fieldKey().trim()
                    : (StringUtils.hasText(field.id()) ? field.id().trim()
                            : (StringUtils.hasText(field.name()) ? field.name().trim() : "field_" + (i + 1)));
            String safeLabel = ApplicationQuestionService.sanitizeUntrustedText(
                    StringUtils.hasText(field.label()) ? field.label() : fieldKey, 300, "label");
            String inputType = StringUtils.hasText(field.inputType())
                    ? field.inputType().trim().toUpperCase(Locale.ROOT)
                    : "TEXT";

            if (field.isFileUpload() || "FILE".equalsIgnoreCase(inputType)) {
                fileUploads.add(new FileUploadFieldDto(
                        fieldKey,
                        field.name(),
                        field.id(),
                        safeLabel,
                        snapshot != null ? snapshot.getFilename() : null,
                        resumeDownloadUrl,
                        snapshot != null ? snapshot.getArtifactSha256() : null,
                        true));
                continue;
            }

            // 1. Match against ApplicationDraft.questionAnswers first
            Optional<DraftQuestionAnswer> qaMatch = findMatchingDraftAnswer(draftAnswers, field, safeLabel);
            if (qaMatch.isPresent()) {
                DraftQuestionAnswer qa = qaMatch.get();
                if (isSafeToAutofill(qa)) {
                    fillable.add(new FillableFieldDto(
                            fieldKey,
                            field.name(),
                            field.id(),
                            safeLabel,
                            qa.getAnswerText(),
                            inputType,
                            qa.getSource(),
                            qa.getSensitivityLevel()));
                } else {
                    String reason = StringUtils.hasText(qa.getNeedsCandidateReason())
                            ? qa.getNeedsCandidateReason()
                            : buildBlockReason(qa);
                    blocked.add(new BlockedFieldDto(
                            fieldKey,
                            safeLabel,
                            qa.getSource(),
                            qa.getSensitivityLevel(),
                            reason,
                            draftReviewUrl));
                }
                continue;
            }

            // 2. Fallback: verified CandidateProfile contact/link/education facts for STANDARD fields ONLY
            SensitivityLevel classified = ApplicationQuestionService.classifySensitivity(fieldKey, safeLabel);
            if (classified == SensitivityLevel.STANDARD) {
                Optional<String> profileVal = matchProfileFactIncludingNameSplit(profile, fieldKey, field.name(), safeLabel);
                if (profileVal.isPresent()) {
                    fillable.add(new FillableFieldDto(
                            fieldKey,
                            field.name(),
                            field.id(),
                            safeLabel,
                            profileVal.get(),
                            inputType,
                            AnswerSourceType.PROFILE_FACT,
                            SensitivityLevel.STANDARD));
                    continue;
                }
            }

            // 3. Everything else is blocked for candidate review in HireLens (never guessed!)
            blocked.add(new BlockedFieldDto(
                    fieldKey,
                    safeLabel,
                    AnswerSourceType.UNANSWERED,
                    classified,
                    classified == SensitivityLevel.STANDARD
                            ? "Unanswered field — review and answer in HireLens before autofill."
                            : classified.name() + " field requires explicit candidate confirmation in HireLens.",
                    draftReviewUrl));
        }

        return new ExtensionFormSchemaResponse(
                false,
                null,
                draft.getId(),
                draft.getVersion(),
                draft.getWorkflowStatus(),
                isApproved,
                approvedVersion,
                approvalTokenId,
                fillable,
                blocked,
                fileUploads);
    }

    private static boolean isDraftCryptographicallyApproved(ApplicationDraft draft) {
        return draft != null
                && draft.getWorkflowStatus() == DraftWorkflowStatus.APPROVED
                && StringUtils.hasText(draft.getActiveApprovalTokenId())
                && draft.getApprovedVersion() != null
                && draft.getApprovedVersion().equals(draft.getVersion())
                && StringUtils.hasText(draft.getApprovedContentHash())
                && draft.getApprovedContentHash().equals(draft.getContentHash());
    }

    static boolean isSafeToAutofill(DraftQuestionAnswer qa) {
        if (qa == null || qa.getSource() == AnswerSourceType.UNANSWERED) {
            return false;
        }
        if (!StringUtils.hasText(qa.getAnswerText())) {
            return false;
        }
        if (qa.getSensitivityLevel() == SensitivityLevel.SENSITIVE
                || qa.getSensitivityLevel() == SensitivityLevel.LEGAL) {
            return qa.isConfirmedByCandidate();
        }
        if (qa.getSource() == AnswerSourceType.AI_DRAFTED) {
            return qa.isConfirmedByCandidate();
        }
        if (qa.getSource() == AnswerSourceType.ANSWER_BANK
                || qa.getSource() == AnswerSourceType.PROFILE_FACT) {
            return qa.isConfirmedByCandidate();
        }
        // CANDIDATE_MANUAL on STANDARD field is safe to fill
        return qa.getSource() == AnswerSourceType.CANDIDATE_MANUAL;
    }

    private static String buildBlockReason(DraftQuestionAnswer qa) {
        if (qa.getSource() == AnswerSourceType.UNANSWERED || !StringUtils.hasText(qa.getAnswerText())) {
            return ApplicationQuestionService.MISSING_ANSWER_REASON;
        }
        if (qa.getSensitivityLevel() != SensitivityLevel.STANDARD) {
            return qa.getSensitivityLevel().name() + " answer requires explicit confirmation in HireLens.";
        }
        if (qa.getSource() == AnswerSourceType.AI_DRAFTED) {
            return "AI-drafted answer requires candidate review and confirmation in HireLens.";
        }
        return "Requires confirmation in HireLens before autofill.";
    }

    private static Optional<DraftQuestionAnswer> findMatchingDraftAnswer(
            List<DraftQuestionAnswer> answers, DetectedFormFieldDto field, String safeLabel) {
        String normKey = normalizeForMatch(field.fieldKey());
        String normName = normalizeForMatch(field.name());
        String normId = normalizeForMatch(field.id());
        String normLabel = normalizeForMatch(safeLabel);

        for (DraftQuestionAnswer qa : answers) {
            if (qa == null) {
                continue;
            }
            String qaId = normalizeForMatch(qa.getQuestionId());
            String qaKey = normalizeForMatch(qa.getQuestionKey());
            String qaLabel = normalizeForMatch(qa.getLabel());

            if (matchesNonEmpty(qaId, normKey, normName, normId)
                    || matchesNonEmpty(qaKey, normKey, normName, normId)
                    || (!qaLabel.isEmpty() && qaLabel.equals(normLabel))) {
                return Optional.of(qa);
            }
        }
        return Optional.empty();
    }

    private static Optional<String> matchProfileFactIncludingNameSplit(
            CandidateProfile profile, String fieldKey, String fieldName, String safeLabel) {
        if (profile == null) {
            return Optional.empty();
        }
        String combined = (normalizeForMatch(fieldKey) + " " + normalizeForMatch(fieldName) + " " + normalizeForMatch(safeLabel)).trim();

        if (StringUtils.hasText(profile.getFullName())) {
            String[] parts = profile.getFullName().trim().split("\\s+");
            if (combined.contains("first name") || combined.contains("fname") || combined.contains("given name")) {
                return Optional.of(parts[0]);
            }
            if ((combined.contains("last name") || combined.contains("lname") || combined.contains("surname") || combined.contains("family name"))
                    && parts.length >= 2) {
                return Optional.of(String.join(" ", Arrays.copyOfRange(parts, 1, parts.length)));
            }
        }

        // Try direct profile matcher from ApplicationQuestionService
        Optional<String> direct = matchDirectProfile(profile, fieldKey, safeLabel);
        if (direct.isPresent()) {
            return direct;
        }
        if (StringUtils.hasText(fieldName)) {
            return matchDirectProfile(profile, fieldName, safeLabel);
        }
        return Optional.empty();
    }

    private static Optional<String> matchDirectProfile(
            CandidateProfile profile, String keyCandidate, String label) {
        String keyNorm = normalizeForMatch(keyCandidate);
        String labelNorm = normalizeForMatch(label);
        if (matchesToken(keyNorm, labelNorm, "full name", "your name", "candidate name", "legal name", "name")) {
            return nonBlank(profile.getFullName());
        }
        if (matchesToken(keyNorm, labelNorm, "email", "email address", "e mail")) {
            return nonBlank(profile.getEmail());
        }
        if (matchesToken(keyNorm, labelNorm, "phone", "phone number", "mobile", "mobile number", "contact number")) {
            return nonBlank(profile.getPhone());
        }
        if (matchesToken(keyNorm, labelNorm, "linkedin", "linkedin url", "linkedin profile")) {
            return nonBlank(profile.getLinkedinUrl());
        }
        if (matchesToken(keyNorm, labelNorm, "github", "github url", "github profile")) {
            return nonBlank(profile.getGithubUrl());
        }
        if (matchesToken(keyNorm, labelNorm, "portfolio", "portfolio url", "personal website", "website")) {
            return nonBlank(profile.getPortfolioUrl());
        }
        if (matchesToken(keyNorm, labelNorm, "leetcode", "leetcode url", "leetcode profile")) {
            return nonBlank(profile.getLeetcodeUrl());
        }
        if (matchesToken(keyNorm, labelNorm, "current city", "city", "current location", "location")) {
            return nonBlank(profile.getCurrentCity());
        }
        if (matchesToken(keyNorm, labelNorm, "current country", "country")) {
            return nonBlank(profile.getCurrentCountry());
        }
        if (matchesToken(keyNorm, labelNorm, "degree", "highest degree")) {
            return nonBlank(profile.getDegree());
        }
        if (matchesToken(keyNorm, labelNorm, "branch", "major", "field of study")) {
            return nonBlank(profile.getBranch());
        }
        if (matchesToken(keyNorm, labelNorm, "institution", "university", "college", "school")) {
            return nonBlank(profile.getInstitution());
        }
        if (matchesToken(keyNorm, labelNorm, "graduation year", "year of graduation", "passing year")) {
            return profile.getGraduationYear() != null
                    ? Optional.of(String.valueOf(profile.getGraduationYear()))
                    : Optional.empty();
        }
        if (matchesToken(keyNorm, labelNorm, "cgpa", "gpa", "percentage")) {
            return nonBlank(profile.getCgpaOrPercentage());
        }
        return Optional.empty();
    }

    public static String canonicalizeJobUrl(String rawUrl) {
        Optional<String> validated = ResumeLinkNormalizer.normalizeAndValidate(rawUrl);
        if (validated.isEmpty()) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Job URL must be a valid http or https URL.");
        }
        try {
            URI uri = URI.create(validated.get());
            String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            int port = uri.getPort();
            String path = uri.getRawPath() == null ? "" : uri.getRawPath();
            if (path.length() > 1 && path.endsWith("/")) {
                path = path.substring(0, path.length() - 1);
            }
            String filteredQuery = null;
            if (StringUtils.hasText(uri.getRawQuery())) {
                String kept = Arrays.stream(uri.getRawQuery().split("&"))
                        .filter(pair -> {
                            int eq = pair.indexOf('=');
                            String k = (eq >= 0 ? pair.substring(0, eq) : pair).toLowerCase(Locale.ROOT);
                            return !k.isEmpty() && !TRACKING_QUERY_PARAMS.contains(k) && !k.startsWith("utm_");
                        })
                        .sorted()
                        .collect(Collectors.joining("&"));
                if (!kept.isEmpty()) {
                    filteredQuery = kept;
                }
            }
            StringBuilder sb = new StringBuilder();
            sb.append(scheme).append("://").append(host);
            if (port > 0 && !(("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443))) {
                sb.append(':').append(port);
            }
            sb.append(path);
            if (filteredQuery != null) {
                sb.append('?').append(filteredQuery);
            }
            return sb.toString();
        } catch (IllegalArgumentException ex) {
            throw new HireLensException(ErrorCode.VALIDATION_FAILED, "Malformed job URL.");
        }
    }

    private static String normalizeProvider(String detectedProvider, String canonicalUrl) {
        if (StringUtils.hasText(detectedProvider)) {
            return detectedProvider.trim().toUpperCase(Locale.ROOT);
        }
        String lower = canonicalUrl.toLowerCase(Locale.ROOT);
        if (lower.contains("greenhouse.io")) return "GREENHOUSE";
        if (lower.contains("lever.co")) return "LEVER";
        if (lower.contains("ashbyhq.com")) return "ASHBY";
        if (lower.contains("workdayjobs.com")) return "WORKDAY";
        if (lower.contains("smartrecruiters.com")) return "SMARTRECRUITERS";
        if (lower.contains("linkedin.com")) return "LINKEDIN";
        if (lower.contains("indeed.com")) return "INDEED";
        if (lower.contains("naukri.com")) return "NAUKRI";
        if (lower.contains("wellfound.com")) return "WELLFOUND";
        if (lower.contains("instahyre.com")) return "INSTAHYRE";
        return "EXTENSION_WEB";
    }

    private static String inferWorkplaceType(String location, String jdText) {
        String combined = ((location == null ? "" : location) + " "
                + (jdText == null ? "" : jdText.substring(0, Math.min(jdText.length(), 1500))))
                .toLowerCase(Locale.ROOT);
        if (combined.contains("remote")) return "REMOTE";
        if (combined.contains("hybrid")) return "HYBRID";
        if (combined.contains("onsite") || combined.contains("on-site") || combined.contains("in-office")) {
            return "ONSITE";
        }
        return "UNKNOWN";
    }

    private static boolean matchesNonEmpty(String candidate, String... targets) {
        if (!StringUtils.hasText(candidate)) return false;
        for (String t : targets) {
            if (candidate.equals(t)) return true;
        }
        return false;
    }

    private static boolean matchesToken(String keyNorm, String labelNorm, String... candidates) {
        for (String c : candidates) {
            if (c.equals(keyNorm) || c.equals(labelNorm)) return true;
        }
        return false;
    }

    private static Optional<String> nonBlank(String value) {
        return StringUtils.hasText(value) ? Optional.of(value.trim()) : Optional.empty();
    }

    private static String normalizeForMatch(String raw) {
        if (raw == null || raw.isBlank()) return "";
        return NON_ALNUM_SPACE.matcher(raw.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }

    private static String requireValidObjectId(String value, String fieldName) {
        if (!StringUtils.hasText(value) || !ObjectId.isValid(value.trim())) {
            throw new HireLensException(
                    ErrorCode.INVALID_IDENTIFIER,
                    "Invalid " + fieldName + " format: '" + value + "'. Expected a 24-character hex identifier.");
        }
        return value.trim();
    }
}
