package com.hirelens.config;

import com.hirelens.agent.core.AgentType;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "hirelens.orchestration")
public class OrchestrationProperties {

    private int maxConcurrentAgents = 4;
    private int agentTimeoutSeconds = 60;
    private int minimumQuorum = 5;
    private int disagreementSpreadThreshold = 25;
    private int perspectiveDivergenceThreshold = 20;
    private double atsStructuralWeight = 0.35;
    private double atsSemanticWeight = 0.65;
    private Set<AgentType> criticalAgents = EnumSet.of(
            AgentType.ATS_GATEKEEPER,
            AgentType.HIRING_MANAGER,
            AgentType.TECHNICAL_LEAD);
    private Map<AgentType, Integer> weights = defaultWeights();
    private StaleReaperConfig staleReaper = new StaleReaperConfig();

    private static Map<AgentType, Integer> defaultWeights() {
        Map<AgentType, Integer> defaults = new EnumMap<>(AgentType.class);
        defaults.put(AgentType.HIRING_MANAGER, 22);
        defaults.put(AgentType.TECHNICAL_LEAD, 22);
        defaults.put(AgentType.ATS_GATEKEEPER, 18);
        defaults.put(AgentType.RECRUITER, 12);
        defaults.put(AgentType.COMPETITIVE_BENCHMARK, 12);
        defaults.put(AgentType.CEO, 8);
        defaults.put(AgentType.HR, 6);
        return defaults;
    }

    public int getMaxConcurrentAgents() {
        return maxConcurrentAgents;
    }

    public void setMaxConcurrentAgents(int maxConcurrentAgents) {
        this.maxConcurrentAgents = maxConcurrentAgents;
    }

    public int getAgentTimeoutSeconds() {
        return agentTimeoutSeconds;
    }

    public void setAgentTimeoutSeconds(int agentTimeoutSeconds) {
        this.agentTimeoutSeconds = agentTimeoutSeconds;
    }

    public int getMinimumQuorum() {
        return minimumQuorum;
    }

    public void setMinimumQuorum(int minimumQuorum) {
        this.minimumQuorum = minimumQuorum;
    }

    public int getDisagreementSpreadThreshold() {
        return disagreementSpreadThreshold;
    }

    public void setDisagreementSpreadThreshold(int disagreementSpreadThreshold) {
        this.disagreementSpreadThreshold = disagreementSpreadThreshold;
    }

    public int getPerspectiveDivergenceThreshold() {
        return perspectiveDivergenceThreshold;
    }

    public void setPerspectiveDivergenceThreshold(int perspectiveDivergenceThreshold) {
        this.perspectiveDivergenceThreshold = perspectiveDivergenceThreshold;
    }

    public double getAtsStructuralWeight() {
        return atsStructuralWeight;
    }

    public void setAtsStructuralWeight(double atsStructuralWeight) {
        this.atsStructuralWeight = atsStructuralWeight;
    }

    public double getAtsSemanticWeight() {
        return atsSemanticWeight;
    }

    public void setAtsSemanticWeight(double atsSemanticWeight) {
        this.atsSemanticWeight = atsSemanticWeight;
    }

    public Set<AgentType> getCriticalAgents() {
        return criticalAgents;
    }

    public void setCriticalAgents(Set<AgentType> criticalAgents) {
        this.criticalAgents = criticalAgents;
    }

    public Map<AgentType, Integer> getWeights() {
        return weights;
    }

    public void setWeights(Map<AgentType, Integer> weights) {
        this.weights = weights;
    }

    public boolean isCritical(AgentType agentType) {
        return criticalAgents != null && criticalAgents.contains(agentType);
    }

    public int getWeightFor(AgentType agentType) {
        return weights.getOrDefault(agentType, 0);
    }

    public StaleReaperConfig getStaleReaper() {
        return staleReaper;
    }

    public void setStaleReaper(StaleReaperConfig staleReaper) {
        this.staleReaper = staleReaper != null ? staleReaper : new StaleReaperConfig();
    }

    public static class StaleReaperConfig {
        private boolean enabled = true;
        private boolean schedulingEnabled = true;
        private long intervalMs = 60_000L;
        private int staleTimeoutMinutes = 10;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isSchedulingEnabled() {
            return schedulingEnabled;
        }

        public void setSchedulingEnabled(boolean schedulingEnabled) {
            this.schedulingEnabled = schedulingEnabled;
        }

        public long getIntervalMs() {
            return intervalMs;
        }

        public void setIntervalMs(long intervalMs) {
            this.intervalMs = intervalMs;
        }

        public int getStaleTimeoutMinutes() {
            return staleTimeoutMinutes;
        }

        public void setStaleTimeoutMinutes(int staleTimeoutMinutes) {
            this.staleTimeoutMinutes = staleTimeoutMinutes;
        }
    }
}
