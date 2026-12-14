package com.hirelens.apply.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.hirelens.apply.discovery.model.DiscoveredJob;
import com.hirelens.apply.evaluation.model.SalaryClassification;
import com.hirelens.apply.evaluation.service.JobFitScoringService;
import com.hirelens.apply.evaluation.service.JobFitScoringService.JobFitResult;
import com.hirelens.apply.profile.model.EligibilityPolicy;
import java.util.List;
import org.junit.jupiter.api.Test;

class JobFitScoringServiceTest {

    private final JobFitScoringService scorer = new JobFitScoringService();

    @Test
    void scoresStrictlyFromConfiguredUserPolicyAndAppliesCompensationBonus() {
        EligibilityPolicy policy = new EligibilityPolicy();
        policy.setTargetRoles(List.of("Java Backend Developer", "Software Engineer"));
        policy.setCoreSkills(List.of("Java", "Spring Boot", "Kafka", "Docker", "MongoDB"));
        policy.setAdjacentSkills(List.of("React", "Node.js"));

        DiscoveredJob job = new DiscoveredJob();
        job.setTitle("Java Backend Developer - Entry Level");
        job.setDescriptionText(
                "Build microservices with Java, Spring Boot, Kafka, and Docker. Familiarity with NodeJS is a plus.");

        JobFitResult verifiedRes = scorer.score(job, policy, SalaryClassification.VERIFIED_AT_OR_ABOVE_MINIMUM);
        JobFitResult undisclosedRes = scorer.score(job, policy, SalaryClassification.UNDISCLOSED);

        assertThat(verifiedRes.matchedCoreSkills()).containsExactly("Java", "Spring Boot", "Kafka", "Docker");
        assertThat(verifiedRes.missingSkills()).containsExactly("MongoDB");
        assertThat(verifiedRes.matchedAdjacentSkills()).containsExactly("Node.js");
        assertThat(verifiedRes.fitScore()).isBetween(75, 100);
        // Verified >= minimum gets +10 over undisclosed
        assertThat(verifiedRes.fitScore() - undisclosedRes.fitScore()).isEqualTo(10);
    }

    @Test
    void usesZeroHardcodedSkillsWhenUserHasCustomNonJavaPolicy() {
        EligibilityPolicy pythonPolicy = new EligibilityPolicy();
        pythonPolicy.setTargetRoles(List.of("Data Platform Engineer"));
        pythonPolicy.setCoreSkills(List.of("Python", "Airflow", "Snowflake"));

        DiscoveredJob javaOnlyJob = new DiscoveredJob();
        javaOnlyJob.setTitle("Java Spring Boot Engineer");
        javaOnlyJob.setDescriptionText("Java, Spring Boot, Kafka, MongoDB, Docker, React.");

        JobFitResult result = scorer.score(javaOnlyJob, pythonPolicy, SalaryClassification.UNDISCLOSED);
        assertThat(result.matchedCoreSkills()).isEmpty();
        assertThat(result.missingSkills()).containsExactly("Python", "Airflow", "Snowflake");
        assertThat(result.fitScore()).isLessThanOrEqualTo(20);
    }
}
