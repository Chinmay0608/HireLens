package com.hirelens.agent.fixer;

import com.hirelens.agent.core.ResumeEvidenceGrounder;
import com.hirelens.agent.fixer.ResumeFixerPlan.GeneratedSuggestion;
import com.hirelens.agent.fixer.ResumeFixerPlan.MissingSkillGuidance;
import com.hirelens.ai.AiException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Strict anti-fabrication and evidence-grounding validator for AI Resume Fixer outputs.
 * Enforces claim-level numeric grounding (unit + context), rejects fabricated skills/credentials,
 * ownership/leadership escalations, and JD-borrowed responsibilities absent from the resume,
 * and flags ambiguous rewrites as requiring candidate confirmation.
 */
@Component
public class ResumeFixerOutputValidator {

    private static final Logger log = LoggerFactory.getLogger(ResumeFixerOutputValidator.class);

    // Typed claim-level numeric patterns (never rely on bare digit matching)
    private static final Pattern YEARS_CLAIM_PATTERN = Pattern.compile(
            "(?i)(?:over|more than|nearly|almost|around|approximately)?\\s*\\b(\\d+(?:\\.\\d+)?)\\+?\\s*(?:years?|yrs?)\\b");

    private static final Pattern PERCENT_CLAIM_PATTERN = Pattern.compile(
            "(?i)\\b(\\d+(?:[.,]\\d+)?)\\s*(?:%|percent\\b)");

    private static final Pattern CURRENCY_CLAIM_PATTERN = Pattern.compile(
            "(?i)(?:\\$|€|£|₹|\\b(?:usd|eur|gbp|inr)\\s+)\\s*(\\d+(?:[.,]\\d+)?)\\s*(k|m|b|thousand|million|billion)?\\b");

    private static final Pattern MULTIPLIER_CLAIM_PATTERN = Pattern.compile(
            "(?i)\\b(\\d+(?:[.,]\\d+)?)\\s*x\\b");

    private static final Pattern PERF_UNIT_CLAIM_PATTERN = Pattern.compile(
            "(?i)\\b(\\d+(?:[.,]\\d+)?)\\s*(ms|milliseconds?|sec|seconds?|mins?|minutes?|hrs?|hours?|rps|qps|tps|gb|tb|mb|kb|pb)\\b");

    private static final Pattern SCALE_SUFFIX_CLAIM_PATTERN = Pattern.compile(
            "(?i)\\b(\\d+(?:[.,]\\d+)?)\\s*(k|m|b|thousand|million|billion)\\+?\\b");

    private static final Pattern COUNT_ENTITY_CLAIM_PATTERN = Pattern.compile(
            "(?i)\\b(\\d{1,3}(?:,\\d{3})+|\\d+)\\+?\\s*(?:[a-z-]+\\s+)?(users?|customers?|clients?|requests?|transactions?|events?|messages?|services?|microservices?|engineers?|developers?|members?|teams?|nodes?|clusters?|servers?|databases?|deployments?|projects?|systems?|pipelines?|endpoints?|apis?)\\b");

    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile(
            "(?i)\\[(?:add|confirm|insert|your|specify|metric|number|x%|verify)[^\\]]*\\]");

    private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^a-z0-9]+");

    private static final Pattern SPELLED_MULTIPLIER_PATTERN = Pattern.compile(
            "(?i)\\b(doubled|tripled|quadrupled|halved|twofold|threefold|fourfold|fivefold|tenfold)\\b");

    private static final Pattern SPELLED_NUMBER_WORD_PATTERN = Pattern.compile(
            "(?i)\\b(one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|fifteen|twenty|thirty|forty|fifty|hundred|thousand|million|billion|dozen)\\b");

    private static final List<String> GUARDED_SKILLS_AND_CREDENTIALS = List.of(
            // Cloud & Infrastructure
            "aws", "amazon web services", "gcp", "google cloud", "azure", "microsoft azure",
            "kubernetes", "k8s", "docker", "terraform", "ansible", "helm", "istio",
            "ci/cd", "github actions", "gitlab ci", "jenkins", "circleci", "argo cd", "linux",
            // Languages & Frameworks
            "java", "spring boot", "kotlin", "python", "javascript", "typescript", "node.js", "nodejs",
            "golang", "rust", "c++", "c#", ".net", "scala", "elixir", "php", "ruby", "ruby on rails",
            "react", "angular", "vue.js", "next.js", "svelte", "django", "flask", "fastapi", "express",
            // Data, Messaging & Search
            "postgresql", "postgres", "mysql", "mongodb", "redis", "dynamodb", "oracle", "sql server",
            "apache kafka", "kafka", "rabbitmq", "graphql", "grpc", "snowflake", "apache spark",
            "pyspark", "airflow", "databricks", "hadoop", "cassandra", "elasticsearch",
            // Observability, AI/ML & Credentials
            "prometheus", "grafana", "datadog", "splunk", "opentelemetry",
            "machine learning", "deep learning", "pytorch", "tensorflow", "langchain",
            "aws certified", "gcp professional", "azure solutions architect",
            "certified kubernetes", "cka", "ckad", "cissp", "pmp", "csm", "scrum master",
            "ph.d", "phd", "mba", "master of science");

    private static final List<String> GUARDED_RESPONSIBILITIES_AND_CLAIMS = List.of(
            "postmortem", "postmortems", "incident postmortem", "incident postmortems",
            "root cause analysis", "on-call", "on call", "structured logging", "distributed tracing",
            "telemetry", "error budget", "chaos engineering", "disaster recovery",
            "data modeling", "query optimization", "database sharding", "schema design",
            "capacity planning", "cost optimization", "cost reduction", "cost savings",
            "revenue growth", "customer retention", "conversion rate", "sla compliance",
            "ci/cd quality gates", "zero-downtime", "multi-region", "event-driven",
            "message-driven", "streaming architecture", "payment settlement", "financial workflows",
            "ledger systems", "pci-dss", "soc 2", "gdpr", "hipaa", "zero trust",
            "penetration testing", "enterprise-scale", "global scale", "mission-critical",
            "low-latency", "sub-second", "high-availability", "high availability",
            "design reviews", "budget ownership", "vendor management", "hiring",
            "executive stakeholders", "data pipelines");

    private static final List<String> MODEST_CONTRIBUTION_PHRASES = List.of(
            "contributed to", "assisted", "helped", "supported", "participated in",
            "worked on", "collaborated", "paired on", "maintained", "monitored", "tested");

    private static final List<String> HIGH_AUTHORITY_ESCALATION_TERMS = List.of(
            "architected", "spearheaded", "led", "owned", "directed", "headed",
            "managed", "championed", "pioneered", "founded", "oversaw",
            "solely", "single-handedly", "end-to-end ownership", "technical owner");

    private static final List<String> LEADERSHIP_OWNERSHIP_TERMS = List.of(
            "spearheaded", "led a team", "led the team", "led engineers", "led cross-functional",
            "architected and led", "owned end-to-end", "directed", "headed", "managed a team",
            "solely", "single-handedly", "pioneered", "founded", "oversaw", "technical owner");

    private static final Set<String> STOPWORDS = Set.of(
            "the", "and", "for", "with", "that", "this", "from", "into", "using", "across",
            "through", "over", "under", "about", "their", "your", "our", "have", "has", "had",
            "will", "would", "should", "could", "must", "need", "needs", "seeking", "hiring",
            "role", "team", "work", "working", "strong", "solid", "proven", "hands", "experience",
            "experienced", "years", "plus", "preferred", "required", "qualifications",
            "responsibilities", "ability", "skills", "good", "great", "clean", "clear", "high",
            "better", "more", "most", "well", "also", "such", "both", "each", "other", "than",
            "then", "when", "where", "while", "during", "within", "between", "including",
            "related", "based", "focused", "driven", "building", "build", "built", "maintain",
            "maintaining", "support", "supporting", "ensure", "ensuring", "improve", "improving",
            "enhance", "enhancing", "align", "aligned", "deliver", "delivering", "delivered",
            "serve", "serving", "handle", "handling", "software", "backend", "engineer",
            "engineering", "senior", "mid", "level", "production", "systems", "services",
            "applications", "solutions", "technical", "modern", "best", "practices");

    private static final String CONFIRMATION_NOTE =
            "[Candidate confirmation required: proposed phrasing extends beyond verbatim resume evidence.]";

    private final ResumeEvidenceGrounder grounder;

    public ResumeFixerOutputValidator(ResumeEvidenceGrounder grounder) {
        this.grounder = grounder;
    }

    public record ValidatedPlanResult(
            ResumeFixerPlan plan,
            int rejectedSuggestionCount,
            List<String> rejectionReasons) {
    }

    private enum NumericClaimType {
        YEARS,
        PERCENT,
        CURRENCY,
        MULTIPLIER,
        PERF_UNIT,
        SCALE_SUFFIX,
        COUNT_ENTITY
    }

    private record NumericClaim(NumericClaimType type, String number, String unitOrContext) {
    }

    public ValidatedPlanResult validateAndFilter(
            ResumeFixerPlan plan,
            String sourceResumeText,
            Set<String> knownMissingSkills) {
        return validateAndFilter(plan, sourceResumeText, null, knownMissingSkills);
    }

    /**
     * Validates a generated plan, strictly rejecting any individual suggestion that fails
     * claim-level numeric grounding, responsibility/ownership grounding, JD-leakage checks,
     * or evidence-grounding checks.
     */
    public ValidatedPlanResult validateAndFilter(
            ResumeFixerPlan plan,
            String sourceResumeText,
            String jobDescription,
            Set<String> knownMissingSkills) {
        if (plan == null) {
            throw grounder.malformed("Resume Fixer output was null.");
        }
        grounder.requireText(plan.optimizationSummary(), "resumeFixer.optimizationSummary");
        grounder.requireNonNullList(plan.suggestions(), "resumeFixer.suggestions");
        if (plan.suggestions().isEmpty()) {
            throw grounder.malformed("Resume Fixer returned no suggestions.");
        }

        List<GeneratedSuggestion> accepted = new ArrayList<>();
        List<String> rejectionReasons = new ArrayList<>();
        Set<String> normalizedMissingSkills = normalizeMissingSkills(knownMissingSkills);
        Set<String> jdOnlyPhrases = extractJdOnlyPhrases(jobDescription, sourceResumeText);

        for (int i = 0; i < plan.suggestions().size(); i++) {
            GeneratedSuggestion suggestion = plan.suggestions().get(i);
            try {
                GeneratedSuggestion normalized = validateSuggestionInternal(
                        suggestion, sourceResumeText, normalizedMissingSkills, jdOnlyPhrases);
                accepted.add(normalized);
            } catch (AiException ex) {
                rejectionReasons.add("suggestion[" + i + "]: " + ex.getMessage());
                log.warn("Rejected Resume Fixer suggestion index={} section={} reason={}",
                        i,
                        suggestion != null ? suggestion.sectionId() : "null",
                        ex.getMessage());
            }
        }

        if (accepted.isEmpty()) {
            throw grounder.malformed(
                    "All Resume Fixer suggestions were rejected by anti-fabrication and grounding guardrails: "
                            + String.join("; ", rejectionReasons));
        }

        List<MissingSkillGuidance> validMissingGuidance = validateMissingSkillGuidance(plan.missingSkillGuidance());

        ResumeFixerPlan cleaned = new ResumeFixerPlan(
                plan.optimizationSummary().trim(),
                accepted,
                validMissingGuidance);
        return new ValidatedPlanResult(cleaned, rejectionReasons.size(), List.copyOf(rejectionReasons));
    }

    public GeneratedSuggestion validateSuggestion(
            GeneratedSuggestion suggestion,
            String sourceResumeText,
            Set<String> knownMissingSkills) {
        return validateSuggestion(suggestion, sourceResumeText, null, knownMissingSkills);
    }

    /**
     * Strictly validates a single suggestion and throws {@link AiException} on any fabrication,
     * ungrounded numeric claim, ownership/leadership escalation, JD-borrowed responsibility,
     * missing-skill injection, or schema error.
     */
    public GeneratedSuggestion validateSuggestion(
            GeneratedSuggestion suggestion,
            String sourceResumeText,
            String jobDescription,
            Set<String> knownMissingSkills) {
        Set<String> normalizedMissing = normalizeMissingSkills(knownMissingSkills);
        Set<String> jdOnlyPhrases = extractJdOnlyPhrases(jobDescription, sourceResumeText);
        return validateSuggestionInternal(suggestion, sourceResumeText, normalizedMissing, jdOnlyPhrases);
    }

    private GeneratedSuggestion validateSuggestionInternal(
            GeneratedSuggestion suggestion,
            String sourceResumeText,
            Set<String> normalizedMissingSkills,
            Set<String> jdOnlyPhrases) {
        if (suggestion == null) {
            throw grounder.malformed("Suggestion entry must not be null.");
        }
        grounder.requireText(suggestion.sectionId(), "suggestion.sectionId");
        grounder.requireText(suggestion.proposedText(), "suggestion.proposedText");
        grounder.requireText(suggestion.reason(), "suggestion.reason");
        grounder.requireText(suggestion.relatedJobRequirement(), "suggestion.relatedJobRequirement");
        if (suggestion.changeType() == null) {
            throw grounder.malformed("suggestion.changeType is required.");
        }
        grounder.validateScoreRange("suggestion.confidenceScore", suggestion.confidenceScore());

        String normalizedSection = normalizeSectionId(suggestion.sectionId());
        String proposed = suggestion.proposedText().trim();
        String original = suggestion.originalText() == null ? "" : suggestion.originalText().trim();
        String evidence = suggestion.supportingEvidence() == null ? "" : suggestion.supportingEvidence().trim();
        String reason = suggestion.reason().trim();

        boolean isMissingSkillRec = suggestion.changeType() == FixerChangeType.MISSING_SKILL_RECOMMENDATION;
        boolean safeAuto = suggestion.safeToAutoApply();
        boolean needsConfirm = suggestion.requiresCandidateConfirmation();

        if (isMissingSkillRec) {
            if (safeAuto) {
                throw grounder.malformed(
                        "MISSING_SKILL_RECOMMENDATION cannot be marked safeToAutoApply=true.");
            }
            needsConfirm = true;
            if (StringUtils.hasText(original)) {
                grounder.assertExcerptGrounded("suggestion.originalText", original, sourceResumeText);
            }
            if (StringUtils.hasText(evidence)) {
                grounder.assertExcerptGrounded("suggestion.supportingEvidence", evidence, sourceResumeText);
            }
        } else {
            // 1. Verbatim grounding of originalText and supportingEvidence
            grounder.requireText(original, "suggestion.originalText");
            grounder.requireText(evidence, "suggestion.supportingEvidence");
            grounder.assertExcerptGrounded("suggestion.originalText", original, sourceResumeText);
            grounder.assertExcerptGrounded("suggestion.supportingEvidence", evidence, sourceResumeText);

            // 2. Claim-level numeric grounding scoped strictly to originalText + supportingEvidence
            //    so metrics from unrelated resume sections cannot be transplanted onto another bullet.
            String localEvidenceScope = original + "\n" + evidence;
            assertNumericClaimsGrounded(proposed, localEvidenceScope);

            // 3. Reject fabricated skills, technologies, or credentials not in original resume
            assertNoFabricatedSkillsOrCredentials(proposed, sourceResumeText, normalizedMissingSkills);

            // 4. Reject ownership/leadership escalation (e.g. "Contributed to" -> "Architected and led")
            assertNoOwnershipOrLeadershipEscalation(original, proposed, sourceResumeText);

            // 5. Reject ungrounded responsibilities, achievements, and JD-only borrowed phrases
            assertNoUnsupportedResponsibilitiesOrJdLeakage(proposed, sourceResumeText, jdOnlyPhrases);

            // 6. Ambiguity detection: require candidate confirmation rather than presenting as verified
            boolean ambiguousEvidence = !isExactNormalizedSubstring(evidence, sourceResumeText)
                    || hasSubstantialNovelReframing(original, proposed, sourceResumeText)
                    || suggestion.confidenceScore() < 80
                    || PLACEHOLDER_PATTERN.matcher(proposed).find();

            if (ambiguousEvidence) {
                safeAuto = false;
                needsConfirm = true;
                if (!reason.contains("Candidate confirmation required")) {
                    reason = reason + " " + CONFIRMATION_NOTE;
                }
            }

            if (safeAuto && needsConfirm) {
                safeAuto = false;
            }
        }

        return new GeneratedSuggestion(
                normalizedSection,
                original,
                proposed,
                reason,
                suggestion.relatedJobRequirement().trim(),
                evidence,
                suggestion.changeType(),
                suggestion.confidenceScore(),
                safeAuto,
                needsConfirm);
    }

    private void assertNumericClaimsGrounded(String proposedText, String sourceResumeText) {
        Set<NumericClaim> sourceClaims = extractNumericClaims(sourceResumeText);
        Set<NumericClaim> proposedClaims = extractNumericClaims(proposedText);

        for (NumericClaim claim : proposedClaims) {
            if (!isClaimSupported(claim, sourceClaims)) {
                throw grounder.malformed(
                        "Proposed text introduces an ungrounded numeric metric or claim ("
                                + claim.type().name().toLowerCase(Locale.ROOT)
                                + ": " + claim.number()
                                + (claim.unitOrContext().isEmpty() ? "" : " " + claim.unitOrContext())
                                + ") not evidenced in the original resume.");
            }
        }
    }

    private boolean isClaimSupported(NumericClaim claim, Set<NumericClaim> sourceClaims) {
        if (sourceClaims.contains(claim)) {
            return true;
        }
        // Allow singular/plural or scale equivalence only within the exact same claim type
        for (NumericClaim src : sourceClaims) {
            if (src.type() == claim.type() && src.number().equals(claim.number())) {
                if (src.unitOrContext().equals(claim.unitOrContext())) {
                    return true;
                }
            }
        }
        return false;
    }

    private Set<NumericClaim> extractNumericClaims(String text) {
        Set<NumericClaim> claims = new LinkedHashSet<>();
        if (!StringUtils.hasText(text)) {
            return claims;
        }

        // Detect spelled-out multipliers ("doubled", "tripled", "halved", "tenfold", etc.)
        Matcher spelledMultMatcher = SPELLED_MULTIPLIER_PATTERN.matcher(text);
        while (spelledMultMatcher.find()) {
            String word = spelledMultMatcher.group(1).toLowerCase(Locale.ROOT);
            switch (word) {
                case "doubled", "twofold" -> claims.add(new NumericClaim(NumericClaimType.MULTIPLIER, "2", "x"));
                case "tripled", "threefold" -> claims.add(new NumericClaim(NumericClaimType.MULTIPLIER, "3", "x"));
                case "quadrupled", "fourfold" -> claims.add(new NumericClaim(NumericClaimType.MULTIPLIER, "4", "x"));
                case "fivefold" -> claims.add(new NumericClaim(NumericClaimType.MULTIPLIER, "5", "x"));
                case "tenfold" -> claims.add(new NumericClaim(NumericClaimType.MULTIPLIER, "10", "x"));
                case "halved" -> claims.add(new NumericClaim(NumericClaimType.PERCENT, "50", "%"));
                default -> { }
            }
        }

        // Convert spelled-out cardinal numbers ("five years", "four engineers", "ten percent")
        // into digits on a working copy so legitimate digit<->word paraphrasing matches while
        // fabricated spelled-out claims are caught by the same typed extractors.
        String normalizedText = convertSpelledNumbersToDigits(text);

        // 1. Years of experience (e.g. "5+ years", "five years", "4 yrs")
        Matcher yearsMatcher = YEARS_CLAIM_PATTERN.matcher(normalizedText);
        while (yearsMatcher.find()) {
            claims.add(new NumericClaim(
                    NumericClaimType.YEARS, normalizeNumber(yearsMatcher.group(1)), "years"));
        }

        // 2. Percentages (e.g. "45%", "99.9 percent", "twenty percent")
        Matcher pctMatcher = PERCENT_CLAIM_PATTERN.matcher(normalizedText);
        while (pctMatcher.find()) {
            claims.add(new NumericClaim(
                    NumericClaimType.PERCENT, normalizeNumber(pctMatcher.group(1)), "%"));
        }

        // 3. Currency (e.g. "$1.5M", "$500k", "USD 200,000")
        Matcher curMatcher = CURRENCY_CLAIM_PATTERN.matcher(normalizedText);
        while (curMatcher.find()) {
            String scale = canonicalScale(curMatcher.group(2));
            claims.add(new NumericClaim(
                    NumericClaimType.CURRENCY, normalizeNumber(curMatcher.group(1)), scale));
        }

        // 4. Multipliers (e.g. "3x", "10x")
        Matcher multMatcher = MULTIPLIER_CLAIM_PATTERN.matcher(normalizedText);
        while (multMatcher.find()) {
            claims.add(new NumericClaim(
                    NumericClaimType.MULTIPLIER, normalizeNumber(multMatcher.group(1)), "x"));
        }

        // 5. Performance / latency / throughput / storage units (e.g. "20ms", "500 rps", "10GB")
        Matcher perfMatcher = PERF_UNIT_CLAIM_PATTERN.matcher(normalizedText);
        while (perfMatcher.find()) {
            claims.add(new NumericClaim(
                    NumericClaimType.PERF_UNIT,
                    normalizeNumber(perfMatcher.group(1)),
                    canonicalPerfUnit(perfMatcher.group(2))));
        }

        // 6. Scale suffix counts (e.g. "200k", "2M", "500 thousand")
        Matcher scaleMatcher = SCALE_SUFFIX_CLAIM_PATTERN.matcher(normalizedText);
        while (scaleMatcher.find()) {
            int start = scaleMatcher.start();
            if (start > 0 && isCurrencyChar(normalizedText.charAt(start - 1))) {
                continue;
            }
            claims.add(new NumericClaim(
                    NumericClaimType.SCALE_SUFFIX,
                    normalizeNumber(scaleMatcher.group(1)),
                    canonicalScale(scaleMatcher.group(2))));
        }

        // 7. Count + domain entity (e.g. "3 junior engineers", "four engineers", "12 microservices")
        Matcher entityMatcher = COUNT_ENTITY_CLAIM_PATTERN.matcher(normalizedText);
        while (entityMatcher.find()) {
            String num = normalizeNumber(entityMatcher.group(1));
            if (num.matches("(19|20)\\d{2}")) {
                continue;
            }
            claims.add(new NumericClaim(
                    NumericClaimType.COUNT_ENTITY,
                    num,
                    canonicalEntityNoun(entityMatcher.group(2))));
        }

        return claims;
    }

    private String convertSpelledNumbersToDigits(String text) {
        Matcher matcher = SPELLED_NUMBER_WORD_PATTERN.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (matcher.find()) {
            String word = matcher.group(1).toLowerCase(Locale.ROOT);
            String replacement = switch (word) {
                case "one" -> "1";
                case "two" -> "2";
                case "three" -> "3";
                case "four" -> "4";
                case "five" -> "5";
                case "six" -> "6";
                case "seven" -> "7";
                case "eight" -> "8";
                case "nine" -> "9";
                case "ten" -> "10";
                case "eleven" -> "11";
                case "twelve", "dozen" -> "12";
                case "fifteen" -> "15";
                case "twenty" -> "20";
                case "thirty" -> "30";
                case "forty" -> "40";
                case "fifty" -> "50";
                case "hundred" -> "100";
                case "thousand" -> "1000";
                case "million" -> "1000000";
                case "billion" -> "1000000000";
                default -> matcher.group(1);
            };
            matcher.appendReplacement(sb, replacement);
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private void assertNoFabricatedSkillsOrCredentials(
            String proposedText,
            String sourceResumeText,
            Set<String> knownMissingSkills) {
        String lowerSource = sourceResumeText == null ? "" : sourceResumeText.toLowerCase(Locale.ROOT);
        String lowerProposed = proposedText.toLowerCase(Locale.ROOT);

        Set<String> checkedTerms = new LinkedHashSet<>(GUARDED_SKILLS_AND_CREDENTIALS);
        if (knownMissingSkills != null) {
            checkedTerms.addAll(knownMissingSkills);
        }

        for (String term : checkedTerms) {
            if (term == null || term.length() < 2) {
                continue;
            }
            String lowerTerm = term.toLowerCase(Locale.ROOT).trim();
            if (lowerTerm.isEmpty()) {
                continue;
            }
            if (containsWholeTerm(lowerProposed, lowerTerm) && !containsWholeTerm(lowerSource, lowerTerm)) {
                throw grounder.malformed(
                        "Proposed text introduces an ungrounded skill or credential ('" + lowerTerm
                                + "') not evidenced in the original resume.");
            }
        }
    }

    private void assertNoOwnershipOrLeadershipEscalation(
            String originalText, String proposedText, String sourceResumeText) {
        String lowerOriginal = originalText.toLowerCase(Locale.ROOT);
        String lowerProposed = proposedText.toLowerCase(Locale.ROOT);
        String lowerSource = sourceResumeText == null ? "" : sourceResumeText.toLowerCase(Locale.ROOT);

        // Rule A: Modest/collaborative bullet escalated to high-authority ownership/architecture/leadership
        boolean originalIsModest = MODEST_CONTRIBUTION_PHRASES.stream()
                .anyMatch(phrase -> containsWholeTerm(lowerOriginal, phrase));
        if (originalIsModest) {
            for (String escalated : HIGH_AUTHORITY_ESCALATION_TERMS) {
                if (containsWholeTerm(lowerProposed, escalated)
                        && !containsWholeTerm(lowerOriginal, escalated)) {
                    throw grounder.malformed(
                            "Proposed text exaggerates ownership or leadership ('" + escalated
                                    + "') beyond the original resume statement.");
                }
            }
        }

        // Rule B: Introducing strong leadership / sole-ownership phrases unsupported anywhere in the resume
        for (String leadershipTerm : LEADERSHIP_OWNERSHIP_TERMS) {
            if (containsWholeTerm(lowerProposed, leadershipTerm)
                    && !containsWholeTerm(lowerSource, leadershipTerm)) {
                throw grounder.malformed(
                        "Proposed text introduces an unsupported ownership or leadership claim ('"
                                + leadershipTerm + "') not evidenced in the original resume.");
            }
        }
    }

    private void assertNoUnsupportedResponsibilitiesOrJdLeakage(
            String proposedText, String sourceResumeText, Set<String> jdOnlyPhrases) {
        String lowerSource = sourceResumeText == null ? "" : sourceResumeText.toLowerCase(Locale.ROOT);
        String lowerProposed = proposedText.toLowerCase(Locale.ROOT);

        // 1. Curated high-signal responsibilities, SRE/incident claims, scale & business impact phrases
        for (String phrase : GUARDED_RESPONSIBILITIES_AND_CLAIMS) {
            if (containsWholeTerm(lowerProposed, phrase) && !containsWholeTerm(lowerSource, phrase)) {
                throw grounder.malformed(
                        "Proposed text introduces an unsupported responsibility or achievement claim ('"
                                + phrase + "') not evidenced in the original resume.");
            }
        }

        // 2. Dynamic JD-only multi-word phrase leakage check
        if (jdOnlyPhrases != null && !jdOnlyPhrases.isEmpty()) {
            String normalizedProposed = normalizeWords(proposedText);
            for (String jdPhrase : jdOnlyPhrases) {
                if (containsWholeTerm(normalizedProposed, jdPhrase)) {
                    throw grounder.malformed(
                            "Proposed text borrows an ungrounded JD responsibility or phrase ('"
                                    + jdPhrase + "') not supported by the original resume.");
                }
            }
        }
    }

    private Set<String> extractJdOnlyPhrases(String jobDescription, String sourceResumeText) {
        if (!StringUtils.hasText(jobDescription)) {
            return Set.of();
        }
        String normalizedResume = normalizeWords(sourceResumeText);
        Set<String> resumeWords = new LinkedHashSet<>(Arrays.asList(normalizedResume.split(" ")));
        Set<String> jdOnly = new LinkedHashSet<>();

        // Split JD on punctuation/newlines so we only build phrases within the same clause
        String[] clauses = jobDescription.toLowerCase(Locale.ROOT).split("[,;:.()\\n\\r/]+");
        for (String clause : clauses) {
            List<String> tokens = Arrays.stream(NON_ALPHANUMERIC.matcher(clause).replaceAll(" ").trim().split("\\s+"))
                    .filter(t -> t.length() >= 3)
                    .toList();
            for (int i = 0; i < tokens.size() - 1; i++) {
                String w1 = tokens.get(i);
                String w2 = tokens.get(i + 1);
                if (STOPWORDS.contains(w1) || STOPWORDS.contains(w2)) {
                    continue;
                }
                String bigram = w1 + " " + w2;
                // Only flag as JD-only if the phrase does NOT appear in the resume AND at least one
                // domain token in the bigram is completely absent from the resume
                if (!containsWholeTerm(normalizedResume, bigram)
                        && (!resumeWords.contains(w1) || !resumeWords.contains(w2))) {
                    jdOnly.add(bigram);
                }
            }
        }
        return jdOnly;
    }

    private boolean hasSubstantialNovelReframing(
            String originalText, String proposedText, String sourceResumeText) {
        Set<String> groundedTokens = extractContentTokens(originalText + " " + sourceResumeText);
        Set<String> proposedTokens = extractContentTokens(proposedText);
        long novelCount = proposedTokens.stream()
                .filter(t -> !groundedTokens.contains(t))
                .count();
        return novelCount >= 4;
    }

    private Set<String> extractContentTokens(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        if (!StringUtils.hasText(text)) {
            return tokens;
        }
        for (String tok : normalizeWords(text).split("\\s+")) {
            if (tok.length() >= 4 && !STOPWORDS.contains(tok) && !tok.matches("\\d+")) {
                tokens.add(tok);
            }
        }
        return tokens;
    }

    private boolean isExactNormalizedSubstring(String excerpt, String sourceResumeText) {
        String normExcerpt = normalizeWords(excerpt);
        String normSource = normalizeWords(sourceResumeText);
        return !normExcerpt.isEmpty() && normSource.contains(normExcerpt);
    }

    private List<MissingSkillGuidance> validateMissingSkillGuidance(List<MissingSkillGuidance> raw) {
        if (raw == null) {
            return List.of();
        }
        List<MissingSkillGuidance> valid = new ArrayList<>();
        for (MissingSkillGuidance item : raw) {
            if (item == null || !StringUtils.hasText(item.skillName())
                    || !StringUtils.hasText(item.recommendation())) {
                continue;
            }
            String note = StringUtils.hasText(item.candidateActionNote())
                    ? item.candidateActionNote().trim()
                    : "Only add this skill if you genuinely possess hands-on experience; otherwise consider learning it or building a project first.";
            valid.add(new MissingSkillGuidance(
                    item.skillName().trim(),
                    StringUtils.hasText(item.relatedJobRequirement())
                            ? item.relatedJobRequirement().trim()
                            : "Job description requirement",
                    item.recommendation().trim(),
                    note));
        }
        return List.copyOf(valid);
    }

    private Set<String> normalizeMissingSkills(Set<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Set.of();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String skill : raw) {
            if (StringUtils.hasText(skill)) {
                String trimmed = skill.trim().toLowerCase(Locale.ROOT);
                if (trimmed.length() >= 2) {
                    result.add(trimmed);
                }
            }
        }
        return result;
    }

    private boolean containsWholeTerm(String haystack, String term) {
        if (!StringUtils.hasText(haystack) || !StringUtils.hasText(term)) {
            return false;
        }
        Pattern pattern = Pattern.compile(
                "(?<![a-z0-9])" + Pattern.quote(term) + "(?![a-z0-9])",
                Pattern.CASE_INSENSITIVE);
        return pattern.matcher(haystack).find();
    }

    private String normalizeSectionId(String raw) {
        String upper = raw.trim().toUpperCase(Locale.ROOT).replace(' ', '_');
        return switch (upper) {
            case "PROFESSIONAL_SUMMARY", "PROFILE", "OBJECTIVE" -> "SUMMARY";
            case "WORK_EXPERIENCE", "EMPLOYMENT", "PROFESSIONAL_EXPERIENCE" -> "EXPERIENCE";
            case "TECHNICAL_SKILLS", "CORE_SKILLS" -> "SKILLS";
            case "PROJECT", "KEY_PROJECTS" -> "PROJECTS";
            default -> upper;
        };
    }

    private String normalizeWords(String text) {
        if (!StringUtils.hasText(text)) {
            return "";
        }
        return NON_ALPHANUMERIC.matcher(text.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }

    private String normalizeNumber(String raw) {
        if (raw == null) {
            return "";
        }
        String cleaned = raw.replace(",", "").trim();
        if (cleaned.contains(".")) {
            cleaned = cleaned.replaceAll("0+$", "").replaceAll("\\.$", "");
        }
        return cleaned;
    }

    private String canonicalScale(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        return switch (raw.toLowerCase(Locale.ROOT).trim()) {
            case "k", "thousand" -> "k";
            case "m", "million" -> "m";
            case "b", "billion" -> "b";
            default -> raw.toLowerCase(Locale.ROOT).trim();
        };
    }

    private String canonicalPerfUnit(String raw) {
        return switch (raw.toLowerCase(Locale.ROOT).trim()) {
            case "ms", "millisecond", "milliseconds" -> "ms";
            case "sec", "second", "seconds" -> "s";
            case "min", "mins", "minute", "minutes" -> "min";
            case "hr", "hrs", "hour", "hours" -> "hr";
            default -> raw.toLowerCase(Locale.ROOT).trim();
        };
    }

    private String canonicalEntityNoun(String raw) {
        String lower = raw.toLowerCase(Locale.ROOT).trim();
        if (lower.endsWith("s") && lower.length() > 3) {
            return lower.substring(0, lower.length() - 1);
        }
        return lower;
    }

    private boolean isCurrencyChar(char c) {
        return c == '$' || c == '€' || c == '£' || c == '₹';
    }
}
