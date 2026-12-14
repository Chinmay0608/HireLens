package com.hirelens.analysis.dto;

import com.hirelens.agent.core.AgentType;
import com.hirelens.analysis.model.AgentExecutionRecord;

public record AgentResultResponse(
        String analysisId,
        AgentType agentType,
        AgentExecutionRecord execution,
        Object report) {
}
