package com.hirelens.ai;

public record AiExecutionMetadata(
        String provider,
        String modelName,
        String promptVersion,
        long latencyMs,
        Integer promptTokens,
        Integer completionTokens,
        Integer totalTokens,
        int attempts,
        String status) {
}
