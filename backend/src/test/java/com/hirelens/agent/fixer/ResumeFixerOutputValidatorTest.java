package com.hirelens.agent.fixer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hirelens.agent.core.ResumeEvidenceGrounder;
import com.hirelens.agent.fixer.ResumeFixerOutputValidator.ValidatedPlanResult;
import com.hirelens.agent.fixer.ResumeFixerPlan.GeneratedSuggestion;
import com.hirelens.agent.fixer.ResumeFixerPlan.MissingSkillGuidance;
import com.hirelens.ai.AiException;
import com.hirelens.ai.AiException.AiFailureReason;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ResumeFixerOutputValidatorTest {

    private static final String SOURCE_RESUME = """
            Alex Mercer
            alex.mercer@example.com | 555-450-2834
            SUMMARY
            Backend software engineer focused on resilient Java services, API design, and document pipelines.
            EXPERIENCE
            Senior Software Engineer, Acme Corp (2021 - Present)
            - Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB serving 200k daily requests with 99.9% uptime.
            - Contributed to internal batch processing services for invoice ingestion.
            - Authored technical design documents and operational runbooks for production incidents.
            - Collaborated with product and infrastructure teams to improve reliability and observability.
            - Mentored 3 junior engineers through code reviews.
            SKILLS
            Java 21, Spring Boot, MongoDB, PostgreSQL, Docker, JUnit 5
            """;

    private static final String SAMPLE_JD = """
            NimbusPay Core Ledger Team is hiring a Senior Java Backend Engineer.
            Responsibilities:
            - Own data modeling, indexing, and query optimization across MongoDB and PostgreSQL.
            - Drive reliability, observability (OpenTelemetry, Prometheus, structured logging), and CI/CD quality gates.
            - Mentor mid-level engineers through design reviews, code reviews, and production incident postmortems.
            - Deliver compliant financial workflows and treasury ledger reconciliation.
            Required Qualifications:
            - 4+ years of production backend engineering experience with Java (17/21) and Spring Boot.
            Preferred Qualifications:
            - Experience with Apache Kafka and Kubernetes.
            """;

    private ResumeFixerOutputValidator validator;

    @BeforeEach
    void setUp() {
        validator = new ResumeFixerOutputValidator(new ResumeEvidenceGrounder());
    }

    @Test
    void acceptsValidMetricsExplicitlySupportedByOriginalResume() {
        GeneratedSuggestion valid = new GeneratedSuggestion(
                "EXPERIENCE",
                "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB serving 200k daily requests with 99.9% uptime.",
                "Designed distributed REST APIs in Java 21, Spring Boot, and MongoDB handling 200k daily requests at 99.9% uptime.",
                "Improves phrasing while preserving verified traffic and uptime metrics.",
                "Java 21 and Spring Boot microservices",
                "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB serving 200k daily requests with 99.9% uptime.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                91,
                true,
                false);

        GeneratedSuggestion validated = validator.validateSuggestion(
                valid, SOURCE_RESUME, SAMPLE_JD, Set.of("Apache Kafka", "Kubernetes"));

        assertThat(validated.sectionId()).isEqualTo("EXPERIENCE");
        assertThat(validated.safeToAutoApply()).isTrue();
        assertThat(validated.requiresCandidateConfirmation()).isFalse();
    }

    @Test
    void acceptsSafeGrammarClarityAndFormattingImprovementsPreservingMeaning() {
        GeneratedSuggestion grammarPolish = new GeneratedSuggestion(
                "SKILLS",
                "Java 21, Spring Boot, MongoDB, PostgreSQL, Docker, JUnit 5",
                "Backend: Java 21, Spring Boot, JUnit 5 | Data & DevOps: MongoDB, PostgreSQL, Docker",
                "Groups existing skills cleanly by category without adding unmentioned tools.",
                "Java 21, Spring Boot, Docker, JUnit",
                "Java 21, Spring Boot, MongoDB, PostgreSQL, Docker, JUnit 5",
                FixerChangeType.SKILLS_ORGANIZATION,
                94,
                true,
                false);

        GeneratedSuggestion validated = validator.validateSuggestion(
                grammarPolish, SOURCE_RESUME, SAMPLE_JD, Set.of("Apache Kafka"));

        assertThat(validated.safeToAutoApply()).isTrue();
        assertThat(validated.requiresCandidateConfirmation()).isFalse();
    }

    @Test
    void rejectsYearsOfExperienceClaimWhenOnlyJUnit5OrPhoneNumberContainsDigit5() {
        GeneratedSuggestion fakeYears = new GeneratedSuggestion(
                "SUMMARY",
                "Backend software engineer focused on resilient Java services, API design, and document pipelines.",
                "Backend software engineer with 5+ years of experience focused on resilient Java services and API design.",
                "Adds years of experience to summary.",
                "4+ years of production backend engineering experience",
                "Backend software engineer focused on resilient Java services, API design, and document pipelines.",
                FixerChangeType.SUMMARY_IMPROVEMENT,
                90,
                true,
                false);

        assertThatThrownBy(() -> validator.validateSuggestion(fakeYears, SOURCE_RESUME, SAMPLE_JD, Set.of()))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("ungrounded numeric metric")
                .hasMessageContaining("years");
    }

    @Test
    void rejectsPercentageImprovementWhenNumberAppearsOnlyInUnrelatedPhoneNumberOrDate() {
        // SOURCE_RESUME phone contains '45' in '555-450-2834' and year '2021'
        GeneratedSuggestion fakePercent = new GeneratedSuggestion(
                "EXPERIENCE",
                "Mentored 3 junior engineers through code reviews.",
                "Mentored 3 junior engineers through code reviews, achieving 45% improvement in delivery quality.",
                "Quantifies mentorship impact.",
                "Drive engineering quality",
                "Mentored 3 junior engineers through code reviews.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                88,
                true,
                false);

        assertThatThrownBy(() -> validator.validateSuggestion(fakePercent, SOURCE_RESUME, SAMPLE_JD, Set.of()))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("ungrounded numeric metric")
                .hasMessageContaining("percent");
    }

    @Test
    void rejectsJdOnlyResponsibilitiesInsertedIntoResumeBullets() {
        // Case A: 'production incident postmortems' borrowed from JD
        GeneratedSuggestion postmortems = new GeneratedSuggestion(
                "EXPERIENCE",
                "Authored technical design documents and operational runbooks for production incidents.",
                "Authored technical design documents, operational runbooks, and participated in production incident postmortems.",
                "Mentions postmortems from JD.",
                "production incident postmortems",
                "Authored technical design documents and operational runbooks for production incidents.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                85,
                true,
                false);

        assertThatThrownBy(() -> validator.validateSuggestion(postmortems, SOURCE_RESUME, SAMPLE_JD, Set.of()))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("unsupported responsibility");

        // Case B: 'structured logging' & 'telemetry' borrowed from JD
        GeneratedSuggestion logging = new GeneratedSuggestion(
                "EXPERIENCE",
                "Collaborated with product and infrastructure teams to improve reliability and observability.",
                "Collaborated with product and infrastructure teams to improve reliability using structured logging and telemetry.",
                "Aligns with observability JD bullet.",
                "structured logging",
                "Collaborated with product and infrastructure teams to improve reliability and observability.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                85,
                true,
                false);

        assertThatThrownBy(() -> validator.validateSuggestion(logging, SOURCE_RESUME, SAMPLE_JD, Set.of()))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("unsupported responsibility");

        // Case C: Dynamic JD-only domain phrase ('treasury ledger reconciliation') not in curated list
        GeneratedSuggestion dynamicJdLeak = new GeneratedSuggestion(
                "EXPERIENCE",
                "Contributed to internal batch processing services for invoice ingestion.",
                "Contributed to internal batch processing services supporting treasury ledger reconciliation.",
                "Matches JD domain wording.",
                "treasury ledger reconciliation",
                "Contributed to internal batch processing services for invoice ingestion.",
                FixerChangeType.KEYWORD_ALIGNMENT,
                82,
                true,
                false);

        assertThatThrownBy(() -> validator.validateSuggestion(dynamicJdLeak, SOURCE_RESUME, SAMPLE_JD, Set.of()))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("borrows an ungrounded JD responsibility");
    }

    @Test
    void rejectsContributedToEscalatedIntoArchitectedAndLed() {
        GeneratedSuggestion escalated = new GeneratedSuggestion(
                "EXPERIENCE",
                "Contributed to internal batch processing services for invoice ingestion.",
                "Architected and led internal batch processing services for invoice ingestion.",
                "Strengthens ownership wording.",
                "Senior backend ownership",
                "Contributed to internal batch processing services for invoice ingestion.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                88,
                true,
                false);

        assertThatThrownBy(() -> validator.validateSuggestion(escalated, SOURCE_RESUME, SAMPLE_JD, Set.of()))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("exaggerates ownership or leadership");
    }

    @Test
    void rejectsUnsupportedOwnershipAndLeadershipClaims() {
        GeneratedSuggestion unsupportedLeadership = new GeneratedSuggestion(
                "EXPERIENCE",
                "Authored technical design documents and operational runbooks for production incidents.",
                "Spearheaded cross-functional reliability program and owned end-to-end technical design documents.",
                "Signals leadership.",
                "Technical leadership",
                "Authored technical design documents and operational runbooks for production incidents.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                85,
                true,
                false);

        assertThatThrownBy(() -> validator.validateSuggestion(
                unsupportedLeadership, SOURCE_RESUME, SAMPLE_JD, Set.of()))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("unsupported ownership or leadership");
    }

    @Test
    void flagsAmbiguousEvidenceAsRequiringCandidateConfirmationInsteadOfAutoApply() {
        // Synthesized multi-line evidence (not a verbatim contiguous substring) -> must require confirmation!
        GeneratedSuggestion ambiguous = new GeneratedSuggestion(
                "SUMMARY",
                "Backend software engineer focused on resilient Java services, API design, and document pipelines.",
                "Senior Java 21 & Spring Boot backend engineer focused on resilient API design and document pipelines.",
                "Surfaces primary stack from experience into summary.",
                "Java 21 and Spring Boot",
                "Senior Software Engineer, Acme Corp; Java 21, Spring Boot; document pipelines",
                FixerChangeType.SUMMARY_IMPROVEMENT,
                88,
                true,
                false);

        GeneratedSuggestion validated = validator.validateSuggestion(
                ambiguous, SOURCE_RESUME, SAMPLE_JD, Set.of());

        assertThat(validated.safeToAutoApply()).isFalse();
        assertThat(validated.requiresCandidateConfirmation()).isTrue();
        assertThat(validated.reason()).contains("Candidate confirmation required");
    }

    @Test
    void rejectsSuggestionWithUngroundedOriginalTextOrSupportingEvidence() {
        GeneratedSuggestion ungrounded = new GeneratedSuggestion(
                "EXPERIENCE",
                "Led global fintech clearinghouse migration across 14 regions.",
                "Spearheaded global fintech clearinghouse migration across regions.",
                "Improves wording.",
                "Fintech domain experience",
                "Led global fintech clearinghouse migration across 14 regions.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                80,
                true,
                false);

        assertThatThrownBy(() -> validator.validateSuggestion(ungrounded, SOURCE_RESUME, SAMPLE_JD, Set.of()))
                .isInstanceOf(AiException.class)
                .extracting("failureReason")
                .isEqualTo(AiFailureReason.MALFORMED_OUTPUT);
    }

    @Test
    void rejectsConvertingMissingSkillIntoClaimedCandidateSkill() {
        GeneratedSuggestion fabricatedSkill = new GeneratedSuggestion(
                "SKILLS",
                "Java 21, Spring Boot, MongoDB, PostgreSQL, Docker, JUnit 5",
                "Java 21, Spring Boot, Apache Kafka, Kubernetes, MongoDB, PostgreSQL, Docker, JUnit 5",
                "Aligns skills section with JD keywords.",
                "Experience with Apache Kafka and Kubernetes",
                "Java 21, Spring Boot, MongoDB, PostgreSQL, Docker, JUnit 5",
                FixerChangeType.KEYWORD_ALIGNMENT,
                85,
                true,
                false);

        assertThatThrownBy(() -> validator.validateSuggestion(
                fabricatedSkill, SOURCE_RESUME, SAMPLE_JD, Set.of("Apache Kafka", "Kubernetes")))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("ungrounded skill or credential");
    }

    @Test
    void rejectsMissingSkillRecommendationMarkedSafeToAutoApply() {
        GeneratedSuggestion unsafeMissingRec = new GeneratedSuggestion(
                "SKILLS",
                "",
                "Consider adding Apache Kafka if you have hands-on experience with event streaming.",
                "Kafka is listed as a preferred JD requirement.",
                "Apache Kafka",
                "",
                FixerChangeType.MISSING_SKILL_RECOMMENDATION,
                75,
                true,
                false);

        assertThatThrownBy(() -> validator.validateSuggestion(
                unsafeMissingRec, SOURCE_RESUME, SAMPLE_JD, Set.of("Kafka")))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("safeToAutoApply=true");
    }

    @Test
    void filtersOutFabricatedSuggestionsWhilePreservingGroundedOnesAndMissingSkillGuidance() {
        GeneratedSuggestion good = new GeneratedSuggestion(
                "SUMMARY",
                "Backend software engineer focused on resilient Java services, API design, and document pipelines.",
                "Backend Software Engineer focused on resilient Java services, API design, and document pipelines.",
                "Sharpens capitalization in summary.",
                "Backend engineering alignment",
                "Backend software engineer focused on resilient Java services, API design, and document pipelines.",
                FixerChangeType.CLARITY_GRAMMAR_READABILITY,
                92,
                true,
                false);

        GeneratedSuggestion fabricated = new GeneratedSuggestion(
                "EXPERIENCE",
                "Mentored 3 junior engineers through code reviews.",
                "Mentored 3 junior engineers and saved $1.5M using Terraform and AWS Certified tooling.",
                "Adds financial metrics.",
                "Cloud leadership",
                "Mentored 3 junior engineers through code reviews.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                80,
                true,
                false);

        MissingSkillGuidance guidance = new MissingSkillGuidance(
                "Apache Kafka",
                "Preferred: event-driven architectures",
                "If you have hands-on Kafka experience, add a grounded bullet; otherwise build a small streaming project.",
                "Only add if you genuinely possess this skill.");

        ResumeFixerPlan plan = new ResumeFixerPlan(
                "Tightened summary and flagged missing preferred skills.",
                List.of(good, fabricated),
                List.of(guidance));

        ValidatedPlanResult result = validator.validateAndFilter(
                plan, SOURCE_RESUME, SAMPLE_JD, Set.of("Apache Kafka"));

        assertThat(result.rejectedSuggestionCount()).isEqualTo(1);
        assertThat(result.plan().suggestions()).hasSize(1);
        assertThat(result.plan().suggestions().getFirst().sectionId()).isEqualTo("SUMMARY");
        assertThat(result.plan().missingSkillGuidance()).hasSize(1);
        assertThat(result.plan().missingSkillGuidance().getFirst().skillName()).isEqualTo("Apache Kafka");
    }

    @Test
    void throwsWhenAllSuggestionsAreFabricated() {
        GeneratedSuggestion bad = new GeneratedSuggestion(
                "EXPERIENCE",
                "Mentored 3 junior engineers through code reviews.",
                "Mentored 3 junior engineers and boosted velocity by 90% with Rust.",
                "Adds impact.",
                "Velocity",
                "Mentored 3 junior engineers through code reviews.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                70,
                true,
                false);

        ResumeFixerPlan plan = new ResumeFixerPlan("Summary", List.of(bad), List.of());

        assertThatThrownBy(() -> validator.validateAndFilter(plan, SOURCE_RESUME, SAMPLE_JD, Set.of("Rust")))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("All Resume Fixer suggestions were rejected");
    }

    @Test
    void scopesNumericGroundingToSuggestionEvidenceAndRejectsCrossBulletMetricTransplant() {
        // SOURCE_RESUME contains '99.9% uptime' on Bullet 1, NOT on the batch processing bullet.
        GeneratedSuggestion transplanted = new GeneratedSuggestion(
                "EXPERIENCE",
                "Contributed to internal batch processing services for invoice ingestion.",
                "Contributed to internal batch processing services achieving 99.9% uptime.",
                "Adds uptime metric from unrelated bullet.",
                "Reliability",
                "Contributed to internal batch processing services for invoice ingestion.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                88,
                true,
                false);

        assertThatThrownBy(() -> validator.validateSuggestion(transplanted, SOURCE_RESUME, SAMPLE_JD, Set.of()))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("ungrounded numeric metric");
    }

    @Test
    void rejectsSpelledOutNumericFabricationsAndUnsupportedMainstreamSkillsWhilePreservingLegitimateParaphrase() {
        // 1. Fabricated spelled-out years & multiplier
        GeneratedSuggestion spelledYears = new GeneratedSuggestion(
                "SUMMARY",
                "Backend software engineer focused on resilient Java services, API design, and document pipelines.",
                "Backend software engineer with five years of experience focused on resilient Java services.",
                "Adds spelled-out years.",
                "Experience",
                "Backend software engineer focused on resilient Java services, API design, and document pipelines.",
                FixerChangeType.SUMMARY_IMPROVEMENT,
                85,
                true,
                false);
        assertThatThrownBy(() -> validator.validateSuggestion(spelledYears, SOURCE_RESUME, SAMPLE_JD, Set.of()))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("ungrounded numeric metric");

        GeneratedSuggestion tripled = new GeneratedSuggestion(
                "EXPERIENCE",
                "Contributed to internal batch processing services for invoice ingestion.",
                "Contributed to internal batch processing services and tripled invoice throughput.",
                "Adds spelled-out multiplier.",
                "Throughput",
                "Contributed to internal batch processing services for invoice ingestion.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                85,
                true,
                false);
        assertThatThrownBy(() -> validator.validateSuggestion(tripled, SOURCE_RESUME, SAMPLE_JD, Set.of()))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("ungrounded numeric metric");

        // 2. Unsupported mainstream skill ('AWS' / 'Redis') rejected even when knownMissingSkills is empty
        GeneratedSuggestion ungroundedAws = new GeneratedSuggestion(
                "EXPERIENCE",
                "Authored technical design documents and operational runbooks for production incidents.",
                "Authored technical design documents and operational runbooks for AWS and Redis production incidents.",
                "Adds unmentioned cloud/cache tools.",
                "Cloud",
                "Authored technical design documents and operational runbooks for production incidents.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                85,
                true,
                false);
        assertThatThrownBy(() -> validator.validateSuggestion(ungroundedAws, SOURCE_RESUME, SAMPLE_JD, Set.of()))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("ungrounded skill");

        // 3. Legitimate digit-to-word paraphrase grounded in the same bullet is preserved
        GeneratedSuggestion validParaphrase = new GeneratedSuggestion(
                "EXPERIENCE",
                "Mentored 3 junior engineers through code reviews.",
                "Mentored three junior engineers via technical code reviews.",
                "Preserves verified count while polishing phrasing.",
                "Mentorship",
                "Mentored 3 junior engineers through code reviews.",
                FixerChangeType.EXPERIENCE_BULLET_REWRITE,
                92,
                true,
                false);
        GeneratedSuggestion accepted = validator.validateSuggestion(
                validParaphrase, SOURCE_RESUME, SAMPLE_JD, Set.of());
        assertThat(accepted.proposedText()).contains("three junior engineers");
    }
}
