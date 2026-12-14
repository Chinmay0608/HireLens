package com.hirelens.common.exception;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public class HireLensException extends RuntimeException {

    private final ErrorCode errorCode;
    private final Map<String, Object> properties;

    public HireLensException(ErrorCode errorCode, String message) {
        this(errorCode, message, null, Map.of());
    }

    public HireLensException(ErrorCode errorCode, String message, Throwable cause) {
        this(errorCode, message, cause, Map.of());
    }

    public HireLensException(ErrorCode errorCode, String message, Map<String, Object> properties) {
        this(errorCode, message, null, properties);
    }

    public HireLensException(
            ErrorCode errorCode,
            String message,
            Throwable cause,
            Map<String, Object> properties) {
        super(message, cause);
        this.errorCode = errorCode;
        this.properties = properties == null || properties.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(properties));
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public Map<String, Object> getProperties() {
        return properties;
    }
}
