package com.hirelens.apply.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.evaluation.model.SalaryClassification;
import com.hirelens.apply.evaluation.service.SalaryClassificationService;
import com.hirelens.apply.evaluation.service.SalaryClassificationService.SalaryEvaluationResult;
import java.util.List;
import org.junit.jupiter.api.Test;

class SalaryClassificationServiceTest {

    private final SalaryClassificationService service = new SalaryClassificationService();

    private static DiscoveredJob jobWith(List<String> snippets, String description) {
        DiscoveredJob job = new DiscoveredJob();
        job.setCompany("FixtureCo");
        job.setTitle("Software Engineer");
        job.setCompensationRawSnippets(snippets);
        job.setDescriptionText(description);
        return job;
    }

    @Test
    void classifiesVerifiedAtOrAboveMinimumAcrossInrFormats() {
        SalaryEvaluationResult lpaFixed = service.classify(jobWith(List.of("CTC: ₹12 LPA"), "CTC: ₹12 LPA"), 10.0);
        assertThat(lpaFixed.classification()).isEqualTo(SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM);
        assertThat(lpaFixed.parsedMinInrLpa()).isEqualTo(12.0);
        assertThat(lpaFixed.parsedMaxInrLpa()).isEqualTo(12.0);
        assertThat(lpaFixed.evidenceSnippets()).isNotEmpty();

        SalaryEvaluationResult lpaRange = service.classify(jobWith(List.of(), "Compensation: ₹10–14 LPA"), 10.0);
        assertThat(lpaRange.classification()).isEqualTo(SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM);
        assertThat(lpaRange.parsedMinInrLpa()).isEqualTo(10.0);
        assertThat(lpaRange.parsedMaxInrLpa()).isEqualTo(14.0);

        SalaryEvaluationResult absoluteRupees = service.classify(
                jobWith(List.of(), "Base salary is 12,00,000 INR/annum plus bonus."), 10.0);
        assertThat(absoluteRupees.classification()).isEqualTo(SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM);
        assertThat(absoluteRupees.parsedMinInrLpa()).isEqualTo(12.0);

        // Full-time monthly INR annualized: 90,000 * 12 = 10.8 LPA
        SalaryEvaluationResult monthlyFullTime = service.classify(
                jobWith(List.of(), "Full-time salary: ₹90,000/month"), 10.0);
        assertThat(monthlyFullTime.classification()).isEqualTo(SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM);
        assertThat(monthlyFullTime.parsedMinInrLpa()).isEqualTo(10.8);
    }

    @Test
    void classifiesRangeOverlapsMinimum() {
        SalaryEvaluationResult res = service.classify(jobWith(List.of("₹8–12 LPA"), "CTC: ₹8–12 LPA"), 10.0);
        assertThat(res.classification()).isEqualTo(SalaryClassification.RANGE_OVERLAPS_MINIMUM);
        assertThat(res.parsedMinInrLpa()).isEqualTo(8.0);
        assertThat(res.parsedMaxInrLpa()).isEqualTo(12.0);

        SalaryEvaluationResult shortL = service.classify(jobWith(List.of(), "Package: INR 9L - 11L p.a."), 10.0);
        assertThat(shortL.classification()).isEqualTo(SalaryClassification.RANGE_OVERLAPS_MINIMUM);
        assertThat(shortL.parsedMinInrLpa()).isEqualTo(9.0);
        assertThat(shortL.parsedMaxInrLpa()).isEqualTo(11.0);
    }

    @Test
    void classifiesUndisclosedWithoutInferringMinimum() {
        SalaryEvaluationResult res = service.classify(
                jobWith(List.of(), "Build scalable Java microservices with competitive compensation."), 10.0);
        assertThat(res.classification()).isEqualTo(SalaryClassification.UNDISCLOSED);
        assertThat(res.parsedMinInrLpa()).isNull();
        assertThat(res.parsedMaxInrLpa()).isNull();
        assertThat(res.evidenceSnippets()).isEmpty();
        assertThat(res.explanation()).containsIgnoringCase("Manual Review");
    }

    @Test
    void classifiesBelowMinimum() {
        SalaryEvaluationResult res = service.classify(jobWith(List.of("₹6 LPA"), "Annual CTC: ₹6 LPA"), 10.0);
        assertThat(res.classification()).isEqualTo(SalaryClassification.BELOW_MINIMUM);
        assertThat(res.parsedMinInrLpa()).isEqualTo(6.0);
        assertThat(res.parsedMaxInrLpa()).isEqualTo(6.0);
    }

    @Test
    void classifiesConflictingInrUsdOnlyAndInternshipStipendAsConflictingOrUnverified() {
        // Conflicting INR numbers across lines
        SalaryEvaluationResult conflicting = service.classify(
                jobWith(List.of(), "Base CTC: ₹6 LPA\nTotal package: ₹14 LPA"), 10.0);
        assertThat(conflicting.classification()).isEqualTo(SalaryClassification.CONFLICTING_OR_UNVERIFIED);
        assertThat(conflicting.evidenceSnippets()).hasSizeGreaterThanOrEqualTo(2);

        // Foreign USD without India-localized INR CTC
        SalaryEvaluationResult usdOnly = service.classify(
                jobWith(List.of("$120k - $140k USD"), "Compensation range: $120k - $140k USD per year."), 10.0);
        assertThat(usdOnly.classification()).isEqualTo(SalaryClassification.CONFLICTING_OR_UNVERIFIED);
        assertThat(usdOnly.parsedMinInrLpa()).isNull();

        // Internship stipend must NOT be misclassified as full-time CTC
        SalaryEvaluationResult stipend = service.classify(
                jobWith(List.of(), "Summer Internship Stipend: ₹90,000/month"), 10.0);
        assertThat(stipend.classification()).isEqualTo(SalaryClassification.CONFLICTING_OR_UNVERIFIED);
        assertThat(stipend.explanation()).containsIgnoringCase("stipend");
    }
}
