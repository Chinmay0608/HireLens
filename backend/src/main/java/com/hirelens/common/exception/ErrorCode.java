package com.hirelens.common.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {

    BAD_REQUEST(HttpStatus.BAD_REQUEST, "Invalid request"),
    INVALID_IDENTIFIER(HttpStatus.BAD_REQUEST, "Invalid resource identifier"),
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Validation failed"),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "Authentication required"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "Access denied"),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "Resource not found"),
    CONFLICT(HttpStatus.CONFLICT, "Resource conflict"),
    DUPLICATE_IN_FLIGHT_ANALYSIS(HttpStatus.CONFLICT, "Duplicate analysis already in progress"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed"),
    PAYLOAD_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "Uploaded file exceeds maximum allowed size"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported file format"),
    UNPROCESSABLE_DOCUMENT(HttpStatus.UNPROCESSABLE_ENTITY, "Document could not be processed"),
    RATE_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "Rate limit exceeded"),
    QUOTA_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "Usage quota exceeded"),
    CONCURRENT_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "Concurrent request limit exceeded"),
    STORAGE_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "Active resume storage limit exceeded"),
    AI_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "AI provider rate limit or quota reached"),
    AI_MALFORMED_RESPONSE(HttpStatus.BAD_GATEWAY, "AI provider returned invalid structured output"),
    AI_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "AI service unavailable"),
    AI_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "AI analysis request timed out"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error");

    private final HttpStatus status;
    private final String defaultTitle;

    ErrorCode(HttpStatus status, String defaultTitle) {
        this.status = status;
        this.defaultTitle = defaultTitle;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getDefaultTitle() {
        return defaultTitle;
    }
}
