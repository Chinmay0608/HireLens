package com.hirelens.ai;

import com.hirelens.common.exception.ErrorCode;
import com.hirelens.common.exception.HireLensException;

public class AiException extends HireLensException {

    private final AiFailureReason failureReason;
    private final boolean retryable;

    public AiException(AiFailureReason failureReason, String message, boolean retryable) {
        super(failureReason.getErrorCode(), message);
        this.failureReason = failureReason;
        this.retryable = retryable;
    }

    public AiException(AiFailureReason failureReason, String message, boolean retryable, Throwable cause) {
        super(failureReason.getErrorCode(), message, cause);
        this.failureReason = failureReason;
        this.retryable = retryable;
    }

    public AiFailureReason getFailureReason() {
        return failureReason;
    }

    public boolean isRetryable() {
        return retryable;
    }

    public enum AiFailureReason {
        NOT_CONFIGURED(ErrorCode.AI_SERVICE_UNAVAILABLE),
        RATE_LIMITED(ErrorCode.AI_RATE_LIMITED),
        QUOTA_EXCEEDED(ErrorCode.AI_RATE_LIMITED),
        TIMEOUT(ErrorCode.AI_TIMEOUT),
        TRANSIENT_FAILURE(ErrorCode.AI_SERVICE_UNAVAILABLE),
        MALFORMED_OUTPUT(ErrorCode.AI_MALFORMED_RESPONSE),
        PROVIDER_ERROR(ErrorCode.AI_SERVICE_UNAVAILABLE);

        private final ErrorCode errorCode;

        AiFailureReason(ErrorCode errorCode) {
            this.errorCode = errorCode;
        }

        public ErrorCode getErrorCode() {
            return errorCode;
        }
    }
}
