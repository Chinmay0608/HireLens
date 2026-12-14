package com.hirelens.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.ai.AiException.AiFailureReason;
import com.hirelens.ai.ModelCircuitBreaker.State;
import com.hirelens.ai.ModelCircuitBreakerTest.MutableClock;
import com.hirelens.common.context.LocalSingleUserOwnerContext;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;

class GeminiAiGatewayTest {

    private ChatClient chatClient;
    private AiProperties properties;
    private AiUsageLogRepository usageLogRepository;
    private ExecutorService executor;
    private MutableClock clock;
    private ModelCircuitBreaker circuitBreaker;
    private GeminiAiGateway gateway;

    record SamplePayload(String verdict, int score) {}

    @BeforeEach
    void setUp() {
        chatClient = mock(ChatClient.class);
        properties = new AiProperties();
        properties.setApiKey("test-api-key");
        properties.setDefaultModel("gemini-primary");
        properties.setFallbackModels("");
        properties.setMaxRetries(2);
        properties.setInitialRetryBackoffMs(10);
        properties.setMaxRetryBackoffMs(30);
        properties.setRequestTimeoutSeconds(5);
        properties.setTotalRequestDeadlineSeconds(10);
        properties.getCircuitBreaker().setEnabled(true);
        properties.getCircuitBreaker().setFailureThreshold(3);
        properties.getCircuitBreaker().setOpenSeconds(30);
        properties.getCircuitBreaker().setHalfOpenMaxProbes(1);

        usageLogRepository = mock(AiUsageLogRepository.class);
        executor = Executors.newVirtualThreadPerTaskExecutor();
        clock = new MutableClock(Instant.parse("2026-12-03T15:00:00Z"));
        circuitBreaker = new ModelCircuitBreaker(properties, clock);
        gateway = new GeminiAiGateway(
                chatClient,
                properties,
                new ObjectMapper(),
                executor,
                usageLogRepository,
                new LocalSingleUserOwnerContext("local-default-user"),
                circuitBreaker);
    }

    @AfterEach
    void tearDown() {
        executor.close();
    }

    @Test
    void fallbackModelsDefaultToEmptyString() {
        AiProperties fresh = new AiProperties();
        assertThat(fresh.getFallbackModels()).isEmpty();
        assertThat(fresh.getFallbackModelList()).isEmpty();
    }

    @Test
    void rejectsWhenApiKeyIsNotConfigured() {
        properties.setApiKey("");

        AiRequest request = AiRequest.structured("ATS_GATEKEEPER", "v1", "sys", "user");
        assertThatThrownBy(() -> gateway.executeStructured(request, SamplePayload.class))
                .isInstanceOf(AiException.class)
                .extracting(ex -> ((AiException) ex).getFailureReason())
                .isEqualTo(AiFailureReason.NOT_CONFIGURED);
    }

    @Test
    void primaryModelSucceedsAndRecordsActualModelInMetadataAndUsageLog() {
        stubChatClientByModel(model -> validResponse(model, "STRONG_FIT", 91, 100, 40));

        AiResponse<SamplePayload> result = gateway.executeStructured(
                AiRequest.structured("ATS_GATEKEEPER", "v1", "sys", "user"),
                SamplePayload.class);

        assertThat(result.data().verdict()).isEqualTo("STRONG_FIT");
        assertThat(result.data().score()).isEqualTo(91);
        assertThat(result.metadata().modelName()).isEqualTo("gemini-primary");
        assertThat(result.metadata().attempts()).isEqualTo(1);
        assertThat(result.metadata().status()).isEqualTo("SUCCESS");

        ArgumentCaptor<AiUsageLog> logCaptor = ArgumentCaptor.forClass(AiUsageLog.class);
        verify(usageLogRepository, times(1)).save(logCaptor.capture());
        assertThat(logCaptor.getValue().getModelName()).isEqualTo("gemini-primary");
        assertThat(logCaptor.getValue().getStatus()).isEqualTo("SUCCESS");
    }

    @Test
    void retriesTransientRateLimitAndSucceedsWithTelemetry() {
        ChatClient.ChatClientRequestSpec requestSpec = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec callSpec = mock(ChatClient.CallResponseSpec.class);

        when(chatClient.prompt()).thenReturn(requestSpec);
        when(requestSpec.system(anyString())).thenReturn(requestSpec);
        when(requestSpec.user(anyString())).thenReturn(requestSpec);
        when(requestSpec.options(any(ChatOptions.class))).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callSpec);

        ChatResponseMetadata meta = ChatResponseMetadata.builder()
                .model("gemini-primary")
                .usage(new DefaultUsage(120, 45, 165))
                .build();
        ChatResponse valid = new ChatResponse(
                List.of(new Generation(new AssistantMessage("{\"verdict\":\"STRONG_FIT\",\"score\":88}"))),
                meta);

        when(callSpec.chatResponse())
                .thenThrow(new RuntimeException("429 Too Many Requests: transient rate limit"))
                .thenReturn(valid);

        AiResponse<SamplePayload> result = gateway.executeStructured(
                AiRequest.structured("ATS_GATEKEEPER", "v1", "sys", "user"),
                SamplePayload.class);

        assertThat(result.data().verdict()).isEqualTo("STRONG_FIT");
        assertThat(result.data().score()).isEqualTo(88);
        assertThat(result.metadata().attempts()).isEqualTo(2);
        assertThat(result.metadata().totalTokens()).isEqualTo(165);
        assertThat(result.metadata().status()).isEqualTo("SUCCESS");
        verify(callSpec, times(2)).chatResponse();
        verify(usageLogRepository, times(1)).save(any(AiUsageLog.class));
    }

    @Test
    void primaryReturns503AndConfiguredFallbackSucceedsWithActualModelRecorded() {
        properties.setFallbackModels("gemini-fallback-a, gemini-fallback-b");
        List<String> attemptedModels = Collections.synchronizedList(new ArrayList<>());

        stubChatClientByModel(model -> {
            attemptedModels.add(model);
            if ("gemini-primary".equals(model)) {
                throw new RuntimeException("503 Service Unavailable: high demand");
            }
            return validResponse(model, "GOOD_MATCH", 82, 110, 50);
        });

        AiResponse<SamplePayload> result = gateway.executeStructured(
                AiRequest.structured("RECRUITER", "v1", "sys", "user"),
                SamplePayload.class);

        assertThat(result.data().verdict()).isEqualTo("GOOD_MATCH");
        assertThat(result.metadata().modelName()).isEqualTo("gemini-fallback-a");
        assertThat(result.metadata().status()).isEqualTo("SUCCESS");
        // Bounded retry on primary (max 2 attempts when fallback exists) then fallback succeeds on attempt 3
        assertThat(attemptedModels).containsExactly("gemini-primary", "gemini-primary", "gemini-fallback-a");
        assertThat(result.metadata().attempts()).isEqualTo(3);

        ArgumentCaptor<AiUsageLog> logCaptor = ArgumentCaptor.forClass(AiUsageLog.class);
        verify(usageLogRepository, times(1)).save(logCaptor.capture());
        assertThat(logCaptor.getValue().getModelName()).isEqualTo("gemini-fallback-a");
        assertThat(logCaptor.getValue().getAttempts()).isEqualTo(3);
    }

    @Test
    void primaryTimesOutAndFallbackSucceedsWithinSharedDeadline() {
        properties.setFallbackModels("gemini-fallback-fast");
        properties.setRequestTimeoutSeconds(1);
        properties.setTotalRequestDeadlineSeconds(3);
        List<String> attemptedModels = Collections.synchronizedList(new ArrayList<>());

        stubChatClientByModel(model -> {
            attemptedModels.add(model);
            if ("gemini-primary".equals(model)) {
                try {
                    Thread.sleep(2500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return validResponse(model, "LATE", 10, 10, 10);
            }
            return validResponse(model, "FALLBACK_OK", 86, 90, 35);
        });

        long startNanos = System.nanoTime();
        AiResponse<SamplePayload> result = gateway.executeStructured(
                AiRequest.structured("HIRING_MANAGER", "v1", "sys", "user"),
                SamplePayload.class);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

        assertThat(result.data().verdict()).isEqualTo("FALLBACK_OK");
        assertThat(result.metadata().modelName()).isEqualTo("gemini-fallback-fast");
        // Primary timed out once and failed over immediately without burning a second timeout on primary
        assertThat(attemptedModels).containsExactly("gemini-primary", "gemini-fallback-fast");
        assertThat(elapsedMs).isLessThan(3000L);
    }

    @Test
    void allConfiguredModelsFailAndPersistsFailureTelemetry() {
        properties.setFallbackModels("gemini-fallback-a");
        properties.setMaxRetries(1);
        List<String> attemptedModels = Collections.synchronizedList(new ArrayList<>());

        stubChatClientByModel(model -> {
            attemptedModels.add(model);
            throw new RuntimeException("503 Service Unavailable");
        });

        assertThatThrownBy(() -> gateway.executeStructured(
                        AiRequest.structured("TECHNICAL_LEAD", "v1", "sys", "user"),
                        SamplePayload.class))
                .isInstanceOf(AiException.class)
                .extracting(ex -> ((AiException) ex).getFailureReason())
                .isEqualTo(AiFailureReason.TRANSIENT_FAILURE);

        assertThat(attemptedModels).containsExactly(
                "gemini-primary", "gemini-primary", "gemini-fallback-a", "gemini-fallback-a");

        ArgumentCaptor<AiUsageLog> logCaptor = ArgumentCaptor.forClass(AiUsageLog.class);
        verify(usageLogRepository, times(1)).save(logCaptor.capture());
        assertThat(logCaptor.getValue().getStatus()).isEqualTo("FAILED");
        assertThat(logCaptor.getValue().getErrorCode()).isEqualTo("TRANSIENT_FAILURE");
        assertThat(logCaptor.getValue().getModelName()).isEqualTo("gemini-fallback-a");
    }

    @Test
    void permanentErrorsFailFastWithoutPointlessRetriesOrFallback() {
        properties.setFallbackModels("gemini-fallback-a");
        AtomicInteger calls = new AtomicInteger();

        // 1. Invalid API key (401)
        stubChatClientByModel(model -> {
            calls.incrementAndGet();
            throw new RuntimeException("401 API key not valid");
        });
        assertThatThrownBy(() -> gateway.executeStructured(
                        AiRequest.structured("CEO", "v1", "sys", "user"), SamplePayload.class))
                .isInstanceOf(AiException.class)
                .satisfies(ex -> {
                    AiException ai = (AiException) ex;
                    assertThat(ai.getFailureReason()).isEqualTo(AiFailureReason.PROVIDER_ERROR);
                    assertThat(ai.isRetryable()).isFalse();
                });
        assertThat(calls.get()).isEqualTo(1);

        // 2. Malformed request (400)
        calls.set(0);
        stubChatClientByModel(model -> {
            calls.incrementAndGet();
            throw new RuntimeException("400 INVALID_ARGUMENT: malformed request");
        });
        assertThatThrownBy(() -> gateway.executeStructured(
                        AiRequest.structured("CEO", "v1", "sys", "user"), SamplePayload.class))
                .isInstanceOf(AiException.class)
                .extracting(ex -> ((AiException) ex).getFailureReason())
                .isEqualTo(AiFailureReason.PROVIDER_ERROR);
        assertThat(calls.get()).isEqualTo(1);

        // 3. Unsupported model (404)
        calls.set(0);
        stubChatClientByModel(model -> {
            calls.incrementAndGet();
            throw new RuntimeException("404 NOT_FOUND: model not supported");
        });
        assertThatThrownBy(() -> gateway.executeStructured(
                        AiRequest.structured("CEO", "v1", "sys", "user"), SamplePayload.class))
                .isInstanceOf(AiException.class)
                .extracting(ex -> ((AiException) ex).getFailureReason())
                .isEqualTo(AiFailureReason.PROVIDER_ERROR);
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void openCircuitBreakerSkipsPrimaryAndRecoversViaHalfOpenProbe() {
        properties.setFallbackModels("gemini-fallback-a");
        properties.getCircuitBreaker().setFailureThreshold(2);
        properties.getCircuitBreaker().setOpenSeconds(30);

        // Trip primary breaker to OPEN (2 consecutive 503s)
        List<String> calls = Collections.synchronizedList(new ArrayList<>());
        stubChatClientByModel(model -> {
            calls.add(model);
            if ("gemini-primary".equals(model)) {
                throw new RuntimeException("503 overloaded");
            }
            return validResponse(model, "FALLBACK_USED", 80, 60, 20);
        });

        AiResponse<SamplePayload> first = gateway.executeStructured(
                AiRequest.structured("HR", "v1", "sys", "user"), SamplePayload.class);
        assertThat(first.metadata().modelName()).isEqualTo("gemini-fallback-a");
        assertThat(circuitBreaker.getState("gemini-primary")).isEqualTo(State.OPEN);

        // Second request skips OPEN primary completely (0 calls to primary)
        calls.clear();
        AiResponse<SamplePayload> second = gateway.executeStructured(
                AiRequest.structured("HR", "v1", "sys", "user"), SamplePayload.class);
        assertThat(second.metadata().modelName()).isEqualTo("gemini-fallback-a");
        assertThat(calls).containsExactly("gemini-fallback-a");

        // Advance clock past cooldown -> primary enters HALF_OPEN and recovers to CLOSED on success
        clock.advanceSeconds(31);
        calls.clear();
        stubChatClientByModel(model -> {
            calls.add(model);
            return validResponse(model, "PRIMARY_RECOVERED", 92, 80, 30);
        });

        AiResponse<SamplePayload> third = gateway.executeStructured(
                AiRequest.structured("HR", "v1", "sys", "user"), SamplePayload.class);
        assertThat(third.metadata().modelName()).isEqualTo("gemini-primary");
        assertThat(calls).containsExactly("gemini-primary");
        assertThat(circuitBreaker.getState("gemini-primary")).isEqualTo(State.CLOSED);
    }

    @Test
    void concurrentRequestsDuringHalfOpenLimitProbesToOneAndRouteOthersToFallback() throws Exception {
        properties.setFallbackModels("gemini-fallback-a");
        properties.getCircuitBreaker().setFailureThreshold(1);
        properties.getCircuitBreaker().setOpenSeconds(30);
        properties.getCircuitBreaker().setHalfOpenMaxProbes(1);

        // Trip primary breaker OPEN
        circuitBreaker.recordTransientFailure("gemini-primary", circuitBreaker.tryAcquire("gemini-primary"));
        assertThat(circuitBreaker.getState("gemini-primary")).isEqualTo(State.OPEN);
        clock.advanceSeconds(31);

        CountDownLatch primaryEntered = new CountDownLatch(1);
        CountDownLatch releasePrimary = new CountDownLatch(1);
        AtomicInteger primaryProbeCalls = new AtomicInteger();
        AtomicInteger fallbackCalls = new AtomicInteger();

        stubChatClientByModel(model -> {
            if ("gemini-primary".equals(model)) {
                primaryProbeCalls.incrementAndGet();
                primaryEntered.countDown();
                try {
                    releasePrimary.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return validResponse(model, "PRIMARY_OK", 90, 50, 20);
            }
            fallbackCalls.incrementAndGet();
            return validResponse(model, "FALLBACK_OK", 85, 50, 20);
        });

        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            Future<AiResponse<SamplePayload>> probeFuture = pool.submit(() ->
                    gateway.executeStructured(
                            AiRequest.structured("RECRUITER", "v1", "sys", "user"), SamplePayload.class));

            assertThat(primaryEntered.await(3, TimeUnit.SECONDS)).isTrue();

            // Launch 3 concurrent calls while primary HALF_OPEN probe is in flight
            List<Future<AiResponse<SamplePayload>>> concurrentFutures = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                concurrentFutures.add(pool.submit(() ->
                        gateway.executeStructured(
                                AiRequest.structured("RECRUITER", "v1", "sys", "user"), SamplePayload.class)));
            }

            for (Future<AiResponse<SamplePayload>> f : concurrentFutures) {
                AiResponse<SamplePayload> r = f.get(5, TimeUnit.SECONDS);
                assertThat(r.metadata().modelName()).isEqualTo("gemini-fallback-a");
            }

            releasePrimary.countDown();
            AiResponse<SamplePayload> probeResult = probeFuture.get(5, TimeUnit.SECONDS);
            assertThat(probeResult.metadata().modelName()).isEqualTo("gemini-primary");
        }

        assertThat(primaryProbeCalls.get()).isEqualTo(1);
        assertThat(fallbackCalls.get()).isEqualTo(3);
        assertThat(circuitBreaker.getState("gemini-primary")).isEqualTo(State.CLOSED);
    }

    @Test
    void overallDeadlineCapsAttemptTimeoutAndPreventsBackoffOverrun() {
        // Case 1: Single slow call capped by shared deadline (1s) instead of per-request timeout (5s)
        properties.setRequestTimeoutSeconds(5);
        properties.setTotalRequestDeadlineSeconds(1);
        properties.setMaxRetries(2);
        properties.setInitialRetryBackoffMs(500);

        stubChatClientByModel(model -> {
            try {
                Thread.sleep(4000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return validResponse(model, "TOO_LATE", 1, 1, 1);
        });

        long start1 = System.nanoTime();
        assertThatThrownBy(() -> gateway.executeStructured(
                        AiRequest.structured("RESUME_FIXER", "v1", "sys", "user"), SamplePayload.class))
                .isInstanceOf(AiException.class)
                .extracting(ex -> ((AiException) ex).getFailureReason())
                .isEqualTo(AiFailureReason.TIMEOUT);
        long elapsed1Ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start1);
        assertThat(elapsed1Ms).isLessThan(1500L);

        // Case 2: Backoff would overrun remaining deadline -> stops immediately without sleeping backoff
        circuitBreaker.resetAll();
        properties.setTotalRequestDeadlineSeconds(1);
        properties.setInitialRetryBackoffMs(800);
        properties.setMaxRetryBackoffMs(1000);
        AtomicInteger attempts = new AtomicInteger();

        stubChatClientByModel(model -> {
            attempts.incrementAndGet();
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            throw new RuntimeException("503 temporarily unavailable");
        });

        long start2 = System.nanoTime();
        assertThatThrownBy(() -> gateway.executeStructured(
                        AiRequest.structuredWithDeadline("RESUME_FIXER", "v1", "sys", "user", 1),
                        SamplePayload.class))
                .isInstanceOf(AiException.class)
                .extracting(ex -> ((AiException) ex).getFailureReason())
                .isEqualTo(AiFailureReason.TRANSIENT_FAILURE);
        long elapsed2Ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start2);
        // Must NOT have slept 800ms backoff (300ms + 800ms = 1100ms > 1000ms deadline)
        assertThat(attempts.get()).isEqualTo(1);
        assertThat(elapsed2Ms).isLessThan(950L);
    }

    @Test
    void failsFastWithoutRetryingMalformedJson() {
        ChatClient.ChatClientRequestSpec requestSpec = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec callSpec = mock(ChatClient.CallResponseSpec.class);

        when(chatClient.prompt()).thenReturn(requestSpec);
        when(requestSpec.system(anyString())).thenReturn(requestSpec);
        when(requestSpec.user(anyString())).thenReturn(requestSpec);
        when(requestSpec.options(any(ChatOptions.class))).thenReturn(requestSpec);
        when(requestSpec.call()).thenReturn(callSpec);

        ChatResponse malformed = new ChatResponse(
                List.of(new Generation(new AssistantMessage("not valid json at all"))));
        when(callSpec.chatResponse()).thenReturn(malformed);

        AiRequest request = AiRequest.structured("ATS_GATEKEEPER", "v1", "sys", "user");
        assertThatThrownBy(() -> gateway.executeStructured(request, SamplePayload.class))
                .isInstanceOf(AiException.class)
                .extracting(ex -> ((AiException) ex).getFailureReason())
                .isEqualTo(AiFailureReason.MALFORMED_OUTPUT);

        verify(callSpec, times(1)).chatResponse();
        verify(usageLogRepository, times(1)).save(any(AiUsageLog.class));
    }

    @Test
    void classifiesRetryableAndNonRetryableProviderErrorsAccurately() {
        AiException timeout = gateway.classifyException(new SocketTimeoutException("read timed out"));
        assertThat(timeout.getFailureReason()).isEqualTo(AiFailureReason.TIMEOUT);
        assertThat(timeout.isRetryable()).isTrue();

        AiException rateLimit = gateway.classifyException(new RuntimeException("429 RESOURCE_EXHAUSTED"));
        assertThat(rateLimit.getFailureReason()).isEqualTo(AiFailureReason.RATE_LIMITED);
        assertThat(rateLimit.isRetryable()).isTrue();

        AiException dailyQuota = gateway.classifyException(
                new RuntimeException("429 exceeded your current quota for daily billing"));
        assertThat(dailyQuota.getFailureReason()).isEqualTo(AiFailureReason.QUOTA_EXCEEDED);
        assertThat(dailyQuota.isRetryable()).isFalse();

        AiException invalidKey = gateway.classifyException(new RuntimeException("401 API key not valid"));
        assertThat(invalidKey.getFailureReason()).isEqualTo(AiFailureReason.PROVIDER_ERROR);
        assertThat(invalidKey.isRetryable()).isFalse();

        AiException badRequest = gateway.classifyException(new RuntimeException("400 INVALID_ARGUMENT"));
        assertThat(badRequest.getFailureReason()).isEqualTo(AiFailureReason.PROVIDER_ERROR);
        assertThat(badRequest.isRetryable()).isFalse();

        AiException unsupportedModel = gateway.classifyException(new RuntimeException("404 model not found"));
        assertThat(unsupportedModel.getFailureReason()).isEqualTo(AiFailureReason.PROVIDER_ERROR);
        assertThat(unsupportedModel.isRetryable()).isFalse();

        AiException transientIo = gateway.classifyException(new IOException("503 service unavailable"));
        assertThat(transientIo.getFailureReason()).isEqualTo(AiFailureReason.TRANSIENT_FAILURE);
        assertThat(transientIo.isRetryable()).isTrue();
    }

    @Test
    void releasesHalfOpenProbeSlotWhenUncheckedErrorOccurs() {
        properties.getCircuitBreaker().setFailureThreshold(1);
        properties.getCircuitBreaker().setOpenSeconds(30);
        properties.getCircuitBreaker().setHalfOpenMaxProbes(1);

        // Trip breaker to OPEN and advance past cooldown so next call acquires HALF_OPEN_PROBE
        circuitBreaker.recordTransientFailure("gemini-primary", circuitBreaker.tryAcquire("gemini-primary"));
        assertThat(circuitBreaker.getState("gemini-primary")).isEqualTo(State.OPEN);
        clock.advanceSeconds(31);

        // 1. Synchronous Error thrown before Future creation bypasses catch(Exception) -> finally releases probe
        ExecutorService throwingExecutor = mock(ExecutorService.class);
        when(throwingExecutor.submit(any(java.util.concurrent.Callable.class)))
                .thenThrow(new AssertionError("simulated synchronous JVM error during half-open probe"));
        GeminiAiGateway errorGateway = new GeminiAiGateway(
                chatClient,
                properties,
                new ObjectMapper(),
                throwingExecutor,
                usageLogRepository,
                new LocalSingleUserOwnerContext("local-default-user"),
                circuitBreaker);

        assertThatThrownBy(() -> errorGateway.executeStructured(
                        AiRequest.structured("ATS_GATEKEEPER", "v1", "sys", "user"), SamplePayload.class))
                .isInstanceOf(AssertionError.class);

        // Probe slot MUST be released in finally so the breaker is not permanently stuck and allows a subsequent probe
        assertThat(circuitBreaker.activeHalfOpenProbeCount("gemini-primary")).isZero();
        assertThat(circuitBreaker.getState("gemini-primary")).isEqualTo(State.HALF_OPEN);
        assertThat(circuitBreaker.tryAcquire("gemini-primary"))
                .isEqualTo(ModelCircuitBreaker.Permission.HALF_OPEN_PROBE);
    }

    @Test
    void capsSingleAttemptTimeoutToLeaveFallbackHeadroomUnderTightFixerDeadline() {
        properties.setFallbackModels("gemini-fallback-fast");
        properties.setRequestTimeoutSeconds(30);
        properties.setTotalRequestDeadlineSeconds(60);
        List<String> attemptedModels = Collections.synchronizedList(new ArrayList<>());

        stubChatClientByModel(model -> {
            attemptedModels.add(model);
            if ("gemini-primary".equals(model)) {
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return validResponse(model, "LATE", 10, 10, 10);
            }
            return validResponse(model, "FALLBACK_FAST_OK", 88, 70, 30);
        });

        // Request deadline (2s) is shorter than per-attempt timeout (30s); proportional cap leaves headroom for fallback
        long startNanos = System.nanoTime();
        AiResponse<SamplePayload> result = gateway.executeStructured(
                AiRequest.structuredWithDeadline("RESUME_FIXER", "v1", "sys", "user", 2),
                SamplePayload.class);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

        assertThat(result.data().verdict()).isEqualTo("FALLBACK_FAST_OK");
        assertThat(result.metadata().modelName()).isEqualTo("gemini-fallback-fast");
        assertThat(attemptedModels).containsExactly("gemini-primary", "gemini-fallback-fast");
        assertThat(elapsedMs).isLessThan(2000L);
    }

    private void stubChatClientByModel(Function<String, ChatResponse> responder) {
        Map<ChatClient.ChatClientRequestSpec, String> modelPerSpec = new ConcurrentHashMap<>();
        when(chatClient.prompt()).thenAnswer(inv -> {
            ChatClient.ChatClientRequestSpec requestSpec = mock(ChatClient.ChatClientRequestSpec.class);
            ChatClient.CallResponseSpec callSpec = mock(ChatClient.CallResponseSpec.class);
            when(requestSpec.system(anyString())).thenReturn(requestSpec);
            when(requestSpec.user(anyString())).thenReturn(requestSpec);
            when(requestSpec.options(any(ChatOptions.class))).thenAnswer(optInv -> {
                ChatOptions opts = optInv.getArgument(0, ChatOptions.class);
                modelPerSpec.put(requestSpec, opts.getModel());
                return requestSpec;
            });
            when(requestSpec.call()).thenReturn(callSpec);
            when(callSpec.chatResponse()).thenAnswer(callInv -> {
                String model = modelPerSpec.getOrDefault(requestSpec, "unknown");
                return responder.apply(model);
            });
            return requestSpec;
        });
    }

    private ChatResponse validResponse(String model, String verdict, int score, int promptTokens, int completionTokens) {
        ChatResponseMetadata meta = ChatResponseMetadata.builder()
                .model(model)
                .usage(new DefaultUsage(promptTokens, completionTokens, promptTokens + completionTokens))
                .build();
        String json = "{\"verdict\":\"" + verdict + "\",\"score\":" + score + "}";
        return new ChatResponse(List.of(new Generation(new AssistantMessage(json))), meta);
    }
}
