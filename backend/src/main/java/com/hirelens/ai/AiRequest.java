package com.hirelens.ai;

public record AiRequest(
        String agentName,
        String promptVersion,
        String systemPrompt,
        String userPrompt,
        String modelOverride,
        Double temperatureOverride,
        Integer maxOutputTokensOverride,
        boolean jsonOutputExpected,
        Integer deadlineSecondsOverride) {

    public AiRequest(
            String agentName,
            String promptVersion,
            String systemPrompt,
            String userPrompt,
            String modelOverride,
            Double temperatureOverride,
            Integer maxOutputTokensOverride,
            boolean jsonOutputExpected) {
        this(
                agentName,
                promptVersion,
                systemPrompt,
                userPrompt,
                modelOverride,
                temperatureOverride,
                maxOutputTokensOverride,
                jsonOutputExpected,
                null);
    }

    public static AiRequest structured(
            String agentName,
            String promptVersion,
            String systemPrompt,
            String userPrompt) {
        return new AiRequest(agentName, promptVersion, systemPrompt, userPrompt, null, null, null, true, null);
    }

    public static AiRequest structuredWithDeadline(
            String agentName,
            String promptVersion,
            String systemPrompt,
            String userPrompt,
            Integer deadlineSecondsOverride) {
        return new AiRequest(
                agentName, promptVersion, systemPrompt, userPrompt, null, null, null, true, deadlineSecondsOverride);
    }
}
