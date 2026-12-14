package com.hirelens.analysis.scoring;

import com.hirelens.agent.core.AgentType;
import com.hirelens.agent.core.FitVerdict;
import com.hirelens.analysis.model.FinalHiringReport;
import com.hirelens.analysis.model.FinalHiringReport.AgentDisagreement;
import com.hirelens.analysis.model.FinalHiringReport.ScoringBreakdown;
import com.hirelens.config.OrchestrationProperties;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Pure deterministic aggregation service combining up to seven independent reviewer outcomes.
 * Guarantees:
 * - Score and confidence bounds validated before math.
 * - Failed agents are NEVER treated as score 0; weights are transparently renormalized over succeeded agents.
 * - Minimum quorum of 5/7 required; below quorum yields quorumMet=false with no misleading score/verdict.
 * - Missing critical reviewer (ATS Gatekeeper, Hiring Manager, Technical Lead) marks result PROVISIONAL.
 * - Major cross-agent disagreements are detected and explained explicitly.
 */
@Service
public class AnalysisAggregationService {

    private static final int TOTAL_REVIEWERS = AgentType.values().length;

    private final OrchestrationProperties properties;

    public AnalysisAggregationService(OrchestrationProperties properties) {
        this.properties = properties;
    }

    public FinalHiringReport aggregate(Map<AgentType, NormalizedAgentOutcome> succeededOutcomes) {
        Map<AgentType, NormalizedAgentOutcome> validated = validateOutcomes(succeededOutcomes);

        List<AgentType> missingAgents = new ArrayList<>();
        List<AgentType> missingCriticalAgents = new ArrayList<>();
        for (AgentType type : AgentType.values()) {
            if (!validated.containsKey(type)) {
                missingAgents.add(type);
                if (properties.isCritical(type)) {
                    missingCriticalAgents.add(type);
                }
            }
        }

        int succeededCount = validated.size();
        int failedCount = TOTAL_REVIEWERS - succeededCount;
        int minQuorum = properties.getMinimumQuorum();
        boolean quorumMet = succeededCount >= minQuorum;

        Map<String, Integer> configuredWeights = new LinkedHashMap<>();
        for (AgentType type : AgentType.values()) {
            configuredWeights.put(type.name(), properties.getWeightFor(type));
        }

        NormalizedAgentOutcome atsOutcome = validated.get(AgentType.ATS_GATEKEEPER);
        Integer atsStructural = atsOutcome != null ? atsOutcome.rawAtsStructuralScore() : null;
        Integer atsSemantic = atsOutcome != null ? atsOutcome.rawAtsSemanticScore() : null;
        Integer atsComposite = atsOutcome != null ? atsOutcome.score() : null;

        if (!quorumMet) {
            Map<String, Integer> partialScores = new LinkedHashMap<>();
            validated.forEach((k, v) -> partialScores.put(k.name(), v.score()));
            ScoringBreakdown breakdown = new ScoringBreakdown(
                    configuredWeights,
                    Map.of(),
                    false,
                    atsStructural,
                    atsSemantic,
                    atsComposite,
                    partialScores);

            String summary = "Analysis did not reach minimum reviewer quorum (" + succeededCount + "/"
                    + TOTAL_REVIEWERS + " succeeded; minimum required is " + minQuorum
                    + "). No aggregate score or fit classification was computed to avoid misleading results.";

            return new FinalHiringReport(
                    null,
                    null,
                    null,
                    false,
                    null,
                    false,
                    minQuorum,
                    succeededCount,
                    failedCount,
                    List.copyOf(missingAgents),
                    List.copyOf(missingCriticalAgents),
                    null,
                    breakdown,
                    List.of(),
                    collectUniqueItems(validated, NormalizedAgentOutcome::strengths, 5),
                    collectUniqueItems(validated, NormalizedAgentOutcome::concernsAndGaps, 5),
                    collectUniqueItems(validated, NormalizedAgentOutcome::recommendations, 5),
                    summary);
        }

        // Compute renormalized weights over succeeded agents ONLY (failed agents NEVER treated as 0!)
        int succeededWeightSum = validated.keySet().stream()
                .mapToInt(properties::getWeightFor)
                .sum();
        if (succeededWeightSum <= 0) {
            throw new IllegalStateException("Configured weights for succeeded agents must sum to > 0.");
        }

        boolean weightsRenormalized = !missingAgents.isEmpty();
        Map<String, Double> effectiveWeights = new LinkedHashMap<>();
        Map<String, Integer> includedScores = new LinkedHashMap<>();
        double weightedScoreSum = 0.0;
        double weightedConfidenceSum = 0.0;

        for (AgentType type : AgentType.values()) {
            NormalizedAgentOutcome outcome = validated.get(type);
            if (outcome == null) {
                continue;
            }
            double effectiveWeight = (double) properties.getWeightFor(type) / succeededWeightSum;
            effectiveWeights.put(type.name(), roundTo4Decimals(effectiveWeight));
            includedScores.put(type.name(), outcome.score());
            weightedScoreSum += effectiveWeight * outcome.score();
            weightedConfidenceSum += effectiveWeight * outcome.confidenceScore();
        }

        int finalScore = (int) Math.round(Math.max(0.0, Math.min(100.0, weightedScoreSum)));
        boolean provisional = !missingCriticalAgents.isEmpty();
        String provisionalReason = provisional
                ? "Marked PROVISIONAL because critical reviewer(s) were unavailable: "
                        + formatAgentList(missingCriticalAgents)
                        + ". Remaining agent weights were renormalized; treat the fit classification as preliminary until missing critical reviewers complete."
                : null;

        FitClassificationResult classification = classifyWithGuardrails(finalScore, validated);

        int aggregateConfidence = computeAggregateConfidence(
                weightedConfidenceSum, succeededCount, provisional);

        List<AgentDisagreement> disagreements = detectDisagreements(validated);

        ScoringBreakdown breakdown = new ScoringBreakdown(
                configuredWeights,
                effectiveWeights,
                weightsRenormalized,
                atsStructural,
                atsSemantic,
                atsComposite,
                includedScores);

        String executiveSummary = buildExecutiveSummary(
                finalScore,
                classification.verdict(),
                classification.capReason(),
                provisional,
                missingAgents,
                missingCriticalAgents,
                disagreements,
                succeededCount);

        return new FinalHiringReport(
                finalScore,
                classification.verdict(),
                classification.capReason(),
                provisional,
                provisionalReason,
                true,
                minQuorum,
                succeededCount,
                failedCount,
                List.copyOf(missingAgents),
                List.copyOf(missingCriticalAgents),
                aggregateConfidence,
                breakdown,
                disagreements,
                collectUniqueItems(validated, NormalizedAgentOutcome::strengths, 6),
                collectUniqueItems(validated, NormalizedAgentOutcome::concernsAndGaps, 6),
                collectUniqueItems(validated, NormalizedAgentOutcome::recommendations, 6),
                executiveSummary);
    }

    private Map<AgentType, NormalizedAgentOutcome> validateOutcomes(
            Map<AgentType, NormalizedAgentOutcome> outcomes) {
        Map<AgentType, NormalizedAgentOutcome> valid = new LinkedHashMap<>();
        if (outcomes == null) {
            return valid;
        }
        for (Map.Entry<AgentType, NormalizedAgentOutcome> entry : outcomes.entrySet()) {
            AgentType type = entry.getKey();
            NormalizedAgentOutcome outcome = entry.getValue();
            if (type == null || outcome == null) {
                continue;
            }
            if (outcome.score() < 0 || outcome.score() > 100) {
                throw new IllegalArgumentException(
                        "Invalid score " + outcome.score() + " for agent " + type + "; expected 0..100.");
            }
            if (outcome.confidenceScore() < 0 || outcome.confidenceScore() > 100) {
                throw new IllegalArgumentException(
                        "Invalid confidenceScore " + outcome.confidenceScore() + " for agent " + type + "; expected 0..100.");
            }
            if (outcome.verdict() == null) {
                throw new IllegalArgumentException("Missing verdict for succeeded agent " + type + ".");
            }
            valid.put(type, outcome);
        }
        return valid;
    }

    private FitClassificationResult classifyWithGuardrails(
            int score, Map<AgentType, NormalizedAgentOutcome> validated) {
        FitVerdict baseVerdict;
        if (score >= 80) {
            baseVerdict = FitVerdict.STRONG_MATCH;
        } else if (score >= 65) {
            baseVerdict = FitVerdict.GOOD_MATCH;
        } else if (score >= 45) {
            baseVerdict = FitVerdict.PARTIAL_MATCH;
        } else {
            baseVerdict = FitVerdict.WEAK_MATCH;
        }

        NormalizedAgentOutcome ats = validated.get(AgentType.ATS_GATEKEEPER);
        NormalizedAgentOutcome hm = validated.get(AgentType.HIRING_MANAGER);

        if ((baseVerdict == FitVerdict.GOOD_MATCH || baseVerdict == FitVerdict.STRONG_MATCH)
                && ats != null && ats.score() < 45) {
            return new FitClassificationResult(
                    FitVerdict.PARTIAL_MATCH,
                    "Capped to PARTIAL_MATCH because ATS Gatekeeper composite score ("
                            + ats.score() + ") indicates a severe screening barrier (<45).");
        }

        if (baseVerdict == FitVerdict.STRONG_MATCH) {
            if (ats != null && ats.score() < 55) {
                return new FitClassificationResult(
                        FitVerdict.GOOD_MATCH,
                        "Capped from STRONG_MATCH to GOOD_MATCH because ATS Gatekeeper composite score ("
                                + ats.score() + ") is below the 55-point screening threshold.");
            }
            if (hm != null && hm.score() < 65) {
                return new FitClassificationResult(
                        FitVerdict.GOOD_MATCH,
                        "Capped from STRONG_MATCH to GOOD_MATCH because Hiring Manager score ("
                                + hm.score() + ") is below the 65-point role-suitability threshold.");
            }
        }

        return new FitClassificationResult(baseVerdict, null);
    }

    private int computeAggregateConfidence(
            double weightedConfidence, int succeededCount, boolean provisional) {
        double coverageFactor = (double) succeededCount / TOTAL_REVIEWERS;
        int adjusted = (int) Math.round(weightedConfidence * (0.85 + 0.15 * coverageFactor));
        if (provisional) {
            adjusted = Math.min(adjusted, 70);
        }
        return Math.max(0, Math.min(100, adjusted));
    }

    private List<AgentDisagreement> detectDisagreements(
            Map<AgentType, NormalizedAgentOutcome> validated) {
        List<AgentDisagreement> disagreements = new ArrayList<>();
        if (validated.size() < 2) {
            return disagreements;
        }

        NormalizedAgentOutcome highest = validated.values().stream()
                .max(Comparator.comparingInt(NormalizedAgentOutcome::score))
                .orElseThrow();
        NormalizedAgentOutcome lowest = validated.values().stream()
                .min(Comparator.comparingInt(NormalizedAgentOutcome::score))
                .orElseThrow();

        int spread = highest.score() - lowest.score();
        if (spread >= properties.getDisagreementSpreadThreshold()) {
            disagreements.add(new AgentDisagreement(
                    "SCORE_SPREAD",
                    highest.agentType().name(),
                    highest.score(),
                    lowest.agentType().name(),
                    lowest.score(),
                    spread,
                    "Significant divergence (" + spread + " points) between "
                            + formatAgentName(highest.agentType()) + " (" + highest.score() + ") and "
                            + formatAgentName(lowest.agentType()) + " (" + lowest.score()
                            + "). Review both perspectives to resolve the underlying trade-off."));
        }

        // Substance (Hiring Manager + Technical Lead) vs. Screening/Presentation (ATS + Recruiter)
        Double substanceAvg = averageScores(validated, Set.of(AgentType.HIRING_MANAGER, AgentType.TECHNICAL_LEAD));
        Double presentationAvg = averageScores(validated, Set.of(AgentType.ATS_GATEKEEPER, AgentType.RECRUITER));
        if (substanceAvg != null && presentationAvg != null) {
            int subInt = (int) Math.round(substanceAvg);
            int presInt = (int) Math.round(presentationAvg);
            int divergence = Math.abs(subInt - presInt);
            if (divergence >= properties.getPerspectiveDivergenceThreshold()) {
                boolean substanceHigher = subInt > presInt;
                disagreements.add(new AgentDisagreement(
                        "SUBSTANCE_VS_SCREENING",
                        substanceHigher ? "Hiring & Technical Reviewers" : "ATS & Recruiter Screeners",
                        Math.max(subInt, presInt),
                        substanceHigher ? "ATS & Recruiter Screeners" : "Hiring & Technical Reviewers",
                        Math.min(subInt, presInt),
                        divergence,
                        substanceHigher
                                ? "Hiring/Technical reviewers rated role substance much higher (" + subInt
                                        + ") than ATS/Recruiter screeners (" + presInt
                                        + "), suggesting strong technical capability is undersold by resume structure or keyword framing."
                                : "ATS/Recruiter screeners rated surface match much higher (" + presInt
                                        + ") than Hiring/Technical reviewers (" + subInt
                                        + "), suggesting keywords match on paper but deeper execution evidence is missing."));
            }
        }

        return disagreements;
    }

    private Double averageScores(
            Map<AgentType, NormalizedAgentOutcome> validated, Set<AgentType> group) {
        int sum = 0;
        int count = 0;
        for (AgentType type : group) {
            NormalizedAgentOutcome o = validated.get(type);
            if (o != null) {
                sum += o.score();
                count++;
            }
        }
        return count > 0 ? (double) sum / count : null;
    }

    private List<String> collectUniqueItems(
            Map<AgentType, NormalizedAgentOutcome> validated,
            java.util.function.Function<NormalizedAgentOutcome, List<String>> extractor,
            int limit) {
        Set<String> unique = new LinkedHashSet<>();
        for (AgentType type : AgentType.values()) {
            NormalizedAgentOutcome o = validated.get(type);
            if (o == null) {
                continue;
            }
            for (String item : extractor.apply(o)) {
                if (item != null && !item.isBlank()) {
                    unique.add(item.trim());
                    if (unique.size() >= limit) {
                        return List.copyOf(unique);
                    }
                }
            }
        }
        return List.copyOf(unique);
    }

    private String buildExecutiveSummary(
            int finalScore,
            FitVerdict verdict,
            String capReason,
            boolean provisional,
            List<AgentType> missingAgents,
            List<AgentType> missingCriticalAgents,
            List<AgentDisagreement> disagreements,
            int succeededCount) {
        StringBuilder sb = new StringBuilder();
        if (provisional) {
            sb.append("PROVISIONAL assessment (").append(finalScore).append("/100, ")
                    .append(verdict.name().replace('_', ' ')).append(") based on ")
                    .append(succeededCount).append("/").append(TOTAL_REVIEWERS)
                    .append(" reviewers — missing critical reviewer(s): ")
                    .append(formatAgentList(missingCriticalAgents)).append(". ");
        } else {
            sb.append("Weighted assessment is ").append(finalScore).append("/100 (")
                    .append(verdict.name().replace('_', ' ')).append(") across ")
                    .append(succeededCount).append("/").append(TOTAL_REVIEWERS).append(" independent reviewers. ");
            if (!missingAgents.isEmpty()) {
                sb.append("Missing non-critical reviewer(s): ")
                        .append(formatAgentList(missingAgents))
                        .append(" (weights renormalized). ");
            }
        }
        if (capReason != null) {
            sb.append(capReason).append(" ");
        }
        if (!disagreements.isEmpty()) {
            sb.append("Detected ").append(disagreements.size())
                    .append(" major cross-agent disagreement(s) worth reviewing.");
        }
        return sb.toString().trim();
    }

    private String formatAgentList(List<AgentType> types) {
        return types.stream().map(this::formatAgentName).reduce((a, b) -> a + ", " + b).orElse("");
    }

    private String formatAgentName(AgentType type) {
        return switch (type) {
            case ATS_GATEKEEPER -> "ATS Gatekeeper";
            case RECRUITER -> "Recruiter";
            case HIRING_MANAGER -> "Hiring Manager";
            case TECHNICAL_LEAD -> "Technical Lead";
            case COMPETITIVE_BENCHMARK -> "Competitive Benchmark";
            case CEO -> "CEO";
            case HR -> "HR";
        };
    }

    private double roundTo4Decimals(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }

    private record FitClassificationResult(FitVerdict verdict, String capReason) {
    }
}
