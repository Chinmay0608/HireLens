package com.hirelens.apply.profile.service;

import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;
import com.hirelens.common.util.TextSanitizer;
import com.hirelens.resume.parser.ResumeLinkNormalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Sanitizes and validates candidate profile, eligibility policy, URL, and answer-bank inputs
 * without logging personal values.
 */
public final class ProfileInputSanitizer {

    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\x00-\\x1F\\x7F\\u200B-\\u200D\\uFEFF]+");
    private static final Pattern WHITESPACE_RUN = Pattern.compile("\\s+");
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9.-]{1,253}\\.[A-Za-z]{2,24}$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^[0-9+()\\-\\s.]{5,32}$");
    private static final Pattern QUESTION_KEY_VALID = Pattern.compile("^[a-z0-9]+(?:_[a-z0-9]+)*$");

    private ProfileInputSanitizer() {
    }

    public static String sanitizeOptionalSingleLine(String raw, int maxLen, String fieldName) {
        if (raw == null) {
            return null;
        }
        String cleaned = CONTROL_CHARS.matcher(raw).replaceAll(" ");
        cleaned = WHITESPACE_RUN.matcher(cleaned).replaceAll(" ").trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        if (cleaned.length() > maxLen) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Field '" + fieldName + "' exceeds maximum length of " + maxLen + " characters.");
        }
        return cleaned;
    }

    public static String sanitizeRequiredSingleLine(String raw, int maxLen, String fieldName) {
        String cleaned = sanitizeOptionalSingleLine(raw, maxLen, fieldName);
        if (cleaned == null) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Field '" + fieldName + "' must not be blank.");
        }
        return cleaned;
    }

    public static String sanitizeRequiredMultiLine(String raw, int maxLen, String fieldName) {
        if (raw == null) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Field '" + fieldName + "' must not be blank.");
        }
        String cleaned = TextSanitizer.normalizeExtractedText(raw);
        if (cleaned.isEmpty()) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Field '" + fieldName + "' must not be blank.");
        }
        if (cleaned.length() > maxLen) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Field '" + fieldName + "' exceeds maximum length of " + maxLen + " characters.");
        }
        return cleaned;
    }

    public static String sanitizeOptionalEmail(String raw) {
        String cleaned = sanitizeOptionalSingleLine(raw, 254, "email");
        if (cleaned == null) {
            return null;
        }
        if (!EMAIL_PATTERN.matcher(cleaned).matches()) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Field 'email' must be a valid email address.");
        }
        return cleaned.toLowerCase(Locale.ROOT);
    }

    public static String sanitizeOptionalPhone(String raw) {
        String cleaned = sanitizeOptionalSingleLine(raw, 40, "phone");
        if (cleaned == null) {
            return null;
        }
        if (!PHONE_PATTERN.matcher(cleaned).matches()) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Field 'phone' contains unsupported characters or invalid length.");
        }
        return cleaned;
    }

    public static String sanitizeOptionalUrl(String raw, String fieldName) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        Optional<String> normalized = ResumeLinkNormalizer.normalizeAndValidate(trimmed);
        if (normalized.isEmpty()) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Field '" + fieldName + "' must be a valid http or https URL.");
        }
        return normalized.get();
    }

    public static List<String> sanitizeStringList(
            List<String> rawItems, int maxItems, int maxItemLen, String fieldName) {
        if (rawItems == null || rawItems.isEmpty()) {
            return List.of();
        }
        if (rawItems.size() > maxItems) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Field '" + fieldName + "' must contain at most " + maxItems + " items.");
        }
        Set<String> seenLower = new LinkedHashSet<>();
        List<String> result = new ArrayList<>();
        for (String item : rawItems) {
            String cleaned = sanitizeOptionalSingleLine(item, maxItemLen, fieldName);
            if (cleaned == null) {
                continue;
            }
            String key = cleaned.toLowerCase(Locale.ROOT);
            if (seenLower.add(key)) {
                result.add(cleaned);
            }
        }
        return List.copyOf(result);
    }

    public static String normalizeQuestionKey(String raw) {
        String cleaned = sanitizeOptionalSingleLine(raw, 100, "questionKey");
        if (cleaned == null) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Field 'questionKey' must not be blank.");
        }
        String slug = cleaned.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\-/]+", "_")
                .replaceAll("[^a-z0-9_]", "")
                .replaceAll("_+", "_")
                .replaceAll("^_+|_+$", "");

        if (slug.isEmpty() || slug.length() > 80 || !QUESTION_KEY_VALID.matcher(slug).matches()) {
            throw new HireLensException(
                    ErrorCode.VALIDATION_FAILED,
                    "Field 'questionKey' must normalize to a lowercase alphanumeric/underscore slug (1-80 chars).");
        }
        return slug;
    }
}
