package com.hirelens.resume.parser;

import static org.assertj.core.api.Assertions.assertThat;

import com.hirelens.config.StructuralAtsProperties;
import com.hirelens.resume.TestDocumentFixtures;
import com.hirelens.resume.model.StructuralAtsReport;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class StructuralAtsAnalyzerTest {

    private StructuralAtsAnalyzer analyzer;

    @BeforeEach
    void setUp() {
        analyzer = new StructuralAtsAnalyzer(new StructuralAtsProperties());
    }

    @Test
    void scoresWellStructuredMultiPageSeniorResumeWithoutOnePagePenalty() {
        StringBuilder seniorText = new StringBuilder();
        seniorText.append("Alex Mercer\n");
        seniorText.append("alex.mercer.fixture@example.com | https://linkedin.com/in/alex-mercer-fixture\n");
        seniorText.append("Work Experience\n");
        for (int i = 0; i < 38; i++) {
            seniorText.append("- Architected resilient backend services, mentored engineers, and improved system reliability across distributed clusters.\n");
        }
        seniorText.append("Technical Skills\n- Java 21, Spring Boot, MongoDB, Kubernetes, Distributed Systems\n");
        seniorText.append("Education\n- B.S. Computer Science, Example State University\n");

        ParsedDocument parsed = new ParsedDocument(
                SupportedDocumentType.PDF,
                seniorText.toString(),
                2, // 2-page senior resume — must NOT be penalized!
                0,
                List.of(),
                false,
                false,
                0,
                0,
                false,
                List.of());

        StructuralAtsReport report = analyzer.analyze(parsed, "SENIOR");

        // No phone number, no optional Summary/Certifications/Awards, 2 pages -> still full 100/100!
        assertThat(report.structuralScore()).isEqualTo(100);
        assertThat(report.deductions()).isEmpty();
        assertThat(report.hasEmail()).isTrue();
        assertThat(report.hasPhone()).isFalse();
        assertThat(report.detectedLinks()).contains("https://linkedin.com/in/alex-mercer-fixture");
        assertThat(report.detectedSections()).contains("EXPERIENCE", "SKILLS", "EDUCATION");
        assertThat(report.missingRequiredSections()).isEmpty();
        assertThat(report.missingOptionalSections()).contains("SUMMARY", "CERTIFICATIONS");
        assertThat(report.disclaimer()).containsIgnoringCase("does not represent any proprietary ATS vendor");
    }

    @Test
    void detectsSectionsAndDistinguishesRequiredFromOptional() {
        String text = String.join("\n", TestDocumentFixtures.sampleResumeLines());
        ParsedDocument parsed = new ParsedDocument(
                SupportedDocumentType.PDF,
                text,
                1,
                0,
                List.of(),
                false,
                false,
                0,
                0,
                false,
                List.of());

        StructuralAtsReport report = analyzer.analyze(parsed, "MID_LEVEL");

        assertThat(report.detectedSections())
                .contains("SUMMARY", "EXPERIENCE", "SKILLS", "PROJECTS", "EDUCATION");
        assertThat(report.missingRequiredSections()).isEmpty();
        assertThat(report.missingOptionalSections()).contains("CERTIFICATIONS", "AWARDS", "PUBLICATIONS");

        int componentSum = report.componentScores().stream()
                .mapToInt(StructuralAtsReport.ComponentScore::earnedPoints)
                .sum();
        int deductionSum = report.deductions().stream()
                .mapToInt(StructuralAtsReport.ScoreDeduction::pointsDeducted)
                .sum();

        assertThat(report.structuralScore()).isEqualTo(componentSum);
        assertThat(componentSum + deductionSum).isEqualTo(100);
    }

    @Test
    void penalizesScannedDocumentAndMissingRequiredSectionsWithExplanations() {
        ParsedDocument scanned = new ParsedDocument(
                SupportedDocumentType.PDF,
                "Alex Mercer Resume Page 1",
                1,
                1,
                List.of(1),
                true,
                true,
                0,
                0,
                false,
                List.of("Low selectable text density suggests this PDF may be scanned."));

        StructuralAtsReport report = analyzer.analyze(scanned, "MID_LEVEL");

        assertThat(report.isLikelyScanned()).isTrue();
        assertThat(report.structuralScore()).isLessThan(40);
        assertThat(report.missingRequiredSections()).containsExactlyInAnyOrder("EXPERIENCE", "SKILLS", "EDUCATION");
        assertThat(report.deductions()).isNotEmpty();
        assertThat(report.recommendations()).isNotEmpty();

        int componentSum = report.componentScores().stream()
                .mapToInt(StructuralAtsReport.ComponentScore::earnedPoints)
                .sum();
        int deductionSum = report.deductions().stream()
                .mapToInt(StructuralAtsReport.ScoreDeduction::pointsDeducted)
                .sum();
        assertThat(report.structuralScore()).isEqualTo(componentSum);
        assertThat(componentSum + deductionSum).isEqualTo(100);
    }
}
