package com.hirelens.analysis.scoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hirelens.agent.core.AgentType;
import com.hirelens.agent.core.FitVerdict;
import com.hirelens.analysis.model.FinalHiringReport;
import com.hirelens.config.OrchestrationProperties;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AnalysisAggregationServiceTest {

    private AnalysisAggregationService service;

    @BeforeEach
    void setUp() {
        service = new AnalysisAggregationService(new OrchestrationProperties());
    }

    @Test
    void computesExactWeightedScoreAcrossAllSevenAgents() {
        Map<AgentType, NormalizedAgentOutcome> outcomes = allAgents(80, 90, 85, 75, 70, 80, 90);
        // Weights: HM(22)*80 + TL(22)*90 + ATS(18)*85 + REC(12)*75 + CB(12)*70 + CEO(8)*80 + HR(6)*90
        // = 1760 + 1980 + 1530 + 900 + 840 + 640 + 540 = 8190 / 100 = 81.9 -> 82
        FinalHiringReport report = service.aggregate(outcomes);

        assertThat(report.quorumMet()).isTrue();
        assertThat(report.provisional()).isFalse();
        assertThat(report.weightedScore()).isEqualTo(82);
        assertThat(report.fitClassification()).isEqualTo(FitVerdict.STRONG_MATCH);
        assertThat(report.succeededAgentCount()).isEqualTo(7);
        assertThat(report.failedAgentCount()).isZero();
        assertThat(report.missingAgents()).isEmpty();
        assertThat(report.scoringBreakdown().weightsRenormalized()).isFalse();
    }

    @Test
    void renormalizesWeightsWhenNonCriticalAgentFailsWithoutTreatingFailedAsZero() {
        Map<AgentType, NormalizedAgentOutcome> outcomes = allAgents(80, 80, 80, 80, 80, 80, 80);
        outcomes.remove(AgentType.CEO); // 6/7 succeeded, non-critical missing

        FinalHiringReport report = service.aggregate(outcomes);

        // If CEO were silently treated as 0, weightedScore would drop to 74; renormalization keeps 80!
        assertThat(report.quorumMet()).isTrue();
        assertThat(report.provisional()).isFalse();
        assertThat(report.weightedScore()).isEqualTo(80);
        assertThat(report.missingAgents()).containsExactly(AgentType.CEO);
        assertThat(report.missingCriticalAgents()).isEmpty();
        assertThat(report.scoringBreakdown().weightsRenormalized()).isTrue();
        assertThat(report.scoringBreakdown().effectiveWeightsUsed()).doesNotContainKey("CEO");
    }

    @Test
    void marksResultProvisionalWhenCriticalAgentFailsDespiteMeetingQuorum() {
        Map<AgentType, NormalizedAgentOutcome> outcomes = allAgents(85, 85, 85, 85, 85, 85, 85);
        outcomes.remove(AgentType.TECHNICAL_LEAD); // Critical reviewer missing; 6/7 quorum still met

        FinalHiringReport report = service.aggregate(outcomes);

        assertThat(report.quorumMet()).isTrue();
        assertThat(report.provisional()).isTrue();
        assertThat(report.missingCriticalAgents()).containsExactly(AgentType.TECHNICAL_LEAD);
        assertThat(report.provisionalReason()).contains("Technical Lead");
        assertThat(report.aggregateConfidenceScore()).isLessThanOrEqualTo(70);
    }

    @Test
    void failsQuorumWhenFewerThanFiveAgentsSucceed() {
        Map<AgentType, NormalizedAgentOutcome> outcomes = allAgents(85, 85, 85, 85, 85, 85, 85);
        outcomes.remove(AgentType.CEO);
        outcomes.remove(AgentType.HR);
        outcomes.remove(AgentType.COMPETITIVE_BENCHMARK); // Only 4/7 succeeded

        FinalHiringReport report = service.aggregate(outcomes);

        assertThat(report.quorumMet()).isFalse();
        assertThat(report.weightedScore()).isNull();
        assertThat(report.fitClassification()).isNull();
        assertThat(report.succeededAgentCount()).isEqualTo(4);
        assertThat(report.failedAgentCount()).isEqualTo(3);
    }

    @Test
    void detectsScoreSpreadAndSubstanceVsScreeningDisagreements() {
        // HM=90, TL=92 (avg 91) vs ATS=50, REC=56 (avg 53) -> spread 42, perspective divergence 38!
        Map<AgentType, NormalizedAgentOutcome> outcomes = allAgents(90, 92, 50, 56, 75, 78, 80);

        FinalHiringReport report = service.aggregate(outcomes);

        assertThat(report.majorDisagreements())
                .extracting(FinalHiringReport.AgentDisagreement::type)
                .contains("SCORE_SPREAD", "SUBSTANCE_VS_SCREENING");
    }

    @Test
    void rejectsOutOfRangeScoresBeforeAggregation() {
        Map<AgentType, NormalizedAgentOutcome> bad = allAgents(80, 120, 80, 80, 80, 80, 80);

        assertThatThrownBy(() -> service.aggregate(bad))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid score");
    }

    @Test
    void enforcesSevereAtsCapBeforeModerateAtsCapAcrossBoundaryScores() {
        // Weighted score >= 80 (base STRONG_MATCH) with ATS = 44 (< 45) MUST cap to PARTIAL_MATCH
        // HM=95, TL=95, ATS=44, REC=95, CB=95, CEO=95, HR=95 -> weighted = 85.8 -> 86
        FinalHiringReport strongWithAts44 = service.aggregate(allAgents(95, 95, 44, 95, 95, 95, 95));
        assertThat(strongWithAts44.weightedScore()).isGreaterThanOrEqualTo(80);
        assertThat(strongWithAts44.fitClassification()).isEqualTo(FitVerdict.PARTIAL_MATCH);
        assertThat(strongWithAts44.classificationCapReason()).contains("severe screening barrier (<45)");

        // Weighted score >= 80 with ATS = 45 (not < 45, but < 55) caps to GOOD_MATCH
        FinalHiringReport strongWithAts45 = service.aggregate(allAgents(95, 95, 45, 95, 95, 95, 95));
        assertThat(strongWithAts45.weightedScore()).isGreaterThanOrEqualTo(80);
        assertThat(strongWithAts45.fitClassification()).isEqualTo(FitVerdict.GOOD_MATCH);
        assertThat(strongWithAts45.classificationCapReason()).contains("55-point screening threshold");

        // Weighted score >= 80 with ATS = 54 (< 55) caps to GOOD_MATCH
        FinalHiringReport strongWithAts54 = service.aggregate(allAgents(95, 95, 54, 95, 95, 95, 95));
        assertThat(strongWithAts54.weightedScore()).isGreaterThanOrEqualTo(80);
        assertThat(strongWithAts54.fitClassification()).isEqualTo(FitVerdict.GOOD_MATCH);

        // Weighted score >= 80 with ATS = 55 and HM >= 65 remains uncapped STRONG_MATCH
        FinalHiringReport strongWithAts55 = service.aggregate(allAgents(95, 95, 55, 95, 95, 95, 95));
        assertThat(strongWithAts55.weightedScore()).isGreaterThanOrEqualTo(80);
        assertThat(strongWithAts55.fitClassification()).isEqualTo(FitVerdict.STRONG_MATCH);
        assertThat(strongWithAts55.classificationCapReason()).isNull();

        // Weighted score 65..79 (base GOOD_MATCH) with ATS = 44 caps to PARTIAL_MATCH, ATS = 45 stays GOOD_MATCH
        // HM=76, TL=76, ATS=44, REC=76, CB=76, CEO=76, HR=76 -> weighted = 70.2 -> 70
        FinalHiringReport goodWithAts44 = service.aggregate(allAgents(76, 76, 44, 76, 76, 76, 76));
        assertThat(goodWithAts44.weightedScore()).isBetween(65, 79);
        assertThat(goodWithAts44.fitClassification()).isEqualTo(FitVerdict.PARTIAL_MATCH);

        FinalHiringReport goodWithAts45 = service.aggregate(allAgents(76, 76, 45, 76, 76, 76, 76));
        assertThat(goodWithAts45.weightedScore()).isBetween(65, 79);
        assertThat(goodWithAts45.fitClassification()).isEqualTo(FitVerdict.GOOD_MATCH);
        assertThat(goodWithAts45.classificationCapReason()).isNull();
    }

    private Map<AgentType, NormalizedAgentOutcome> allAgents(
            int hm, int tl, int ats, int rec, int cb, int ceo, int hr) {
        Map<AgentType, NormalizedAgentOutcome> map = new EnumMap<>(AgentType.class);
        map.put(AgentType.HIRING_MANAGER, outcome(AgentType.HIRING_MANAGER, hm));
        map.put(AgentType.TECHNICAL_LEAD, outcome(AgentType.TECHNICAL_LEAD, tl));
        map.put(AgentType.ATS_GATEKEEPER, outcome(AgentType.ATS_GATEKEEPER, ats));
        map.put(AgentType.RECRUITER, outcome(AgentType.RECRUITER, rec));
        map.put(AgentType.COMPETITIVE_BENCHMARK, outcome(AgentType.COMPETITIVE_BENCHMARK, cb));
        map.put(AgentType.CEO, outcome(AgentType.CEO, ceo));
        map.put(AgentType.HR, outcome(AgentType.HR, hr));
        return map;
    }

    private NormalizedAgentOutcome outcome(AgentType type, int score) {
        return NormalizedAgentOutcome.standard(
                type,
                score,
                FitVerdict.GOOD_MATCH,
                85,
                List.of(type.name() + " strength"),
                List.of(type.name() + " gap"),
                List.of(type.name() + " rec"),
                "Summary");
    }
}
