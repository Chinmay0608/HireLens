package com.hirelens.apply.profile.service;

import com.hirelens.apply.profile.dto.AnswerBankEntryResponse;
import com.hirelens.apply.profile.dto.AnswerBankListResponse;
import com.hirelens.apply.profile.dto.CreateAnswerBankEntryRequest;
import com.hirelens.apply.profile.dto.UpdateAnswerBankEntryRequest;
import com.hirelens.apply.profile.model.AnswerBankEntry;
import com.hirelens.apply.profile.model.AnswerCategory;
import com.hirelens.apply.profile.model.SensitivityLevel;
import com.hirelens.apply.profile.repository.AnswerBankEntryRepository;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.PaginationUtils;
import java.time.Instant;
import java.util.List;
import org.bson.types.ObjectId;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

@Service
public class AnswerBankService {

    private final AnswerBankEntryRepository answerRepository;
    private final OwnerContext ownerContext;

    public AnswerBankService(
            AnswerBankEntryRepository answerRepository,
            OwnerContext ownerContext) {
        this.answerRepository = answerRepository;
        this.ownerContext = ownerContext;
    }

    public AnswerBankListResponse listAnswers(
            AnswerCategory category,
            SensitivityLevel sensitivityLevel,
            int page,
            int size) {
        Pageable pageable = resolveUpdatedAtDescPage(page, size);
        String ownerId = ownerContext.getCurrentOwnerId();

        List<AnswerBankEntry> entries;
        long totalCount;
        if (category != null && sensitivityLevel != null) {
            entries = answerRepository.findByOwnerIdAndCategoryAndSensitivityLevelOrderByUpdatedAtDesc(
                    ownerId, category, sensitivityLevel, pageable);
            totalCount = answerRepository.countByOwnerIdAndCategoryAndSensitivityLevel(
                    ownerId, category, sensitivityLevel);
        } else if (category != null) {
            entries = answerRepository.findByOwnerIdAndCategoryOrderByUpdatedAtDesc(
                    ownerId, category, pageable);
            totalCount = answerRepository.countByOwnerIdAndCategory(ownerId, category);
        } else if (sensitivityLevel != null) {
            entries = answerRepository.findByOwnerIdAndSensitivityLevelOrderByUpdatedAtDesc(
                    ownerId, sensitivityLevel, pageable);
            totalCount = answerRepository.countByOwnerIdAndSensitivityLevel(ownerId, sensitivityLevel);
        } else {
            entries = answerRepository.findByOwnerIdOrderByUpdatedAtDesc(ownerId, pageable);
            totalCount = answerRepository.countByOwnerId(ownerId);
        }

        if (totalCount == 0 && !entries.isEmpty()) {
            totalCount = entries.size();
        }
        List<AnswerBankEntryResponse> items = entries.stream()
                .map(AnswerBankEntryResponse::from)
                .toList();
        boolean hasMore = PaginationUtils.hasMore(pageable.getPageNumber(), pageable.getPageSize(), totalCount);
        return new AnswerBankListResponse(items, totalCount, pageable.getPageNumber(), pageable.getPageSize(), hasMore);
    }

    public AnswerBankEntryResponse createAnswer(CreateAnswerBankEntryRequest request) {
        if (request == null) {
            throw new HireLensException(ErrorCode.BAD_REQUEST, "Answer entry payload must not be null.");
        }
        if (request.category() == null) {
            throw new HireLensException(ErrorCode.VALIDATION_FAILED, "Field 'category' is required.");
        }
        if (request.sensitivityLevel() == null) {
            throw new HireLensException(ErrorCode.VALIDATION_FAILED, "Field 'sensitivityLevel' is required.");
        }

        String ownerId = ownerContext.getCurrentOwnerId();
        String normalizedKey = ProfileInputSanitizer.normalizeQuestionKey(request.questionKey());
        if (answerRepository.existsByOwnerIdAndQuestionKey(ownerId, normalizedKey)) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "An answer bank entry with questionKey '" + normalizedKey + "' already exists.");
        }

        Instant now = Instant.now();
        AnswerBankEntry entry = new AnswerBankEntry();
        entry.setOwnerId(ownerId);
        entry.setCategory(request.category());
        entry.setQuestionKey(normalizedKey);
        entry.setQuestionLabel(ProfileInputSanitizer.sanitizeRequiredSingleLine(
                request.questionLabel(), 250, "questionLabel"));
        entry.setAlternativePhrasings(ProfileInputSanitizer.sanitizeStringList(
                request.alternativePhrasings(), 20, 250, "alternativePhrasings"));
        entry.setAnswerValue(ProfileInputSanitizer.sanitizeRequiredMultiLine(
                request.answerValue(), 4000, "answerValue"));
        entry.setSensitivityLevel(request.sensitivityLevel());
        entry.setRequiresConfirmationPerApplication(resolveEffectiveConfirmationFlag(
                request.sensitivityLevel(), request.requiresConfirmationPerApplication()));
        entry.setVerifiedByCandidate(Boolean.TRUE.equals(request.verifiedByCandidate()));
        entry.setCreatedAt(now);
        entry.setUpdatedAt(now);

        try {
            return AnswerBankEntryResponse.from(answerRepository.save(entry));
        } catch (DuplicateKeyException ex) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "An answer bank entry with questionKey '" + normalizedKey + "' already exists.");
        }
    }

    public AnswerBankEntryResponse updateAnswer(String id, UpdateAnswerBankEntryRequest request) {
        validateObjectId(id);
        if (request == null) {
            throw new HireLensException(ErrorCode.BAD_REQUEST, "Update payload must not be null.");
        }

        String ownerId = ownerContext.getCurrentOwnerId();
        AnswerBankEntry entry = answerRepository.findByIdAndOwnerId(id, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Answer bank entry not found for id: " + id));

        if (request.category() != null) {
            entry.setCategory(request.category());
        }
        if (request.questionKey() != null) {
            String normalizedKey = ProfileInputSanitizer.normalizeQuestionKey(request.questionKey());
            if (!normalizedKey.equals(entry.getQuestionKey())
                    && answerRepository.existsByOwnerIdAndQuestionKeyAndIdNot(ownerId, normalizedKey, id)) {
                throw new HireLensException(
                        ErrorCode.CONFLICT,
                        "An answer bank entry with questionKey '" + normalizedKey + "' already exists.");
            }
            entry.setQuestionKey(normalizedKey);
        }
        if (request.questionLabel() != null) {
            entry.setQuestionLabel(ProfileInputSanitizer.sanitizeRequiredSingleLine(
                    request.questionLabel(), 250, "questionLabel"));
        }
        if (request.alternativePhrasings() != null) {
            entry.setAlternativePhrasings(ProfileInputSanitizer.sanitizeStringList(
                    request.alternativePhrasings(), 20, 250, "alternativePhrasings"));
        }
        if (request.answerValue() != null) {
            entry.setAnswerValue(ProfileInputSanitizer.sanitizeRequiredMultiLine(
                    request.answerValue(), 4000, "answerValue"));
        }

        SensitivityLevel effectiveLevel = request.sensitivityLevel() != null
                ? request.sensitivityLevel()
                : entry.getSensitivityLevel();
        entry.setSensitivityLevel(effectiveLevel);

        Boolean requestedConfirm = request.requiresConfirmationPerApplication() != null
                ? request.requiresConfirmationPerApplication()
                : entry.isRequiresConfirmationPerApplication();
        entry.setRequiresConfirmationPerApplication(
                resolveEffectiveConfirmationFlag(effectiveLevel, requestedConfirm));

        if (request.verifiedByCandidate() != null) {
            entry.setVerifiedByCandidate(request.verifiedByCandidate());
        }

        entry.setUpdatedAt(Instant.now());

        try {
            return AnswerBankEntryResponse.from(answerRepository.save(entry));
        } catch (DuplicateKeyException ex) {
            throw new HireLensException(
                    ErrorCode.CONFLICT,
                    "An answer bank entry with questionKey '" + entry.getQuestionKey() + "' already exists.");
        }
    }

    public void deleteAnswer(String id) {
        validateObjectId(id);
        String ownerId = ownerContext.getCurrentOwnerId();
        AnswerBankEntry entry = answerRepository.findByIdAndOwnerId(id, ownerId)
                .orElseThrow(() -> new HireLensException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Answer bank entry not found for id: " + id));
        answerRepository.deleteByIdAndOwnerId(entry.getId(), ownerId);
    }

    /**
     * Enforces domain rule: SENSITIVE and LEGAL entries always require per-application confirmation
     * and can never be auto-submitted without explicit candidate review.
     */
    static boolean resolveEffectiveConfirmationFlag(
            SensitivityLevel sensitivityLevel, Boolean requestedConfirmation) {
        if (sensitivityLevel != null && sensitivityLevel.isMandatoryPerApplicationConfirmation()) {
            return true;
        }
        return Boolean.TRUE.equals(requestedConfirmation);
    }

    private Pageable resolveUpdatedAtDescPage(int page, int size) {
        if (page < 0) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Query parameter 'page' must be greater than or equal to 0.");
        }
        if (page > PaginationUtils.MAX_PAGE) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Query parameter 'page' must not exceed " + PaginationUtils.MAX_PAGE + ".");
        }
        int clampedSize = PaginationUtils.clampSize(size);
        return PageRequest.of(page, clampedSize, Sort.by(Sort.Direction.DESC, "updatedAt"));
    }

    private void validateObjectId(String id) {
        if (id == null || !ObjectId.isValid(id)) {
            throw new HireLensException(
                    ErrorCode.INVALID_IDENTIFIER,
                    "Invalid answer entry id format: '" + id + "'. Expected a 24-character hex identifier.");
        }
    }
}
