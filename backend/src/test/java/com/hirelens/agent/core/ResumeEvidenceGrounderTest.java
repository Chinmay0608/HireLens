package com.hirelens.agent.core;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hirelens.ai.AiException;
import com.hirelens.ai.AiException.AiFailureReason;
import java.util.List;
import org.junit.jupiter.api.Test;

class ResumeEvidenceGrounderTest {

    private static final String SAMPLE_RESUME = """
            Alex Mercer
            Senior Software Engineer - Example Systems (2022 - Present)
            - Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB serving high throughput.
            - Mentored four engineers through code reviews and architecture clinics.
            - Authored technical design documents and operational runbooks.
            """;

    private final ResumeEvidenceGrounder grounder = new ResumeEvidenceGrounder();

    @Test
    void acceptsValidGroundedFields() {
        assertThatCode(() -> grounder.validateCommonFields(
                "TestAgent",
                84,
                FitVerdict.STRONG_MATCH,
                List.of("Strong Java 21 API design"),
                List.of("No Kubernetes cited"),
                List.of(new ResumeEvidenceItem(
                        "Java 21 APIs",
                        "Designed distributed REST APIs using Java 21, Spring Boot, and MongoDB",
                        "EXPERIENCE")),
                List.of("Cloud infrastructure scale metrics"),
                List.of("Quantify API throughput if verified"),
                88,
                "Clear evidence of Java backend engineering.",
                SAMPLE_RESUME)).doesNotThrowAnyException();
    }

    @Test
    void rejectsUnsupportedStrengthsWithoutResumeEvidence() {
        assertThatThrownBy(() -> grounder.validateCommonFields(
                "TestAgent",
                80,
                FitVerdict.GOOD_MATCH,
                List.of("Claimed strong leadership"),
                List.of(),
                List.of(), // missing evidence!
                List.of(),
                List.of(),
                80,
                "Explanation",
                SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("without any grounded resumeEvidence")
                .extracting(ex -> ((AiException) ex).getFailureReason())
                .isEqualTo(AiFailureReason.MALFORMED_OUTPUT);
    }

    @Test
    void rejectsFabricatedResumeExcerpt() {
        assertThatThrownBy(() -> grounder.validateEvidenceItems(
                "TestAgent",
                List.of(new ResumeEvidenceItem(
                        "Quantum Computing",
                        "Invented superconducting qubit router at Orbital Quantum Labs",
                        "EXPERIENCE")),
                SAMPLE_RESUME))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("ungrounded resumeEvidence");
    }

    @Test
    void rejectsOutOfRangeScoresAndConfidence() {
        assertThatThrownBy(() -> grounder.validateScoreRange("overallFitScore", 105))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("between 0 and 100");
        assertThatThrownBy(() -> grounder.validateScoreRange("confidenceScore", -5))
                .isInstanceOf(AiException.class)
                .hasMessageContaining("between 0 and 100");
    }

    @Test
    void rejectsStopwordPaddedAndScatteredBagOfWordsFabricationsWhileAcceptingLocalParaphrasing() {
        // 1. Stopword-padded fabrication must be rejected
        assertThatThrownBy(() -> grounder.assertExcerptGrounded(
                "excerpt",
                "Quantum blockchain in the and for through with systems",
                SAMPLE_RESUME))
                .isInstanceOf(AiException.class);

        // 2. Scattered words stitched from unrelated bullets across the resume must be rejected
        assertThatThrownBy(() -> grounder.assertExcerptGrounded(
                "excerpt",
                "Operational runbooks serving Java 21 mentored Alex Mercer",
                SAMPLE_RESUME))
                .isInstanceOf(AiException.class);

        // 3. Legitimate local-window ellipsis / paraphrasing from the same bullet is accepted
        assertThatCode(() -> grounder.assertExcerptGrounded(
                "excerpt",
                "Designed distributed REST APIs ... Java 21, Spring Boot, and MongoDB",
                SAMPLE_RESUME)).doesNotThrowAnyException();
    }
}
