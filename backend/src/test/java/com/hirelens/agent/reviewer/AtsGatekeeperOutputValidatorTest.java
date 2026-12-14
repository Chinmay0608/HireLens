package com.hirelens.agent.reviewer;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hirelens.agent.reviewer.AtsGatekeeperReport.AlignmentLevel;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.ConfidenceLevel;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.EducationAlignment;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.EvidenceReference;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.ExperienceAlignment;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.FitVerdict;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.KeywordAnalysis;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.MatchStatus;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.OverallAssessment;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.RequirementType;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.ScreeningRisk;
import com.hirelens.agent.reviewer.AtsGatekeeperReport.SkillFinding;
import com.hirelens.ai.AiException;
import com.hirelens.ai.AiException.AiFailureReason;
import java.util.List;
import org.junit.jupiter.api.Test;

class AtsGatekeeperOutputValidatorTest {

    private static final String SAMPLE_RESUME = """
            Alex Mercer
            Senior Software Engineer - Example Systems (2022 - Present)
            - Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB serving high throughput.
            - Automated CI/CD test pipelines with JUnit, Maven, and Docker.
            Education
            Bachelor of Science in Computer Science - Example State University
            """;

    private final AtsGatekeeperOutputValidator validator = new AtsGatekeeperOutputValidator();

    @Test
    void acceptsValidGroundedReport() {
        AtsGatekeeperReport report = validReport(List.of(
                new SkillFinding(
                        "Java 21 & Spring Boot",
                        RequirementType.REQUIRED,
                        MatchStatus.MATCHED,
                        "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB",
                        "Directly demonstrates production Java 21 and Spring Boot API engineering.",
                        ConfidenceLevel.HIGH)));

        assertThatCode(() -> validator.validate(report, SAMPLE_RESUME)).doesNotThrowAnyException();
    }

    @Test
    void rejectsMatchedSkillWithoutResumeEvidence() {
        AtsGatekeeperReport report = validReport(List.of(
                new SkillFinding(
                        "Java 21",
                        RequirementType.REQUIRED,
                        MatchStatus.MATCHED,
                        "",
                        "Missing evidence quote.",
                        ConfidenceLevel.HIGH)));

        assertThatThrownBy(() -> validator.validate(report, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("must include supporting resume evidence")
                .extracting(ex -> ((AiException) ex).getFailureReason())
                .isEqualTo(AiFailureReason.MALFORMED_OUTPUT);
    }

    @Test
    void rejectsFabricatedResumeEvidenceNotPresentInSourceResume() {
        AtsGatekeeperReport report = validReport(List.of(
                new SkillFinding(
                        "Rust & WebAssembly",
                        RequirementType.REQUIRED,
                        MatchStatus.MATCHED,
                        "Built quantum Rust compiler and WebAssembly kernel modules at Orbital Corp",
                        "Claimed Rust experience.",
                        ConfidenceLevel.HIGH)));

        assertThatThrownBy(() -> validator.validate(report, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("could not be grounded")
                .extracting(ex -> ((AiException) ex).getFailureReason())
                .isEqualTo(AiFailureReason.MALFORMED_OUTPUT);
    }

    @Test
    void rejectsOutOfRangeAlignmentScore() {
        AtsGatekeeperReport invalidScore = new AtsGatekeeperReport(
                new OverallAssessment(120, FitVerdict.STRONG_FIT, ScreeningRisk.LOW, "Summary"),
                List.of(),
                List.of(),
                List.of(),
                new ExperienceAlignment(AlignmentLevel.STRONG, "Summary", "Resp", List.of(), List.of(), List.of()),
                new EducationAlignment(AlignmentLevel.STRONG, "BS CS", "BS CS", "Matches", ""),
                new KeywordAnalysis(80, List.of(), List.of(), "Notes"),
                List.of(),
                List.of(),
                List.of(),
                List.of());

        assertThatThrownBy(() -> validator.validate(invalidScore, SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("between 0 and 100");
    }

    static AtsGatekeeperReport validReport(List<SkillFinding> matched) {
        return new AtsGatekeeperReport(
                new OverallAssessment(82, FitVerdict.STRONG_FIT, ScreeningRisk.LOW, "Strong backend match."),
                matched,
                List.of(),
                List.of(new SkillFinding(
                        "Kubernetes",
                        RequirementType.PREFERRED,
                        MatchStatus.MISSING,
                        "",
                        "No Kubernetes orchestration evidence appears in the resume.",
                        ConfidenceLevel.HIGH)),
                new ExperienceAlignment(
                        AlignmentLevel.STRONG,
                        "Relevant backend engineering tenure.",
                        "Matches REST API and testing duties.",
                        List.of("REST API architecture"),
                        List.of("No Kubernetes cluster operations cited"),
                        List.of("Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB")),
                new EducationAlignment(
                        AlignmentLevel.STRONG,
                        "B.S. in Computer Science or equivalent",
                        "Bachelor of Science in Computer Science",
                        "Degree matches JD expectation.",
                        "Bachelor of Science in Computer Science - Example State University"),
                new KeywordAnalysis(
                        78,
                        List.of("Java 21", "Spring Boot", "MongoDB"),
                        List.of("Kubernetes"),
                        "Core backend terminology appears in delivery context."),
                List.of("Strong Java 21 and Spring Boot API background."),
                List.of("Cloud container orchestration is not demonstrated."),
                List.of("Clarify production deployment environment if applicable."),
                List.of(new EvidenceReference(
                        "Java 21 & Spring Boot APIs",
                        "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB",
                        "Work Experience")));
    }
}
