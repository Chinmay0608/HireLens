package com.hirelens.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.ai.AiException.AiFailureReason;
import com.hirelens.ai.ModelCircuitBreaker.Permission;
import com.hirelens.common.context.OwnerContext;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class GeminiAiGateway implements AiGateway {

    private static final Logger log = LoggerFactory.getLogger(GeminiAiGateway.class);
    private static final String PROVIDER_NAME = "google-gemini";
    private static final long MIN_ATTEMPT_BUDGET_MS = 50L;

    private final ChatClient chatClient;
    private final AiProperties properties;
    private final ObjectMapper objectMapper;
    private final ExecutorService aiCallExecutor;
    private final AiUsageLogRepository usageLogRepository;
    private final OwnerContext ownerContext;
    private final ModelCircuitBreaker circuitBreaker;

    public GeminiAiGateway(
            ChatClient chatClient,
            AiProperties properties,
            ObjectMapper objectMapper,
            @Qualifier("aiCallExecutor") ExecutorService aiCallExecutor,
            AiUsageLogRepository usageLogRepository,
            OwnerContext ownerContext) {
        this(
                chatClient,
                properties,
                objectMapper,
                aiCallExecutor,
                usageLogRepository,
                ownerContext,
                new ModelCircuitBreaker(properties, Clock.systemUTC()));
    }

    @Autowired
    public GeminiAiGateway(
            ChatClient chatClient,
            AiProperties properties,
            ObjectMapper objectMapper,
            @Qualifier("aiCallExecutor") ExecutorService aiCallExecutor,
            AiUsageLogRepository usageLogRepository,
            OwnerContext ownerContext,
            ModelCircuitBreaker circuitBreaker) {
        this.chatClient = chatClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.aiCallExecutor = aiCallExecutor;
        this.usageLogRepository = usageLogRepository;
        this.ownerContext = ownerContext;
        this.circuitBreaker = circuitBreaker != null
                ? circuitBreaker
                : new ModelCircuitBreaker(properties, Clock.systemUTC());
    }

    @Override
    public <T> AiResponse<T> executeStructured(AiRequest request, Class<T> responseType) {
        if (!properties.isApiKeyConfigured()) {
            log.error("AI request rejected because GEMINI_API_KEY is not configured on the backend.");
            throw new AiException(
                    AiFailureReason.NOT_CONFIGURED,
                    "AI analysis service is temporarily unconfigured. Contact the administrator.",
                    false);
        }

        List<String> candidateModels = buildCandidateModels(request);
        String primaryModel = candidateModels.get(0);
        double temperature = request.temperatureOverride() != null
                ? request.temperatureOverride()
                : properties.getTemperature();
        int maxTokens = request.maxOutputTokensOverride() != null
                ? request.maxOutputTokensOverride()
                : properties.getMaxOutputTokens();

        BeanOutputConverter<T> converter = new BeanOutputConverter<>(responseType);
        String systemWithFormat = request.systemPrompt()
                + "\n\nRespond ONLY with a single valid JSON object adhering strictly to this schema:\n"
                + converter.getFormat();

        long effectiveDeadlineMs = resolveEffectiveDeadlineMs(request);
        long perRequestTimeoutMs = Math.max(1L, TimeUnit.SECONDS.toMillis(properties.getRequestTimeoutSeconds()));
        long overallStartNanos = System.nanoTime();
        long deadlineNanos = overallStartNanos + TimeUnit.MILLISECONDS.toNanos(effectiveDeadlineMs);

        int totalAttempts = 0;
        int skippedByCircuitBreaker = 0;
        String lastAttemptedModel = primaryModel;
        AiException lastFailure = null;

        outer:
        for (int modelIdx = 0; modelIdx < candidateModels.size(); modelIdx++) {
            String candidateModel = candidateModels.get(modelIdx);
            boolean hasNextFallback = modelIdx < candidateModels.size() - 1;
            int maxAttemptsForModel = hasNextFallback
                    ? Math.max(1, Math.min(properties.getMaxRetries() + 1, 2))
                    : Math.max(1, properties.getMaxRetries() + 1);

            GoogleGenAiChatOptions options = GoogleGenAiChatOptions.builder()
                    .model(candidateModel)
                    .temperature(temperature)
                    .maxOutputTokens(maxTokens)
                    .responseMimeType("application/json")
                    .build();

            for (int attemptOnModel = 1; attemptOnModel <= maxAttemptsForModel; attemptOnModel++) {
                long remainingMs = remainingDeadlineMs(deadlineNanos);
                if (remainingMs < MIN_ATTEMPT_BUDGET_MS) {
                    log.warn(
                            "AI overall deadline reached before attempt agent={} model={} elapsedMs={} deadlineMs={}",
                            request.agentName(),
                            candidateModel,
                            elapsedMs(overallStartNanos),
                            effectiveDeadlineMs);
                    if (lastFailure == null) {
                        lastFailure = new AiException(
                                AiFailureReason.TIMEOUT,
                                "AI request exceeded overall deadline of " + (effectiveDeadlineMs / 1000L) + " seconds.",
                                false);
                    }
                    break outer;
                }

                Permission permission = circuitBreaker.tryAcquire(candidateModel);
                if (!permission.isPermitted()) {
                    skippedByCircuitBreaker++;
                    log.info(
                            "Skipping AI model due to circuit breaker agent={} model={} permission={}",
                            request.agentName(),
                            candidateModel,
                            permission);
                    break;
                }

                totalAttempts++;
                lastAttemptedModel = candidateModel;
                boolean canRetryOrFailover = hasNextFallback || attemptOnModel < maxAttemptsForModel;
                long attemptCapMs = perRequestTimeoutMs;
                if (canRetryOrFailover && perRequestTimeoutMs >= effectiveDeadlineMs) {
                    attemptCapMs = Math.max(500L, (effectiveDeadlineMs * 2L) / 3L);
                }
                long attemptTimeoutMs = Math.max(1L, Math.min(attemptCapMs, remainingMs));

                boolean outcomeRecorded = false;
                try {
                    ChatResponse chatResponse =
                            invokeWithTimeout(systemWithFormat, request.userPrompt(), options, attemptTimeoutMs);
                    long latencyMs = elapsedMs(overallStartNanos);

                    String rawContent = extractRawContent(chatResponse);
                    T parsed = parseJsonStrictly(rawContent, responseType);

                    circuitBreaker.recordSuccess(candidateModel, permission);
                    outcomeRecorded = true;

                    UsageMetrics usage = extractUsageMetrics(chatResponse, candidateModel);
                    AiExecutionMetadata metadata = new AiExecutionMetadata(
                            PROVIDER_NAME,
                            usage.modelName(),
                            request.promptVersion(),
                            latencyMs,
                            usage.promptTokens(),
                            usage.completionTokens(),
                            usage.totalTokens(),
                            totalAttempts,
                            "SUCCESS");

                    boolean fallbackUsed = !candidateModel.equals(primaryModel);
                    log.info(
                            "AI call succeeded agent={} model={} fallbackUsed={} latencyMs={} promptTokens={} completionTokens={} totalTokens={} attempts={}",
                            request.agentName(),
                            metadata.modelName(),
                            fallbackUsed,
                            metadata.latencyMs(),
                            metadata.promptTokens(),
                            metadata.completionTokens(),
                            metadata.totalTokens(),
                            totalAttempts);

                    persistUsageSafely(request, metadata, null);
                    return new AiResponse<>(parsed, metadata);
                } catch (Exception ex) {
                    AiException classified = classifyException(ex);
                    lastFailure = classified;

                    if (!classified.isRetryable()) {
                        circuitBreaker.releaseProbe(candidateModel, permission);
                        outcomeRecorded = true;
                        long latencyMs = elapsedMs(overallStartNanos);
                        log.warn(
                                "AI call failed permanently agent={} model={} reason={} attempts={} latencyMs={} causeClass={}",
                                request.agentName(),
                                candidateModel,
                                classified.getFailureReason(),
                                totalAttempts,
                                latencyMs,
                                ex.getClass().getSimpleName());
                        persistUsageSafely(
                                request,
                                new AiExecutionMetadata(
                                        PROVIDER_NAME, candidateModel, request.promptVersion(),
                                        latencyMs, null, null, null, totalAttempts, "FAILED"),
                                classified.getFailureReason().name());
                        throw classified;
                    }

                    // Transient failure (503/502/500/429/TIMEOUT): record on this model's breaker
                    circuitBreaker.recordTransientFailure(candidateModel, permission);
                    outcomeRecorded = true;

                    // If this was a HALF_OPEN probe, the breaker re-opened; move directly to next fallback
                    if (permission == Permission.HALF_OPEN_PROBE) {
                        break;
                    }

                    // On timeout with a healthy fallback available, fail over immediately instead of burning another timeout on the same model
                    if (hasNextFallback && classified.getFailureReason() == AiFailureReason.TIMEOUT) {
                        log.info(
                                "AI primary model timed out; failing over to next configured model agent={} failedModel={} remainingMs={}",
                                request.agentName(),
                                candidateModel,
                                remainingDeadlineMs(deadlineNanos));
                        break;
                    }

                    if (attemptOnModel >= maxAttemptsForModel) {
                        if (hasNextFallback) {
                            log.info(
                                    "Exhausted retries on AI model; failing over agent={} failedModel={} reason={} remainingMs={}",
                                    request.agentName(),
                                    candidateModel,
                                    classified.getFailureReason(),
                                    remainingDeadlineMs(deadlineNanos));
                        }
                        break;
                    }

                    // Check deadline budget before sleeping backoff so we never overrun the deadline
                    long backoffMs = computeBackoffMs(attemptOnModel);
                    long remBeforeSleep = remainingDeadlineMs(deadlineNanos);
                    if (remBeforeSleep <= backoffMs + MIN_ATTEMPT_BUDGET_MS) {
                        if (hasNextFallback && remBeforeSleep >= MIN_ATTEMPT_BUDGET_MS) {
                            log.info(
                                    "Insufficient deadline for backoff retry; failing over immediately agent={} failedModel={} remainingMs={}",
                                    request.agentName(),
                                    candidateModel,
                                    remBeforeSleep);
                            break;
                        }
                        log.warn(
                                "AI overall deadline budget insufficient for further retry agent={} model={} remainingMs={} backoffMs={}",
                                request.agentName(),
                                candidateModel,
                                remBeforeSleep,
                                backoffMs);
                        break outer;
                    }

                    if (!sleepBackoff(backoffMs, attemptOnModel + 1, request.agentName(), candidateModel, classified.getFailureReason())) {
                        AiException interrupted = new AiException(
                                AiFailureReason.TRANSIENT_FAILURE,
                                "AI retry backoff was interrupted.",
                                false);
                        persistFailureAndThrow(request, candidateModel, overallStartNanos, totalAttempts, interrupted);
                    }
                } finally {
                    if (!outcomeRecorded) {
                        circuitBreaker.releaseProbe(candidateModel, permission);
                    }
                }
            }
        }

        if (totalAttempts == 0 && skippedByCircuitBreaker > 0) {
            AiException circuitOpenEx = new AiException(
                    AiFailureReason.TRANSIENT_FAILURE,
                    "All configured Gemini models are temporarily unavailable (circuit breaker open). Please retry shortly.",
                    false);
            persistFailureAndThrow(request, primaryModel, overallStartNanos, 0, circuitOpenEx);
        }

        AiException finalFailure = lastFailure != null
                ? lastFailure
                : new AiException(
                        AiFailureReason.TIMEOUT,
                        "AI request exceeded overall deadline of " + (effectiveDeadlineMs / 1000L) + " seconds.",
                        false);
        persistFailureAndThrow(request, lastAttemptedModel, overallStartNanos, totalAttempts, finalFailure);
        throw finalFailure; // unreachable
    }

    private void persistFailureAndThrow(
            AiRequest request,
            String modelName,
            long overallStartNanos,
            int totalAttempts,
            AiException failure) {
        long latencyMs = elapsedMs(overallStartNanos);
        log.warn(
                "AI call failed agent={} model={} reason={} retryable={} attempts={} latencyMs={}",
                request.agentName(),
                modelName,
                failure.getFailureReason(),
                failure.isRetryable(),
                totalAttempts,
                latencyMs);
        persistUsageSafely(
                request,
                new AiExecutionMetadata(
                        PROVIDER_NAME, modelName, request.promptVersion(),
                        latencyMs, null, null, null, totalAttempts, "FAILED"),
                failure.getFailureReason().name());
        throw failure;
    }

    private List<String> buildCandidateModels(AiRequest request) {
        String primary = StringUtils.hasText(request.modelOverride())
                ? request.modelOverride().trim()
                : properties.getDefaultModel().trim();
        Set<String> ordered = new LinkedHashSet<>();
        ordered.add(primary);
        ordered.addAll(properties.getFallbackModelList());
        return new ArrayList<>(ordered);
    }

    private long resolveEffectiveDeadlineMs(AiRequest request) {
        long baseSeconds = Math.max(1, properties.getTotalRequestDeadlineSeconds());
        long effectiveSeconds = baseSeconds;
        if (request.deadlineSecondsOverride() != null && request.deadlineSecondsOverride() > 0) {
            effectiveSeconds = Math.min(request.deadlineSecondsOverride(), baseSeconds);
        }
        return TimeUnit.SECONDS.toMillis(effectiveSeconds);
    }

    private long remainingDeadlineMs(long deadlineNanos) {
        return TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime());
    }

    private long elapsedMs(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }

    private ChatResponse invokeWithTimeout(
            String systemPrompt,
            String userPrompt,
            GoogleGenAiChatOptions options,
            long timeoutMs) throws Exception {
        Future<ChatResponse> future = aiCallExecutor.submit(() -> chatClient.prompt()
                .system(systemPrompt)
                .user(userPrompt)
                .options(options)
                .call()
                .chatResponse());

        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            future.cancel(true);
            throw new AiException(
                    AiFailureReason.TIMEOUT,
                    "AI provider did not respond within " + Math.max(1L, Math.round(timeoutMs / 1000.0)) + " seconds.",
                    true,
                    ex);
        } catch (InterruptedException ex) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new AiException(
                    AiFailureReason.TRANSIENT_FAILURE,
                    "AI execution thread was interrupted.",
                    false,
                    ex);
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof Exception causeException) {
                throw causeException;
            }
            throw new AiException(
                    AiFailureReason.PROVIDER_ERROR,
                    "Unexpected AI execution error.",
                    false,
                    cause);
        }
    }

    private String extractRawContent(ChatResponse response) {
        if (response == null
                || response.getResult() == null
                || response.getResult().getOutput() == null
                || !StringUtils.hasText(response.getResult().getOutput().getText())) {
            throw new AiException(
                    AiFailureReason.MALFORMED_OUTPUT,
                    "AI provider returned an empty response body.",
                    false);
        }
        return response.getResult().getOutput().getText();
    }

    <T> T parseJsonStrictly(String rawContent, Class<T> responseType) {
        String cleaned = stripCodeFences(rawContent);
        try {
            T parsed = objectMapper.readValue(cleaned, responseType);
            if (parsed == null) {
                throw new AiException(
                        AiFailureReason.MALFORMED_OUTPUT,
                        "AI provider returned null JSON payload.",
                        false);
            }
            return parsed;
        } catch (JsonProcessingException ex) {
            throw new AiException(
                    AiFailureReason.MALFORMED_OUTPUT,
                    "AI provider returned malformed JSON that did not match the expected schema.",
                    false,
                    ex);
        }
    }

    private String stripCodeFences(String raw) {
        String trimmed = raw.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }

    AiException classifyException(Throwable ex) {
        if (ex instanceof AiException aiEx) {
            return aiEx;
        }
        String combinedMessage = collectMessageChain(ex).toLowerCase(Locale.ROOT);

        if (ex instanceof SocketTimeoutException || combinedMessage.contains("timed out")
                || combinedMessage.contains("timeout")) {
            return new AiException(
                    AiFailureReason.TIMEOUT,
                    "AI provider request timed out. Please retry shortly.",
                    true,
                    ex);
        }
        if (combinedMessage.contains("429") || combinedMessage.contains("rate limit")
                || combinedMessage.contains("too many requests")
                || combinedMessage.contains("resource_exhausted")) {
            boolean quotaExhausted = combinedMessage.contains("quota")
                    && (combinedMessage.contains("daily") || combinedMessage.contains("billing")
                            || combinedMessage.contains("exceeded your current quota"));
            return new AiException(
                    quotaExhausted ? AiFailureReason.QUOTA_EXCEEDED : AiFailureReason.RATE_LIMITED,
                    quotaExhausted
                            ? "AI service quota has been exhausted. Please try again later."
                            : "AI service rate limit reached. Please retry shortly.",
                    !quotaExhausted,
                    ex);
        }
        if (combinedMessage.contains("401") || combinedMessage.contains("403")
                || combinedMessage.contains("api key not valid")
                || combinedMessage.contains("invalid api key")
                || combinedMessage.contains("permission_denied")) {
            return new AiException(
                    AiFailureReason.PROVIDER_ERROR,
                    "AI provider rejected server credentials. Please contact support.",
                    false,
                    ex);
        }
        if (combinedMessage.contains("400") || combinedMessage.contains("invalid_argument")
                || combinedMessage.contains("bad request")) {
            return new AiException(
                    AiFailureReason.PROVIDER_ERROR,
                    "AI provider rejected the request as malformed or invalid.",
                    false,
                    ex);
        }
        if ((combinedMessage.contains("404") || combinedMessage.contains("not_found")
                || combinedMessage.contains("not supported")) && combinedMessage.contains("model")) {
            return new AiException(
                    AiFailureReason.PROVIDER_ERROR,
                    "Configured AI model is currently unavailable. Please contact support.",
                    false,
                    ex);
        }
        if (combinedMessage.contains("503") || combinedMessage.contains("502")
                || combinedMessage.contains("500") || combinedMessage.contains("unavailable")
                || combinedMessage.contains("overloaded") || ex instanceof IOException) {
            return new AiException(
                    AiFailureReason.TRANSIENT_FAILURE,
                    "Gemini API is temporarily unavailable. Please retry shortly.",
                    true,
                    ex);
        }
        return new AiException(
                AiFailureReason.PROVIDER_ERROR,
                "AI analysis failed due to an upstream provider error.",
                false,
                ex);
    }

    private String collectMessageChain(Throwable ex) {
        StringBuilder sb = new StringBuilder();
        Throwable current = ex;
        int depth = 0;
        while (current != null && depth < 6) {
            if (current.getMessage() != null) {
                sb.append(' ').append(current.getMessage());
            }
            current = current.getCause();
            depth++;
        }
        return sb.toString();
    }

    private UsageMetrics extractUsageMetrics(ChatResponse response, String actualRequestedModel) {
        String modelName = actualRequestedModel;
        Integer promptTokens = null;
        Integer completionTokens = null;
        Integer totalTokens = null;

        ChatResponseMetadata meta = response.getMetadata();
        if (meta != null) {
            if (StringUtils.hasText(meta.getModel())) {
                modelName = meta.getModel();
            }
            Usage usage = meta.getUsage();
            if (usage != null) {
                promptTokens = usage.getPromptTokens();
                completionTokens = usage.getCompletionTokens();
                totalTokens = usage.getTotalTokens();
            }
        }
        return new UsageMetrics(modelName, promptTokens, completionTokens, totalTokens);
    }

    private long computeBackoffMs(int attemptOnModel) {
        long base = Math.max(0L, properties.getInitialRetryBackoffMs());
        long max = Math.max(base, properties.getMaxRetryBackoffMs());
        long exponential = base * (1L << Math.min(Math.max(0, attemptOnModel - 1), 5));
        long bounded = Math.min(exponential, max);
        long jitter = bounded > 0 ? ThreadLocalRandom.current().nextLong(0, Math.max(1L, bounded / 4)) : 0L;
        return bounded + jitter;
    }

    private boolean sleepBackoff(
            long delayMs, int nextAttempt, String agentName, String model, AiFailureReason reason) {
        if (delayMs <= 0L) {
            return true;
        }
        log.info(
                "Retrying AI call agent={} model={} nextAttempt={} reason={} backoffMs={}",
                agentName,
                model,
                nextAttempt,
                reason,
                delayMs);
        try {
            Thread.sleep(delayMs);
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private void persistUsageSafely(AiRequest request, AiExecutionMetadata metadata, String errorCode) {
        try {
            String resumeId = org.slf4j.MDC.get("resumeId");
            usageLogRepository.save(new AiUsageLog(
                    ownerContext.getCurrentOwnerId(),
                    resumeId,
                    request.agentName(),
                    metadata.provider(),
                    metadata.modelName(),
                    metadata.promptVersion(),
                    metadata.latencyMs(),
                    metadata.promptTokens(),
                    metadata.completionTokens(),
                    metadata.totalTokens(),
                    metadata.attempts(),
                    metadata.status(),
                    errorCode));
        } catch (Exception ex) {
            log.debug("Skipped persisting AI usage telemetry: {}", ex.getMessage());
        }
    }

    private record UsageMetrics(
            String modelName,
            Integer promptTokens,
            Integer completionTokens,
            Integer totalTokens) {
    }
}
