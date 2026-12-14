package com.hirelens.agent.core;

import com.hirelens.ai.AiException;
import com.hirelens.ai.AiException.AiFailureReason;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Shared validation and resume-evidence grounding engine reused by independent review agent
 * validators. Rejects malformed schemas, out-of-range scores, unsupported candidate claims,
 * stopword-only matches, and scattered bag-of-words fabrications while preserving legitimate
 * verbatim quotes, minor punctuation differences, and local-window paraphrasing/ellipses.
 */
@Component
public class ResumeEvidenceGrounder {

    private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^a-z0-9]+");

    private static final Set<String> GROUNDING_STOPWORDS = Set.of(
            "a", "an", "and", "are", "as", "at", "be", "been", "being", "by", "can", "could",
            "did", "do", "does", "for", "from", "had", "has", "have", "he", "her", "his", "in",
            "into", "is", "it", "its", "may", "my", "of", "on", "or", "our", "out", "over",
            "per", "she", "should", "so", "such", "than", "that", "the", "their", "them", "then",
            "there", "these", "they", "this", "those", "through", "to", "under", "up", "us",
            "use", "used", "using", "via", "was", "we", "were", "what", "when", "where", "which",
            "while", "who", "will", "with", "within", "without", "would", "you", "your");

    private static final Set<String> SHORT_TECH_TOKENS = Set.of("c", "r");

    public void validateCommonFields(
            String agentLabel,
            int overallFitScore,
            FitVerdict verdict,
            List<String> keyStrengths,
            List<String> keyConcernsAndGaps,
            List<ResumeEvidenceItem> resumeEvidence,
            List<String> missingOrInsufficientEvidence,
            List<String> actionableRecommendations,
            int confidenceScore,
            String evaluationExplanation,
            String sourceResumeText) {
        validateScoreRange(agentLabel + ".overallFitScore", overallFitScore);
        if (verdict == null) {
            throw malformed(agentLabel + ".verdict is required.");
        }
        requireNonNullList(keyStrengths, agentLabel + ".keyStrengths");
        requireNonNullList(keyConcernsAndGaps, agentLabel + ".keyConcernsAndGaps");
        requireNonNullList(resumeEvidence, agentLabel + ".resumeEvidence");
        requireNonNullList(missingOrInsufficientEvidence, agentLabel + ".missingOrInsufficientEvidence");
        requireNonNullList(actionableRecommendations, agentLabel + ".actionableRecommendations");
        validateScoreRange(agentLabel + ".confidenceScore", confidenceScore);
        requireText(evaluationExplanation, agentLabel + ".evaluationExplanation");

        if (!keyStrengths.isEmpty() && resumeEvidence.isEmpty()) {
            throw malformed(agentLabel
                    + " reported keyStrengths without any grounded resumeEvidence items.");
        }

        validateEvidenceItems(agentLabel, resumeEvidence, sourceResumeText);
    }

    public void validateEvidenceItems(
            String agentLabel, List<ResumeEvidenceItem> evidenceItems, String sourceResumeText) {
        String normalizedResume = normalizeForGrounding(sourceResumeText);
        List<String> resumeContentTokens = extractContentTokens(normalizedResume);

        for (ResumeEvidenceItem item : evidenceItems) {
            if (item == null) {
                throw malformed(agentLabel + ".resumeEvidence contains a null entry.");
            }
            requireText(item.claim(), agentLabel + ".resumeEvidence.claim");
            requireText(item.resumeExcerpt(), agentLabel + ".resumeEvidence.resumeExcerpt");
            if (!isExcerptGrounded(item.resumeExcerpt(), normalizedResume, resumeContentTokens)) {
                throw malformed(agentLabel + " cited ungrounded resumeEvidence for claim '"
                        + item.claim() + "'.");
            }
        }
    }

    public void assertExcerptGrounded(String fieldLabel, String excerpt, String sourceResumeText) {
        requireText(excerpt, fieldLabel);
        if (!isGroundedExcerpt(excerpt, sourceResumeText)) {
            throw malformed(fieldLabel + " could not be grounded in the uploaded resume text.");
        }
    }

    public boolean isGroundedExcerpt(String excerpt, String sourceResumeText) {
        String normalizedResume = normalizeForGrounding(sourceResumeText);
        List<String> resumeContentTokens = extractContentTokens(normalizedResume);
        return isExcerptGrounded(excerpt, normalizedResume, resumeContentTokens);
    }

    public void validateScoreRange(String fieldName, int value) {
        if (value < 0 || value > 100) {
            throw malformed(fieldName + " must be between 0 and 100 (got " + value + ").");
        }
    }

    public void requireText(String value, String fieldName) {
        if (!StringUtils.hasText(value)) {
            throw malformed(fieldName + " must not be blank.");
        }
    }

    public void requireNonNullList(List<?> list, String fieldName) {
        if (list == null) {
            throw malformed("Required list field '" + fieldName + "' was null.");
        }
    }

    public void requireNonEmptyList(List<?> list, String fieldName) {
        requireNonNullList(list, fieldName);
        if (list.isEmpty()) {
            throw malformed("Required list field '" + fieldName + "' must not be empty.");
        }
    }

    public AiException malformed(String detail) {
        return new AiException(AiFailureReason.MALFORMED_OUTPUT, detail, false);
    }

    /**
     * Checks whether {@code excerpt} is grounded in {@code normalizedResume}:
     * 1. Exact normalized substring match (covers verbatim quotes ignoring punctuation/case).
     * 2. Stopword-filtered local-window ordered match: requires >= 75% content-token coverage
     *    within a single localized token window AND ordered structural preservation (either an
     *    ordered adjacent content bigram within a tight gap or >= 70% longest-ordered-subsequence
     *    coverage), rejecting stopword padding and scattered bag-of-words fabrications.
     */
    private boolean isExcerptGrounded(
            String excerpt, String normalizedResume, List<String> resumeContentTokens) {
        String normalizedQuote = normalizeForGrounding(excerpt);
        if (normalizedQuote.isEmpty() || normalizedResume.isEmpty()) {
            return false;
        }
        if (normalizedResume.contains(normalizedQuote)) {
            return true;
        }

        List<String> quoteContentTokens = extractContentTokens(normalizedQuote);
        if (quoteContentTokens.size() < 2 || resumeContentTokens.isEmpty()) {
            return false;
        }

        int qLen = quoteContentTokens.size();
        int maxWindowSize = Math.min(resumeContentTokens.size(), Math.max(qLen * 2, qLen + 6));
        Set<String> quoteUnique = new HashSet<>(quoteContentTokens);

        for (int start = 0; start < resumeContentTokens.size(); start++) {
            // Only anchor windows on tokens that appear in the quote for fast O(N * W) scanning
            if (!quoteUnique.contains(resumeContentTokens.get(start))) {
                continue;
            }
            int end = Math.min(resumeContentTokens.size(), start + maxWindowSize);
            List<String> window = resumeContentTokens.subList(start, end);

            Set<String> windowSet = new HashSet<>(window);
            long matchedContent = quoteContentTokens.stream().filter(windowSet::contains).count();
            double localCoverage = (double) matchedContent / qLen;
            if (localCoverage < 0.75) {
                continue;
            }

            // Require order preservation within the same local window
            int orderedMatches = longestOrderedMatchCount(quoteContentTokens, window);
            double orderedRatio = (double) orderedMatches / qLen;
            if (orderedRatio >= 0.70 || hasTightOrderedBigram(quoteContentTokens, window)) {
                return true;
            }
        }
        return false;
    }

    private int longestOrderedMatchCount(List<String> quoteTokens, List<String> window) {
        int matched = 0;
        int windowIdx = 0;
        for (String qTok : quoteTokens) {
            for (int j = windowIdx; j < window.size(); j++) {
                if (qTok.equals(window.get(j))) {
                    matched++;
                    windowIdx = j + 1;
                    break;
                }
            }
        }
        return matched;
    }

    private boolean hasTightOrderedBigram(List<String> quoteTokens, List<String> window) {
        for (int i = 0; i < quoteTokens.size() - 1; i++) {
            String first = quoteTokens.get(i);
            String second = quoteTokens.get(i + 1);
            for (int w = 0; w < window.size() - 1; w++) {
                if (!first.equals(window.get(w))) {
                    continue;
                }
                int lookaheadLimit = Math.min(window.size(), w + 4);
                for (int next = w + 1; next < lookaheadLimit; next++) {
                    if (second.equals(window.get(next))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private String normalizeForGrounding(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        return NON_ALPHANUMERIC.matcher(text.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }

    private List<String> extractContentTokens(String normalized) {
        if (normalized.isEmpty()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String tok : Arrays.asList(normalized.split(" "))) {
            if (tok.isEmpty()) {
                continue;
            }
            if (tok.length() == 1 && !SHORT_TECH_TOKENS.contains(tok)) {
                continue;
            }
            if (!GROUNDING_STOPWORDS.contains(tok)) {
                result.add(tok);
            }
        }
        return result;
    }
}
