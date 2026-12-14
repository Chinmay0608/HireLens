package com.hirelens.apply.draft.service;

import com.hirelens.apply.draft.dto.AnalyzeQuestionsRequest.IncomingQuestionDto;
import com.hirelens.apply.draft.dto.ApplicationDraftResponse;
import com.hirelens.apply.draft.dto.UpdateDraftAnswersRequest.AnswerPatchDto;
import com.hirelens.apply.draft.model.AnswerSourceType;
import com.hirelens.apply.draft.model.ApplicationDraft;
import com.hirelens.apply.draft.model.DraftQuestionAnswer;
import com.hirelens.apply.draft.model.DraftWorkflowStatus;
import com.hirelens.apply.draft.model.QuestionInputType;
import com.hirelens.apply.draft.repository.ApplicationDraftRepository;
import com.hirelens.apply.profile.model.AnswerBankEntry;
import com.hirelens.apply.profile.model.AnswerCategory;
import com.hirelens.apply.profile.model.CandidateProfile;
import com.hirelens.apply.profile.model.SensitivityLevel;
import com.hirelens.apply.profile.repository.AnswerBankEntryRepository;
import com.hirelens.apply.profile.repository.CandidateProfileRepository;
import com.hirelens.apply.submission.model.AuditActor;
import com.hirelens.apply.submission.model.AuditEventType;
import com.hirelens.apply.submission.service.ApplicationApprovalService;
import com.hirelens.apply.submission.service.ApplicationAuditService;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.TextSanitizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Sanitizes untrusted ATS screening questions, classifies sensitivity, deterministically maps
 * verified facts from {@link CandidateProfile} and {@link AnswerBankEntry} (never guessing unknown
 * factual answers), and handles candidate edits & confirmations.
 */
@Service
public class ApplicationQuestionService {

    public static final String MISSING_ANSWER_REASON = "Missing verified candidate answer; never guessed";

    private static final int MAX_LABEL_LENGTH = 500;
    private static final int MAX_OPTION_LENGTH = 200;
    private static final int MAX_OPTIONS_COUNT = 50;
    private static final int MAX_ANSWER_LENGTH = 4000;

    private static final Pattern PROMPT_INJECTION_TAGS = Pattern.compile(
            "(?i)</?(?:system|assistant|user|instructions?|untrusted_[a-z0-9_]+|prompt)[^>]*>|\\[/?INST\\]|<\\|[^|]{1,40}\\|>");
    private static final Pattern WHITESPACE_COLLAPSE = Pattern.compile("\\s+");
    private static final Pattern NON_ALNUM_SPACE = Pattern.compile("[^a-z0-9]+");

    private static final List<String> LEGAL_KEYWORDS = List.of(
            "work authorization", "authorized to work", "legally authorized", "right to work",
            "visa sponsorship", "require sponsorship", "sponsorship", "h1b", "h-1b", "opt", "cpt",
            "criminal", "felony", "conviction", "background check", "drug test",
            "non-compete", "noncompete", "nda", "attest", "certify", "declaration", "legal",
            "gender", "race", "ethnicity", "veteran", "disability", "eeo", "equal employment",
            "hispanic", "latino", "sexual orientation", "pronouns", "demographic");

    private static final List<String> SENSITIVE_KEYWORDS = List.of(
            "relocat", "willing to relocate", "open to relocation",
            "salary", "compensation", "expected ctc", "current ctc", "lpa", "pay expectation",
            "notice period", "joining date", "earliest start", "start date", "availability to join",
            "graduation status", "currently enrolled", "active backlog", "backlog", "standing arrears");

    private final ApplicationDraftRepository draftRepository;
    private final CandidateProfileRepository profileRepository;
    private final AnswerBankEntryRepository answerBankRepository;
    private final OwnerContext ownerContext;
    private final ApplicationApprovalService approvalService;
    private final ApplicationAuditService auditService;

    public ApplicationQuestionService(
            ApplicationDraftRepository draftRepository,
            CandidateProfileRepository profileRepository,
            AnswerBankEntryRepository answerBankRepository,
            OwnerContext ownerContext) {
        this(draftRepository, profileRepository, answerBankRepository, ownerContext, null, null);
    }

    @Autowired
    public ApplicationQuestionService(
            ApplicationDraftRepository draftRepository,
            CandidateProfileRepository profileRepository,
            AnswerBankEntryRepository answerBankRepository,
            OwnerContext ownerContext,
            ApplicationApprovalService approvalService,
            ApplicationAuditService auditService) {
        this.draftRepository = draftRepository;
        this.profileRepository = profileRepository;
        this.answerBankRepository = answerBankRepository;
        this.ownerContext = ownerContext;
        this.approvalService = approvalService;
        this.auditService = auditService;
    }

    public ApplicationDraftResponse ingestAndMapQuestions(
            String draftId, List<IncomingQuestionDto> incomingQuestions) {
        String normalizedDraftId = requireValidObjectId(draftId, "draftId");
        if (incomingQuestions == null || incomingQuestions.isEmpty()) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED, "At least one screening question is required.");
        }
        if (incomingQuestions.size() > 50) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED, "At most 50 questions can be analyzed in a single request.");
        }

        String ownerId = ownerContext.getCurrentOwnerId();
        ApplicationDraft draft = draftRepository.findByIdAndOwnerId(normalizedDraftId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Application draft not found for draftId: " + normalizedDraftId));

        assertDraftEditable(draft);

        CandidateProfile profile = profileRepository.findByOwnerId(ownerId).orElse(null);
        List<AnswerBankEntry> bankEntries = answerBankRepository.findByOwnerId(ownerId);
        if (bankEntries == null) {
            bankEntries = List.of();
        }

        Instant now = Instant.now();
        Map<String, DraftQuestionAnswer> existingById = new LinkedHashMap<>();
        if (draft.getQuestionAnswers() != null) {
            for (DraftQuestionAnswer existing : draft.getQuestionAnswers()) {
                if (existing != null && StringUtils.hasText(existing.getQuestionId())) {
                    existingById.put(existing.getQuestionId(), existing);
                }
            }
        }

        Set<String> assignedIdsInBatch = new HashSet<>();
        List<DraftQuestionAnswer> merged = new ArrayList<>();

        for (int i = 0; i < incomingQuestions.size(); i++) {
            IncomingQuestionDto incoming = incomingQuestions.get(i);
            String sanitizedLabel = sanitizeUntrustedText(incoming.label(), MAX_LABEL_LENGTH, "label");
            if (!StringUtils.hasText(sanitizedLabel)) {
                throw new HireLensException(
                        ErrorCode.VALIDATION_FAILED, "Question label at index " + i + " must not be blank.");
            }
            List<String> sanitizedOptions = sanitizeOptions(incoming.options());
            String baseKey = normalizeSlug(
                    StringUtils.hasText(incoming.questionKey()) ? incoming.questionKey() : sanitizedLabel,
                    "question_" + (i + 1));
            String uniqueId = makeUniqueId(baseKey, assignedIdsInBatch);

            DraftQuestionAnswer qa = new DraftQuestionAnswer();
            qa.setQuestionId(uniqueId);
            qa.setQuestionKey(baseKey);
            qa.setLabel(sanitizedLabel);
            qa.setInputType(incoming.inputType() == null ? QuestionInputType.TEXT : incoming.inputType());
            qa.setRequired(incoming.required());
            qa.setOptions(sanitizedOptions);

            SensitivityLevel classifiedSensitivity = classifySensitivity(baseKey, sanitizedLabel);
            qa.setSensitivityLevel(classifiedSensitivity);

            // Preserve candidate-authored manual answer if this exact questionId already exists on the draft
            DraftQuestionAnswer prior = existingById.get(uniqueId);
            if (prior != null
                    && prior.getSource() == AnswerSourceType.CANDIDATE_MANUAL
                    && StringUtils.hasText(prior.getAnswerText())) {
                qa.setSource(AnswerSourceType.CANDIDATE_MANUAL);
                qa.setAnswerText(prior.getAnswerText());
                SensitivityLevel effectiveSens = maxSensitivity(classifiedSensitivity, prior.getSensitivityLevel());
                qa.setSensitivityLevel(effectiveSens);
                boolean confirmed = prior.isConfirmedByCandidate();
                qa.setConfirmedByCandidate(confirmed);
                qa.setConfirmedAt(confirmed ? prior.getConfirmedAt() : null);
                if (!confirmed && effectiveSens != SensitivityLevel.STANDARD) {
                    qa.setNeedsCandidateReason(
                            effectiveSens.name() + " question requires explicit candidate confirmation.");
                }
                merged.add(qa);
                continue;
            }

            // Step 1: Deterministic exact/normalized match against verified CandidateProfile
            Optional<String> profileFact = matchCandidateProfileFact(profile, baseKey, sanitizedLabel);
            if (profileFact.isPresent()) {
                qa.setSource(AnswerSourceType.PROFILE_FACT);
                qa.setAnswerText(profileFact.get());
                if (classifiedSensitivity == SensitivityLevel.STANDARD) {
                    qa.setConfirmedByCandidate(true);
                    qa.setConfirmedAt(now);
                    qa.setNeedsCandidateReason(null);
                } else {
                    qa.setConfirmedByCandidate(false);
                    qa.setConfirmedAt(null);
                    qa.setNeedsCandidateReason(
                            classifiedSensitivity.name()
                                    + " question requires explicit candidate confirmation.");
                }
                merged.add(qa);
                continue;
            }

            // Step 2: Deterministic match against verified AnswerBankEntry
            Optional<AnswerBankEntry> bankMatch = matchAnswerBankEntry(bankEntries, baseKey, sanitizedLabel);
            if (bankMatch.isPresent()) {
                AnswerBankEntry entry = bankMatch.get();
                SensitivityLevel effectiveSens = maxSensitivity(classifiedSensitivity, entry.getSensitivityLevel());
                qa.setSensitivityLevel(effectiveSens);
                qa.setSource(AnswerSourceType.ANSWER_BANK);
                qa.setAnswerText(entry.getAnswerValue());
                boolean mustConfirm = effectiveSens != SensitivityLevel.STANDARD
                        || entry.isRequiresConfirmationPerApplication();
                if (mustConfirm) {
                    qa.setConfirmedByCandidate(false);
                    qa.setConfirmedAt(null);
                    qa.setNeedsCandidateReason(
                            effectiveSens.name()
                                    + " answer from Answer Bank requires explicit confirmation per application.");
                } else {
                    qa.setConfirmedByCandidate(true);
                    qa.setConfirmedAt(now);
                    qa.setNeedsCandidateReason(null);
                }
                merged.add(qa);
                continue;
            }

            // Step 3: Unknown factual/sensitive/select questions remain UNANSWERED (never guessed)
            qa.setSource(AnswerSourceType.UNANSWERED);
            qa.setAnswerText(null);
            qa.setConfirmedByCandidate(false);
            qa.setConfirmedAt(null);
            qa.setNeedsCandidateReason(MISSING_ANSWER_REASON);
            merged.add(qa);
        }

        draft.setQuestionAnswers(merged);
        draft.setVersion(Math.max(1, draft.getVersion()) + 1);
        draft.setContentHash(ApplicationDraftService.computeContentHashForDraft(
                draft.getCanonicalJobFingerprint(),
                draft.getResumeSnapshot() != null ? draft.getResumeSnapshot().getArtifactSha256() : "",
                draft.getQuestionAnswers(),
                draft.getCanonicalAnswers()));
        invalidateApprovalIfNeeded(
                draft,
                "Approval automatically invalidated because screening questions were re-analyzed.",
                now);
        draft.recalculateWorkflowStatus();
        draft.setUpdatedAt(now);

        ApplicationDraft saved = draftRepository.save(draft);
        if (auditService != null) {
            auditService.recordEvent(
                    ownerId,
                    saved.getId(),
                    AuditEventType.QUESTIONS_ANALYZED,
                    saved.getVersion(),
                    saved.getContentHash(),
                    AuditActor.CANDIDATE_WEB,
                    "Analyzed and mapped " + merged.size() + " screening question(s).",
                    Map.of("questionCount", merged.size()));
        }
        return ApplicationDraftResponse.from(saved);
    }

    public ApplicationDraftResponse updateDraftAnswers(
            String draftId, List<AnswerPatchDto> patches, boolean saveVerifiedToAnswerBank) {
        String normalizedDraftId = requireValidObjectId(draftId, "draftId");
        if (patches == null || patches.isEmpty()) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED, "At least one answer patch is required.");
        }

        String ownerId = ownerContext.getCurrentOwnerId();
        ApplicationDraft draft = draftRepository.findByIdAndOwnerId(normalizedDraftId, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Application draft not found for draftId: " + normalizedDraftId));

        assertDraftEditable(draft);

        Map<String, DraftQuestionAnswer> byId = new HashMap<>();
        for (DraftQuestionAnswer qa : draft.getQuestionAnswers()) {
            if (qa != null && qa.getQuestionId() != null) {
                byId.put(qa.getQuestionId(), qa);
            }
        }

        Instant now = Instant.now();
        for (AnswerPatchDto patch : patches) {
            if (patch == null || !StringUtils.hasText(patch.questionId())) {
                throw new HireLensException(ErrorCode.VALIDATION_FAILED, "questionId is required.");
            }
            DraftQuestionAnswer target = byId.get(patch.questionId().trim());
            if (target == null) {
                throw new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Question not found on draft: " + patch.questionId().trim());
            }

            if (patch.answerText() != null) {
                String cleanedAnswer = TextSanitizer.normalizeExtractedText(patch.answerText());
                if (cleanedAnswer.length() > MAX_ANSWER_LENGTH) {
                    throw new HireLensException(
                            ErrorCode.VALIDATION_FAILED,
                            "Answer for '" + target.getQuestionId() + "' exceeds maximum length of "
                                    + MAX_ANSWER_LENGTH + " characters.");
                }
                String prev = target.getAnswerText() == null ? "" : target.getAnswerText().trim();
                if (cleanedAnswer.isEmpty()) {
                    target.setAnswerText(null);
                    target.setSource(AnswerSourceType.UNANSWERED);
                    target.setConfirmedByCandidate(false);
                    target.setConfirmedAt(null);
                    target.setGroundingCitations(List.of());
                    target.setNeedsCandidateReason(MISSING_ANSWER_REASON);
                } else if (!cleanedAnswer.equals(prev)) {
                    target.setAnswerText(cleanedAnswer);
                    target.setSource(AnswerSourceType.CANDIDATE_MANUAL);
                    target.setGroundingCitations(List.of());
                }
            }

            if (patch.confirmedByCandidate() != null) {
                boolean confirm = patch.confirmedByCandidate();
                if (confirm && !StringUtils.hasText(target.getAnswerText())) {
                    throw new HireLensException(
                            ErrorCode.VALIDATION_FAILED,
                            "Cannot confirm an empty answer for question '" + target.getQuestionId() + "'.");
                }
                target.setConfirmedByCandidate(confirm);
                if (confirm) {
                    target.setConfirmedAt(now);
                    target.setNeedsCandidateReason(null);
                } else {
                    target.setConfirmedAt(null);
                    if (target.getSensitivityLevel() != SensitivityLevel.STANDARD) {
                        target.setNeedsCandidateReason(
                                target.getSensitivityLevel().name()
                                        + " question requires explicit candidate confirmation.");
                    } else if (target.getSource() == AnswerSourceType.AI_DRAFTED) {
                        target.setNeedsCandidateReason(
                                "AI-drafted answer requires candidate review and explicit confirmation.");
                    }
                }
            } else if (target.getSource() == AnswerSourceType.CANDIDATE_MANUAL
                    && StringUtils.hasText(target.getAnswerText())
                    && target.getSensitivityLevel() == SensitivityLevel.STANDARD) {
                // Candidate manually entered a STANDARD answer -> implicitly confirmed unless explicitly unconfirmed
                target.setConfirmedByCandidate(true);
                target.setConfirmedAt(now);
                target.setNeedsCandidateReason(null);
            }

            if (saveVerifiedToAnswerBank
                    && target.isConfirmedByCandidate()
                    && StringUtils.hasText(target.getAnswerText())
                    && target.getSensitivityLevel() == SensitivityLevel.STANDARD
                    && StringUtils.hasText(target.getQuestionKey())) {
                upsertStandardAnswerBankEntry(ownerId, target, now);
            }
        }

        draft.setVersion(Math.max(1, draft.getVersion()) + 1);
        draft.setContentHash(ApplicationDraftService.computeContentHashForDraft(
                draft.getCanonicalJobFingerprint(),
                draft.getResumeSnapshot() != null ? draft.getResumeSnapshot().getArtifactSha256() : "",
                draft.getQuestionAnswers(),
                draft.getCanonicalAnswers()));
        invalidateApprovalIfNeeded(
                draft,
                "Approval automatically invalidated because draft answers were edited.",
                now);
        draft.recalculateWorkflowStatus();
        draft.setUpdatedAt(now);

        ApplicationDraft saved = draftRepository.save(draft);
        if (auditService != null) {
            auditService.recordEvent(
                    ownerId,
                    saved.getId(),
                    AuditEventType.ANSWERS_UPDATED,
                    saved.getVersion(),
                    saved.getContentHash(),
                    AuditActor.CANDIDATE_WEB,
                    "Updated " + patches.size() + " draft answer(s).",
                    Map.of("patchCount", patches.size()));
        }
        return ApplicationDraftResponse.from(saved);
    }

    private void assertDraftEditable(ApplicationDraft draft) {
        if (draft.getWorkflowStatus() == DraftWorkflowStatus.SUBMITTED_CONFIRMED
                || draft.getWorkflowStatus() == DraftWorkflowStatus.SUBMISSION_IN_PROGRESS) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "Application draft is locked because its status is " + draft.getWorkflowStatus().name() + ".");
        }
    }

    private void invalidateApprovalIfNeeded(ApplicationDraft draft, String reason, Instant now) {
        if (approvalService != null) {
            approvalService.invalidateApprovalOnMutation(draft, reason, now);
        } else if (draft.getWorkflowStatus() == DraftWorkflowStatus.APPROVED
                || StringUtils.hasText(draft.getActiveApprovalTokenId())) {
            draft.setActiveApprovalTokenId(null);
            draft.setApprovedVersion(null);
            draft.setApprovedContentHash(null);
            if (draft.getWorkflowStatus() == DraftWorkflowStatus.APPROVED) {
                draft.setWorkflowStatus(DraftWorkflowStatus.READY_FOR_REVIEW);
            }
        }
    }

    private void upsertStandardAnswerBankEntry(String ownerId, DraftQuestionAnswer qa, Instant now) {
        String key = qa.getQuestionKey();
        Optional<AnswerBankEntry> existingOpt =
                answerBankRepository.findByOwnerIdAndQuestionKey(ownerId, key);
        if (existingOpt.isPresent()) {
            AnswerBankEntry existing = existingOpt.get();
            if (existing.getSensitivityLevel() == SensitivityLevel.STANDARD) {
                existing.setAnswerValue(qa.getAnswerText());
                existing.setVerifiedByCandidate(true);
                existing.setUpdatedAt(now);
                answerBankRepository.save(existing);
            }
            return;
        }
        AnswerBankEntry entry = new AnswerBankEntry();
        entry.setOwnerId(ownerId);
        entry.setCategory(AnswerCategory.CUSTOM);
        entry.setQuestionKey(key);
        entry.setQuestionLabel(qa.getLabel());
        entry.setAnswerValue(qa.getAnswerText());
        entry.setSensitivityLevel(SensitivityLevel.STANDARD);
        entry.setRequiresConfirmationPerApplication(false);
        entry.setVerifiedByCandidate(true);
        entry.setCreatedAt(now);
        entry.setUpdatedAt(now);
        answerBankRepository.save(entry);
    }

    public static String sanitizeUntrustedText(String raw, int maxLen, String fieldName) {
        if (raw == null) {
            return "";
        }
        String normalized = TextSanitizer.normalizeExtractedText(raw);
        String stripped = PROMPT_INJECTION_TAGS.matcher(normalized).replaceAll(" ");
        stripped = WHITESPACE_COLLAPSE.matcher(stripped).replaceAll(" ").trim();
        if (stripped.length() > maxLen) {
            return stripped.substring(0, maxLen).trim();
        }
        return stripped;
    }

    private static List<String> sanitizeOptions(List<String> rawOptions) {
        if (rawOptions == null || rawOptions.isEmpty()) {
            return List.of();
        }
        List<String> cleaned = new ArrayList<>();
        int limit = Math.min(rawOptions.size(), MAX_OPTIONS_COUNT);
        for (int i = 0; i < limit; i++) {
            String item = sanitizeUntrustedText(rawOptions.get(i), MAX_OPTION_LENGTH, "option");
            if (!item.isEmpty()) {
                cleaned.add(item);
            }
        }
        return cleaned;
    }

    public static SensitivityLevel classifySensitivity(String questionKey, String label) {
        String combined = ((questionKey == null ? "" : questionKey.replace('_', ' ')) + " "
                + (label == null ? "" : label)).toLowerCase(Locale.ROOT);
        for (String kw : LEGAL_KEYWORDS) {
            if (combined.contains(kw)) {
                return SensitivityLevel.LEGAL;
            }
        }
        for (String kw : SENSITIVE_KEYWORDS) {
            if (combined.contains(kw)) {
                return SensitivityLevel.SENSITIVE;
            }
        }
        return SensitivityLevel.STANDARD;
    }

    static Optional<String> matchCandidateProfileFact(
            CandidateProfile profile, String questionKey, String label) {
        if (profile == null) {
            return Optional.empty();
        }
        String keyNorm = normalizeForMatch(questionKey);
        String labelNorm = normalizeForMatch(label);

        if (matchesAny(keyNorm, labelNorm, "full name", "your name", "candidate name", "legal name", "name")) {
            return nonBlank(profile.getFullName());
        }
        if (matchesAny(keyNorm, labelNorm, "email", "email address", "e mail")) {
            return nonBlank(profile.getEmail());
        }
        if (matchesAny(keyNorm, labelNorm, "phone", "phone number", "mobile", "mobile number", "contact number")) {
            return nonBlank(profile.getPhone());
        }
        if (matchesAny(keyNorm, labelNorm, "linkedin", "linkedin url", "linkedin profile")) {
            return nonBlank(profile.getLinkedinUrl());
        }
        if (matchesAny(keyNorm, labelNorm, "github", "github url", "github profile")) {
            return nonBlank(profile.getGithubUrl());
        }
        if (matchesAny(keyNorm, labelNorm, "portfolio", "portfolio url", "personal website", "website")) {
            return nonBlank(profile.getPortfolioUrl());
        }
        if (matchesAny(keyNorm, labelNorm, "leetcode", "leetcode url", "leetcode profile")) {
            return nonBlank(profile.getLeetcodeUrl());
        }
        if (matchesAny(keyNorm, labelNorm, "current city", "city", "current location", "location")) {
            return nonBlank(profile.getCurrentCity());
        }
        if (matchesAny(keyNorm, labelNorm, "current country", "country")) {
            return nonBlank(profile.getCurrentCountry());
        }
        if (matchesAny(keyNorm, labelNorm, "degree", "highest degree", "qualification")) {
            return nonBlank(profile.getDegree());
        }
        if (matchesAny(keyNorm, labelNorm, "branch", "major", "field of study", "specialization", "discipline")) {
            return nonBlank(profile.getBranch());
        }
        if (matchesAny(keyNorm, labelNorm, "institution", "university", "college", "school", "college name")) {
            return nonBlank(profile.getInstitution());
        }
        if (matchesAny(keyNorm, labelNorm, "graduation year", "year of graduation", "passing year", "batch year")) {
            return profile.getGraduationYear() != null
                    ? Optional.of(String.valueOf(profile.getGraduationYear()))
                    : Optional.empty();
        }
        if (matchesAny(keyNorm, labelNorm, "cgpa", "gpa", "cgpa or percentage", "percentage")) {
            return nonBlank(profile.getCgpaOrPercentage());
        }
        return Optional.empty();
    }

    static Optional<AnswerBankEntry> matchAnswerBankEntry(
            List<AnswerBankEntry> entries, String questionKey, String label) {
        if (entries == null || entries.isEmpty()) {
            return Optional.empty();
        }
        String normKey = normalizeForMatch(questionKey);
        String normLabel = normalizeForMatch(label);

        // Pass 1: exact normalized questionKey match
        for (AnswerBankEntry entry : entries) {
            if (entry == null || !entry.isVerifiedByCandidate() || !StringUtils.hasText(entry.getAnswerValue())) {
                continue;
            }
            String entryKey = normalizeForMatch(entry.getQuestionKey());
            if (!entryKey.isEmpty() && (entryKey.equals(normKey) || entryKey.equals(normLabel))) {
                return Optional.of(entry);
            }
        }

        // Pass 2: exact normalized questionLabel or alternativePhrasings match
        for (AnswerBankEntry entry : entries) {
            if (entry == null || !entry.isVerifiedByCandidate() || !StringUtils.hasText(entry.getAnswerValue())) {
                continue;
            }
            String entryLabel = normalizeForMatch(entry.getQuestionLabel());
            if (!entryLabel.isEmpty() && (entryLabel.equals(normLabel) || entryLabel.equals(normKey))) {
                return Optional.of(entry);
            }
            if (entry.getAlternativePhrasings() != null) {
                for (String alt : entry.getAlternativePhrasings()) {
                    String normAlt = normalizeForMatch(alt);
                    if (!normAlt.isEmpty() && (normAlt.equals(normLabel) || normAlt.equals(normKey))) {
                        return Optional.of(entry);
                    }
                }
            }
        }

        return Optional.empty();
    }

    private static boolean matchesAny(String keyNorm, String labelNorm, String... candidates) {
        for (String c : candidates) {
            if (c.equals(keyNorm) || c.equals(labelNorm)) {
                return true;
            }
        }
        return false;
    }

    private static Optional<String> nonBlank(String value) {
        return StringUtils.hasText(value) ? Optional.of(value.trim()) : Optional.empty();
    }

    private static SensitivityLevel maxSensitivity(SensitivityLevel a, SensitivityLevel b) {
        if (a == SensitivityLevel.LEGAL || b == SensitivityLevel.LEGAL) {
            return SensitivityLevel.LEGAL;
        }
        if (a == SensitivityLevel.SENSITIVE || b == SensitivityLevel.SENSITIVE) {
            return SensitivityLevel.SENSITIVE;
        }
        return SensitivityLevel.STANDARD;
    }

    private static String normalizeForMatch(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        return NON_ALNUM_SPACE.matcher(raw.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }

    private static String normalizeSlug(String raw, String fallback) {
        String norm = normalizeForMatch(raw).replace(' ', '_');
        if (norm.isEmpty()) {
            return fallback;
        }
        return norm.length() > 80 ? norm.substring(0, 80).replaceAll("_+$", "") : norm;
    }

    private static String makeUniqueId(String base, Set<String> used) {
        if (used.add(base)) {
            return base;
        }
        int suffix = 2;
        while (!used.add(base + "_" + suffix)) {
            suffix++;
        }
        return base + "_" + suffix;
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
