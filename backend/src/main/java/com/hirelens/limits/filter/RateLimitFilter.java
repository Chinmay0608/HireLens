package com.hirelens.limits.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hirelens.common.context.OwnerContext;
import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.filter.CorrelationIdFilter;
import com.hirelens.limits.config.LimitsProperties;
import com.hirelens.limits.service.RateLimitScope;
import com.hirelens.limits.service.RateLimitService;
import com.hirelens.limits.service.RateLimitService.RateLimitDecision;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Spring Security filter enforcing Bucket4j rate limits on sensitive write, auth, export, preview,
 * mutation, and external health endpoints. Registered inside SecurityFilterChain after
 * AuthorizationFilter so authenticated routes resolve the verified principal and unauthenticated
 * calls still get 401 first.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private static final Pattern FIXER_PREVIEW_PATH =
            Pattern.compile("^/api/v1/fixer/sessions/[^/]+/preview$");
    private static final Pattern FIXER_EXPORT_PATH =
            Pattern.compile("^/api/v1/fixer/sessions/[^/]+/export/(pdf|docx|original|latex)$");
    private static final Pattern FIXER_APPROVE_REJECT_PATH =
            Pattern.compile("^/api/v1/fixer/sessions/[^/]+/suggestions/[^/]+/(approve|reject)$");
    private static final Pattern FIXER_EDIT_PATH =
            Pattern.compile("^/api/v1/fixer/sessions/[^/]+/suggestions/[^/]+$");
    private static final Pattern APPLY_ANSWER_ITEM_PATH =
            Pattern.compile("^/api/v1/apply/answers/[^/]+$");
    private static final Pattern APPLY_JOB_TRIAGE_PATH =
            Pattern.compile("^/api/v1/apply/jobs/[^/]+/(shortlist|dismiss|restore)$");
    private static final Pattern APPLY_DRAFT_RESUME_PATH =
            Pattern.compile("^/api/v1/apply/drafts/[^/]+/resume$");
    private static final Pattern APPLY_DRAFT_ANSWERS_PATH =
            Pattern.compile("^/api/v1/apply/drafts/[^/]+/answers$");
    private static final Pattern APPLY_DRAFT_QUESTIONS_ANALYZE_PATH =
            Pattern.compile("^/api/v1/apply/drafts/[^/]+/questions/analyze$");
    private static final Pattern APPLY_DRAFT_QUESTIONS_AI_PATH =
            Pattern.compile("^/api/v1/apply/drafts/[^/]+/questions/draft-ai$");
    private static final Pattern APPLY_DRAFT_SUBMISSION_MUTATE_PATH =
            Pattern.compile("^/api/v1/apply/drafts/[^/]+/(approve|revoke-approval|submission/(start|confirm|outcome))$");
    private static final Pattern APPLY_NOTIFICATION_READ_PATH =
            Pattern.compile("^/api/v1/apply/notifications/[^/]+/read$");
    private static final Pattern APPLY_TRACKER_OUTCOME_PATH =
            Pattern.compile("^/api/v1/apply/tracker/[^/]+/outcome$");
    private static final Pattern APPLY_OUTREACH_STATUS_PATH =
            Pattern.compile("^/api/v1/apply/outreach/[^/]+/status$");
    private static final Pattern APPLY_OUTREACH_ITEM_PATH =
            Pattern.compile("^/api/v1/apply/outreach/[^/]+$");

    private static final Pattern IPV4_LITERAL = Pattern.compile(
            "^(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(?:\\.(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$");
    private static final Pattern IPV6_LITERAL = Pattern.compile("^[0-9a-fA-F:.]{2,45}$");

    private final RateLimitService rateLimitService;
    private final LimitsProperties limitsProperties;
    private final OwnerContext ownerContext;
    private final ObjectMapper objectMapper;
    private volatile String cachedCidrSpec;
    private volatile List<CidrMatcher> cachedMatchers = List.of();

    public RateLimitFilter(
            RateLimitService rateLimitService,
            LimitsProperties limitsProperties,
            OwnerContext ownerContext,
            ObjectMapper objectMapper) {
        this.rateLimitService = rateLimitService;
        this.limitsProperties = limitsProperties;
        this.ownerContext = ownerContext;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (!limitsProperties.isEnabled()) {
            filterChain.doFilter(request, response);
            return;
        }

        RateLimitScope scope = resolveScope(request);
        if (scope == null) {
            filterChain.doFilter(request, response);
            return;
        }

        // Exempt direct container-local loopback health probes (Docker HEALTHCHECK) so internal
        // liveness/readiness probes are never throttled while external/proxied health probes are capped.
        if (scope == RateLimitScope.HEALTH_CHECK && isDirectLoopbackHealthProbe(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        String subjectKey = scope.isIpScoped()
                ? resolveClientIp(request)
                : ownerContext.getCurrentOwnerId();

        RateLimitDecision decision = rateLimitService.tryConsume(scope, subjectKey);
        if (decision.allowed()) {
            if (decision.remainingTokens() != Long.MAX_VALUE) {
                response.setHeader("X-RateLimit-Remaining", String.valueOf(decision.remainingTokens()));
            }
            filterChain.doFilter(request, response);
            return;
        }

        log.warn(
                "Rate limit exceeded scope={} ipScoped={} retryAfterSeconds={}",
                scope.name(),
                scope.isIpScoped(),
                decision.retryAfterSeconds());
        writeRateLimitProblem(request, response, scope, decision.retryAfterSeconds());
    }

    private RateLimitScope resolveScope(HttpServletRequest request) {
        String method = request.getMethod();
        String path = normalizePath(request.getRequestURI());

        if ("POST".equalsIgnoreCase(method)) {
            return switch (path) {
                case "/api/v1/auth/register" -> RateLimitScope.AUTH_REGISTER;
                case "/api/v1/auth/login" -> RateLimitScope.AUTH_LOGIN;
                case "/api/v1/resumes" -> RateLimitScope.RESUME_UPLOAD;
                case "/api/v1/analyses", "/api/v1/analyses/multi-agent" -> RateLimitScope.ANALYSIS_CREATE;
                case "/api/v1/fixer/sessions" -> RateLimitScope.FIXER_CREATE;
                case "/api/v1/apply/profile/import-resume-links",
                        "/api/v1/apply/evaluations/recompute",
                        "/api/v1/auth/extension-token" -> RateLimitScope.APPLY_PROFILE_MUTATE;
                case "/api/v1/apply/extension/extract-job",
                        "/api/v1/apply/extension/form-schema" -> RateLimitScope.APPLY_EXTENSION_CALL;
                case "/api/v1/apply/answers" -> RateLimitScope.APPLY_ANSWER_MUTATE;
                case "/api/v1/apply/drafts",
                        "/api/v1/apply/autopilot/start" -> RateLimitScope.APPLY_DRAFT_MUTATE;
                case "/api/v1/apply/notifications/read-all" -> RateLimitScope.APPLY_JOB_MUTATE;
                default -> {
                    if (FIXER_APPROVE_REJECT_PATH.matcher(path).matches()) {
                        yield RateLimitScope.FIXER_MUTATE;
                    }
                    if (APPLY_JOB_TRIAGE_PATH.matcher(path).matches()
                            || APPLY_NOTIFICATION_READ_PATH.matcher(path).matches()) {
                        yield RateLimitScope.APPLY_JOB_MUTATE;
                    }
                    if (APPLY_DRAFT_QUESTIONS_ANALYZE_PATH.matcher(path).matches()
                            || APPLY_DRAFT_SUBMISSION_MUTATE_PATH.matcher(path).matches()) {
                        yield RateLimitScope.APPLY_DRAFT_MUTATE;
                    }
                    if (APPLY_DRAFT_QUESTIONS_AI_PATH.matcher(path).matches()
                            || "/api/v1/apply/outreach/generate".equals(path)
                            || "/api/v1/apply/outreach/auto-prepare".equals(path)) {
                        yield RateLimitScope.APPLY_AI_DRAFT;
                    }
                    if (APPLY_OUTREACH_STATUS_PATH.matcher(path).matches()
                            || "/api/v1/apply/outreach/extract".equals(path)) {
                        yield RateLimitScope.APPLY_DRAFT_MUTATE;
                    }
                    yield null;
                }
            };
        }

        if ("PUT".equalsIgnoreCase(method)) {
            if ("/api/v1/apply/profile".equals(path)) {
                return RateLimitScope.APPLY_PROFILE_MUTATE;
            }
            return null;
        }

        if ("PATCH".equalsIgnoreCase(method)) {
            if (FIXER_EDIT_PATH.matcher(path).matches()) {
                return RateLimitScope.FIXER_MUTATE;
            }
            if (APPLY_ANSWER_ITEM_PATH.matcher(path).matches()) {
                return RateLimitScope.APPLY_ANSWER_MUTATE;
            }
            if (APPLY_DRAFT_RESUME_PATH.matcher(path).matches()
                    || APPLY_DRAFT_ANSWERS_PATH.matcher(path).matches()
                    || APPLY_TRACKER_OUTCOME_PATH.matcher(path).matches()
                    || APPLY_OUTREACH_ITEM_PATH.matcher(path).matches()) {
                return RateLimitScope.APPLY_DRAFT_MUTATE;
            }
            return null;
        }

        if ("DELETE".equalsIgnoreCase(method)) {
            if (APPLY_ANSWER_ITEM_PATH.matcher(path).matches()) {
                return RateLimitScope.APPLY_ANSWER_MUTATE;
            }
            if (APPLY_DRAFT_RESUME_PATH.matcher(path).matches()
                    || APPLY_DRAFT_ANSWERS_PATH.matcher(path).matches()
                    || APPLY_TRACKER_OUTCOME_PATH.matcher(path).matches()
                    || APPLY_OUTREACH_ITEM_PATH.matcher(path).matches()) {
                return RateLimitScope.APPLY_DRAFT_MUTATE;
            }
            return null;
        }

        if ("GET".equalsIgnoreCase(method)) {
            if ("/api/v1/health".equals(path)
                    || "/api/v1/health/live".equals(path)
                    || "/api/v1/health/ready".equals(path)) {
                return RateLimitScope.HEALTH_CHECK;
            }
            if (FIXER_PREVIEW_PATH.matcher(path).matches()) {
                return RateLimitScope.FIXER_PREVIEW;
            }
            if ("/api/v1/apply/extension/drafts".equals(path)) {
                return RateLimitScope.APPLY_EXTENSION_CALL;
            }
            if (FIXER_EXPORT_PATH.matcher(path).matches()) {
                return RateLimitScope.FIXER_EXPORT;
            }
        }

        return null;
    }

    private boolean isDirectLoopbackHealthProbe(HttpServletRequest request) {
        String remoteAddr = normalizeIpLiteral(request.getRemoteAddr());
        if (!isLoopbackAddress(remoteAddr)) {
            return false;
        }
        return !StringUtils.hasText(request.getHeader("X-Forwarded-For"))
                && !StringUtils.hasText(request.getHeader("X-Real-IP"));
    }

    private boolean isLoopbackAddress(String ip) {
        if (ip == null) {
            return false;
        }
        return "127.0.0.1".equals(ip)
                || "::1".equals(ip)
                || "0:0:0:0:0:0:0:1".equals(ip);
    }

    private String normalizePath(String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return "";
        }
        if (rawPath.length() > 1 && rawPath.endsWith("/")) {
            return rawPath.substring(0, rawPath.length() - 1);
        }
        return rawPath;
    }

    /**
     * Resolves the client IP safely without conflicting with Tomcat RemoteIpValve:
     * - When Tomcat RemoteIpValve already resolved an external client IP into remoteAddr,
     *   remoteAddr is not inside the configured trustedProxyCidrs boundary and is returned directly.
     * - Forwarded headers are consulted ONLY when trustForwardedHeaders=true AND remoteAddr matches
     *   the configured trustedProxyCidrs boundary.
     * - Every candidate header IP is strictly syntax-validated (no arbitrary strings, no DNS lookups).
     * - X-Forwarded-For (rightmost valid non-proxy IP) takes precedence over X-Real-IP to stay
     *   aligned with Tomcat RemoteIpValve.
     */
    String resolveClientIp(HttpServletRequest request) {
        String normalizedRemote = normalizeIpLiteral(request.getRemoteAddr());
        if (normalizedRemote == null) {
            return "unknown";
        }

        if (!limitsProperties.isTrustForwardedHeaders() || !isTrustedProxyAddress(normalizedRemote)) {
            return normalizedRemote;
        }

        String xff = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(xff)) {
            String[] parts = xff.split(",");
            String rightmostValid = null;
            for (int i = parts.length - 1; i >= 0; i--) {
                String candidate = normalizeIpLiteral(parts[i]);
                if (candidate == null) {
                    continue;
                }
                if (rightmostValid == null) {
                    rightmostValid = candidate;
                }
                if (!isTrustedProxyAddress(candidate)) {
                    return candidate;
                }
            }
            if (rightmostValid != null) {
                return rightmostValid;
            }
        }

        String realIp = normalizeIpLiteral(request.getHeader("X-Real-IP"));
        if (realIp != null) {
            return realIp;
        }

        return normalizedRemote;
    }

    private boolean isTrustedProxyAddress(String ip) {
        InetAddress addr = parseValidIpAddress(ip);
        if (addr == null) {
            return false;
        }
        for (CidrMatcher matcher : resolveMatchers()) {
            if (matcher.matches(addr)) {
                return true;
            }
        }
        return false;
    }

    private List<CidrMatcher> resolveMatchers() {
        String spec = limitsProperties.getTrustedProxyCidrs();
        if (spec == null) {
            spec = "";
        }
        if (spec.equals(cachedCidrSpec)) {
            return cachedMatchers;
        }
        List<CidrMatcher> parsed = new ArrayList<>();
        for (String token : spec.split(",")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            CidrMatcher matcher = CidrMatcher.parse(trimmed);
            if (matcher != null) {
                parsed.add(matcher);
            } else {
                log.warn("Ignoring invalid trustedProxyCidrs entry: '{}'", trimmed);
            }
        }
        cachedMatchers = List.copyOf(parsed);
        cachedCidrSpec = spec;
        return cachedMatchers;
    }

    static String normalizeIpLiteral(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String candidate = raw.trim();
        if (candidate.length() > 45) {
            return null;
        }
        InetAddress addr = parseValidIpAddress(candidate);
        return addr != null ? addr.getHostAddress() : null;
    }

    private static InetAddress parseValidIpAddress(String candidate) {
        if (candidate == null || candidate.isEmpty() || candidate.length() > 45) {
            return null;
        }
        boolean looksIpv4 = IPV4_LITERAL.matcher(candidate).matches();
        boolean looksIpv6 = !looksIpv4
                && candidate.indexOf(':') >= 0
                && IPV6_LITERAL.matcher(candidate).matches();
        if (!looksIpv4 && !looksIpv6) {
            return null;
        }
        try {
            return InetAddress.getByName(candidate);
        } catch (UnknownHostException ex) {
            return null;
        }
    }

    private static final class CidrMatcher {
        private final byte[] networkBytes;
        private final int prefixLength;

        private CidrMatcher(byte[] networkBytes, int prefixLength) {
            this.networkBytes = networkBytes;
            this.prefixLength = prefixLength;
        }

        static CidrMatcher parse(String entry) {
            String ipPart = entry;
            int slash = entry.indexOf('/');
            Integer prefix = null;
            if (slash >= 0) {
                ipPart = entry.substring(0, slash).trim();
                try {
                    prefix = Integer.parseInt(entry.substring(slash + 1).trim());
                } catch (NumberFormatException ex) {
                    return null;
                }
            }
            InetAddress addr = parseValidIpAddress(ipPart);
            if (addr == null) {
                return null;
            }
            byte[] bytes = addr.getAddress();
            int maxBits = bytes.length * 8;
            int resolvedPrefix = prefix != null ? prefix : maxBits;
            if (resolvedPrefix < 0 || resolvedPrefix > maxBits) {
                return null;
            }
            return new CidrMatcher(bytes, resolvedPrefix);
        }

        boolean matches(InetAddress candidate) {
            byte[] candidateBytes = candidate.getAddress();
            if (candidateBytes.length != networkBytes.length) {
                return false;
            }
            int fullBytes = prefixLength / 8;
            int remainingBits = prefixLength % 8;
            for (int i = 0; i < fullBytes; i++) {
                if (candidateBytes[i] != networkBytes[i]) {
                    return false;
                }
            }
            if (remainingBits > 0) {
                int mask = (0xFF << (8 - remainingBits)) & 0xFF;
                return (candidateBytes[fullBytes] & mask) == (networkBytes[fullBytes] & mask);
            }
            return true;
        }
    }

    private void writeRateLimitProblem(
            HttpServletRequest request,
            HttpServletResponse response,
            RateLimitScope scope,
            long retryAfterSeconds) throws IOException {
        ErrorCode code = ErrorCode.RATE_LIMIT_EXCEEDED;
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                code.getStatus(),
                "Too many " + scope.getLabel() + " requests. Please retry after "
                        + retryAfterSeconds + " seconds.");
        problem.setType(URI.create("urn:hirelens:error:" + code.name().toLowerCase()));
        problem.setTitle(code.getDefaultTitle());
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("errorCode", code.name());
        problem.setProperty("scope", scope.name());
        problem.setProperty("retryAfterSeconds", retryAfterSeconds);
        problem.setProperty("timestamp", Instant.now().toString());
        String correlationId = MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY);
        if (correlationId != null) {
            problem.setProperty("correlationId", correlationId);
        }

        response.setStatus(code.getStatus().value());
        response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        response.setHeader("X-RateLimit-Remaining", "0");
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), problem);
    }
}
