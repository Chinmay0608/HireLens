package com.hirelens.apply.discovery.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.apply.discovery.config.ApplyInternalProperties;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.filter.CorrelationIdFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authenticates internal discovery worker requests to {@code /api/internal/v1/**} using
 * {@code X-HireLens-Worker-Id}, {@code X-HireLens-Timestamp} (bounded replay window), and
 * constant-time HMAC-SHA256 {@code X-HireLens-Signature} over {@code timestamp + "." + rawBody}.
 */
public class InternalIngestionAuthFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(InternalIngestionAuthFilter.class);

    public static final String HEADER_WORKER_ID = "X-HireLens-Worker-Id";
    public static final String HEADER_TIMESTAMP = "X-HireLens-Timestamp";
    public static final String HEADER_SIGNATURE = "X-HireLens-Signature";
    public static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";
    public static final String ROLE_INTERNAL_WORKER = "ROLE_INTERNAL_WORKER";

    private static final int MAX_BODY_BYTES = 5 * 1024 * 1024;
    private static final Pattern VALID_WORKER_ID = Pattern.compile("^[A-Za-z0-9._-]{1,80}$");
    private static final Pattern VALID_HEX_SHA256 = Pattern.compile("^[0-9a-fA-F]{64}$");

    private final ApplyInternalProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public InternalIngestionAuthFilter(
            ApplyInternalProperties properties,
            ObjectMapper objectMapper) {
        this(properties, objectMapper, Clock.systemUTC());
    }

    public InternalIngestionAuthFilter(
            ApplyInternalProperties properties,
            ObjectMapper objectMapper,
            Clock clock) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String secret = properties.getIngestSecret() == null ? "" : properties.getIngestSecret().trim();
        if (!StringUtils.hasText(secret)) {
            log.warn("Rejected internal ingestion request: HIRELENS_INTERNAL_INGEST_SECRET is not configured.");
            writeUnauthorized(request, response, "Internal ingestion authentication is not configured.");
            return;
        }

        String workerId = request.getHeader(HEADER_WORKER_ID);
        if (!StringUtils.hasText(workerId) || !VALID_WORKER_ID.matcher(workerId.trim()).matches()) {
            writeUnauthorized(request, response, "Missing or invalid X-HireLens-Worker-Id header.");
            return;
        }

        String timestampHeader = request.getHeader(HEADER_TIMESTAMP);
        if (!StringUtils.hasText(timestampHeader)) {
            writeUnauthorized(request, response, "Missing X-HireLens-Timestamp header.");
            return;
        }
        long timestampSeconds;
        try {
            timestampSeconds = Long.parseLong(timestampHeader.trim());
        } catch (NumberFormatException ex) {
            writeUnauthorized(request, response, "Invalid X-HireLens-Timestamp header.");
            return;
        }

        long nowSeconds = clock.instant().getEpochSecond();
        long maxSkew = Math.max(1L, properties.getMaxTimestampSkewSeconds());
        if (Math.abs(nowSeconds - timestampSeconds) > maxSkew) {
            log.warn("Rejected internal ingestion request due to expired/skewed timestamp workerId={}", workerId.trim());
            writeUnauthorized(request, response, "Request timestamp is outside the allowed replay window.");
            return;
        }

        String providedSig = request.getHeader(HEADER_SIGNATURE);
        if (!StringUtils.hasText(providedSig) || !VALID_HEX_SHA256.matcher(providedSig.trim()).matches()) {
            writeUnauthorized(request, response, "Missing or malformed X-HireLens-Signature header.");
            return;
        }

        byte[] rawBody;
        try {
            rawBody = readBoundedBytes(request.getInputStream(), MAX_BODY_BYTES);
        } catch (PayloadTooLargeException ex) {
            writeProblem(request, response, ErrorCode.PAYLOAD_TOO_LARGE,
                    "Internal ingestion batch payload exceeds maximum allowed size.");
            return;
        }

        String expectedHex = computeHmacSha256Hex(timestampHeader.trim(), rawBody, secret);
        byte[] expectedBytes = expectedHex.getBytes(StandardCharsets.US_ASCII);
        byte[] providedBytes = providedSig.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII);

        if (!MessageDigest.isEqual(expectedBytes, providedBytes)) {
            log.warn("Rejected internal ingestion request due to invalid HMAC signature workerId={}", workerId.trim());
            writeUnauthorized(request, response, "Invalid internal request signature.");
            return;
        }

        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                workerId.trim(),
                null,
                List.of(new SimpleGrantedAuthority(ROLE_INTERNAL_WORKER)));
        SecurityContextHolder.getContext().setAuthentication(auth);

        CachedBodyHttpServletRequest wrappedRequest = new CachedBodyHttpServletRequest(request, rawBody);
        try {
            filterChain.doFilter(wrappedRequest, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    public static String computeHmacSha256Hex(String timestamp, byte[] rawBody, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update(timestamp.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) '.');
            if (rawBody != null && rawBody.length > 0) {
                mac.update(rawBody);
            }
            return HexFormat.of().formatHex(mac.doFinal());
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Unable to compute HMAC-SHA256 signature.", ex);
        }
    }

    private static byte[] readBoundedBytes(InputStream inputStream, int maxBytes) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int total = 0;
        int read;
        while ((read = inputStream.read(chunk)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new PayloadTooLargeException();
            }
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }

    private void writeUnauthorized(
            HttpServletRequest request, HttpServletResponse response, String detail) throws IOException {
        writeProblem(request, response, ErrorCode.UNAUTHORIZED, detail);
    }

    private void writeProblem(
            HttpServletRequest request,
            HttpServletResponse response,
            ErrorCode code,
            String detail) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(code.getStatus(), detail);
        problem.setType(URI.create("urn:hirelens:error:" + code.name().toLowerCase(Locale.ROOT)));
        problem.setTitle(code.getDefaultTitle());
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("errorCode", code.name());
        problem.setProperty("timestamp", Instant.now().toString());
        String correlationId = MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY);
        if (correlationId != null) {
            problem.setProperty("correlationId", correlationId);
        }

        response.setStatus(code.getStatus().value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), problem);
    }

    private static final class PayloadTooLargeException extends RuntimeException {
    }

    private static final class CachedBodyHttpServletRequest extends HttpServletRequestWrapper {
        private final byte[] cachedBody;

        CachedBodyHttpServletRequest(HttpServletRequest request, byte[] cachedBody) {
            super(request);
            this.cachedBody = cachedBody;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream bais = new ByteArrayInputStream(cachedBody);
            return new ServletInputStream() {
                @Override
                public boolean isFinished() {
                    return bais.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener readListener) {
                    // Synchronous stream
                }

                @Override
                public int read() {
                    return bais.read();
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
