package com.hirelens.apply.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.evaluation.model.EligibilityReason;
import com.hirelens.apply.evaluation.model.EligibilityStatus;
import com.hirelens.apply.evaluation.service.EligibilityEvaluatorService;
import com.hirelens.apply.evaluation.service.EligibilityEvaluatorService.EligibilityEvaluationResult;
import com.hirelens.apply.profile.model.EligibilityPolicy;
import java.util.List;
import org.junit.jupiter.api.Test;

class EligibilityEvaluatorServiceTest {

    private final EligibilityEvaluatorService evaluator = new EligibilityEvaluatorService();

    private static EligibilityPolicy candidate2027Policy() {
        EligibilityPolicy policy = new EligibilityPolicy();
        policy.setTargetGraduationYear(2027);
        policy.setMinExperienceYears(0.0);
        policy.setMaxExperienceYears(1.0);
        policy.setAllowExplicitFresherOverride(true);
        policy.setIndiaRemoteEligible(true);
        policy.setWillingToRelocateIndia(true);
        policy.setPreferredIndianCities(List.of("Bengaluru", "Hyderabad", "Pune"));
        policy.setAllowInternationalRemoteOnlyWhenIndiaExplicit(true);
        policy.setExcludedRoleKeywords(List.of("Senior", "Staff", "Sales"));
        return policy;
    }

    private static DiscoveredJob buildJob(String title, String location, String workplaceType, boolean remote, String desc) {
        DiscoveredJob job = new DiscoveredJob();
        job.setCompany("FixtureCorp");
        job.setTitle(title);
        job.setLocationRaw(location);
        job.setLocations(List.of(location));
        job.setWorkplaceType(workplaceType);
        job.setRemoteClaimed(remote);
        job.setDescriptionText(desc);
        return job;
    }

    @Test
    void accepts0To1YearAnd1YearRolesAndRejects2PlusUnlessFresherOverridePresent() {
        EligibilityPolicy policy = candidate2027Policy();

        // 0-1 years accepted
        EligibilityEvaluationResult r01 = evaluator.evaluate(
                buildJob("Software Engineer", "Bengaluru, India", "HYBRID", false,
                        "0-1 years of experience in Java and Spring Boot."),
                policy);
        assertThat(r01.status()).isEqualTo(EligibilityStatus.ELIGIBLE);

        // 0-2 years (min == 0) accepted
        EligibilityEvaluationResult r02 = evaluator.evaluate(
                buildJob("Associate Software Engineer", "Hyderabad, India", "ONSITE", false,
                        "0-2 years of software engineering experience."),
                policy);
        assertThat(r02.status()).isEqualTo(EligibilityStatus.ELIGIBLE);

        // 1 year accepted when maxExperienceYears == 1.0
        EligibilityEvaluationResult r1 = evaluator.evaluate(
                buildJob("Backend Engineer", "Pune, India", "HYBRID", false,
                        "Requires 1 year of experience building REST APIs."),
                policy);
        assertThat(r1.status()).isEqualTo(EligibilityStatus.ELIGIBLE);

        // 2+ years rejected when no fresher override
        EligibilityEvaluationResult r2 = evaluator.evaluate(
                buildJob("Software Engineer", "Bengaluru, India", "HYBRID", false,
                        "Must have 2+ years of industry experience in distributed systems."),
                policy);
        assertThat(r2.status()).isEqualTo(EligibilityStatus.INELIGIBLE);
        assertThat(r2.reasons()).extracting(EligibilityReason::code).contains("EXPERIENCE_EXCEEDS_MAX");

        // 2+ years with explicit fresher / 2027 batch override passes
        EligibilityEvaluationResult rOverride = evaluator.evaluate(
                buildJob("Software Engineer", "Bengaluru, India", "HYBRID", false,
                        "Typically 2+ years of experience, however 2027 batch freshers are welcome to apply."),
                policy);
        assertThat(rOverride.status()).isEqualTo(EligibilityStatus.ELIGIBLE);
        assertThat(rOverride.reasons()).extracting(EligibilityReason::code).contains("EXPERIENCE_FRESHER_OVERRIDE");
    }

    @Test
    void matches2027BatchAndExcludesPastBatchLocks() {
        EligibilityPolicy policy = candidate2027Policy();

        EligibilityEvaluationResult match2027 = evaluator.evaluate(
                buildJob("Graduate Software Engineer", "Bengaluru, India", "HYBRID", false,
                        "Open to Class of 2027 graduates in CS/IT."),
                policy);
        assertThat(match2027.status()).isEqualTo(EligibilityStatus.ELIGIBLE);
        assertThat(match2027.reasons()).extracting(EligibilityReason::code).contains("BATCH_2027_MATCH");

        EligibilityEvaluationResult pastBatch = evaluator.evaluate(
                buildJob("Graduate Engineer Trainee", "Bengaluru, India", "ONSITE", false,
                        "Eligible strictly for 2025 batch and 2026 batch graduates only."),
                policy);
        assertThat(pastBatch.status()).isEqualTo(EligibilityStatus.INELIGIBLE);
        assertThat(pastBatch.reasons()).extracting(EligibilityReason::code).contains("PAST_BATCH_EXCLUDED");
    }

    @Test
    void handlesIndiaRemoteUsRemoteRejectionAndGlobalRemoteManualReview() {
        EligibilityPolicy policy = candidate2027Policy();

        // India Remote -> ELIGIBLE
        EligibilityEvaluationResult indiaRemote = evaluator.evaluate(
                buildJob("Java Backend Developer", "Remote - India", "REMOTE", true,
                        "Work remotely from anywhere in India."),
                policy);
        assertThat(indiaRemote.status()).isEqualTo(EligibilityStatus.ELIGIBLE);
        assertThat(indiaRemote.reasons()).extracting(EligibilityReason::code).contains("INDIA_REMOTE_MATCH");

        // US Remote -> INELIGIBLE
        EligibilityEvaluationResult usRemote = evaluator.evaluate(
                buildJob("Software Engineer", "US Remote", "REMOTE", true,
                        "Fully remote within the United States."),
                policy);
        assertThat(usRemote.status()).isEqualTo(EligibilityStatus.INELIGIBLE);
        assertThat(usRemote.reasons()).extracting(EligibilityReason::code).contains("FOREIGN_REMOTE_EXCLUDED");

        // Global Remote without explicit India hiring statement -> NEEDS_MANUAL_REVIEW
        EligibilityEvaluationResult globalUnverified = evaluator.evaluate(
                buildJob("Software Engineer", "Global Remote", "REMOTE", true,
                        "Distributed engineering team working across timezones."),
                policy);
        assertThat(globalUnverified.status()).isEqualTo(EligibilityStatus.NEEDS_MANUAL_REVIEW);
        assertThat(globalUnverified.reasons()).extracting(EligibilityReason::code)
                .contains("INTERNATIONAL_REMOTE_UNVERIFIED");

        // Global Remote WITH explicit India permission -> ELIGIBLE
        EligibilityEvaluationResult globalIndiaConfirmed = evaluator.evaluate(
                buildJob("Software Engineer", "Global Remote", "REMOTE", true,
                        "Worldwide remote role; we are actively hiring India-based employees via our India entity."),
                policy);
        assertThat(globalIndiaConfirmed.status()).isEqualTo(EligibilityStatus.ELIGIBLE);
        assertThat(globalIndiaConfirmed.reasons()).extracting(EligibilityReason::code)
                .contains("INTERNATIONAL_REMOTE_INDIA_CONFIRMED");
    }

    @Test
    void rejectsExcludedRoleKeywordsFromUserPolicy() {
        EligibilityPolicy policy = candidate2027Policy();

        EligibilityEvaluationResult excluded = evaluator.evaluate(
                buildJob("Senior Software Engineer", "Bengaluru, India", "HYBRID", false, "Java role."),
                policy);
        assertThat(excluded.status()).isEqualTo(EligibilityStatus.INELIGIBLE);
        assertThat(excluded.reasons()).extracting(EligibilityReason::code).contains("EXCLUDED_ROLE_KEYWORD");
    }
}
