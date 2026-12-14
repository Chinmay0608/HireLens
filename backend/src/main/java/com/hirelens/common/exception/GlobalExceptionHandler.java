package com.hirelens.common.exception;

import com.hirelens.common.filter.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(HireLensException.class)
    public ResponseEntity<ProblemDetail> handleHireLensException(
            HireLensException ex, HttpServletRequest request) {
        ErrorCode code = ex.getErrorCode();
        ProblemDetail detail = createProblemDetail(code, ex.getMessage(), request);
        ex.getProperties().forEach(detail::setProperty);
        return ResponseEntity.status(code.getStatus()).body(detail);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidationException(
            MethodArgumentNotValidException ex, HttpServletRequest request) {
        ProblemDetail detail = createProblemDetail(
                ErrorCode.VALIDATION_FAILED, "One or more fields failed validation.", request);
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.put(fieldError.getField(), fieldError.getDefaultMessage());
        }
        detail.setProperty("fieldErrors", fieldErrors);
        return ResponseEntity.status(ErrorCode.VALIDATION_FAILED.getStatus()).body(detail);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolation(
            ConstraintViolationException ex, HttpServletRequest request) {
        ProblemDetail detail = createProblemDetail(
                ErrorCode.VALIDATION_FAILED, ex.getMessage(), request);
        return ResponseEntity.status(ErrorCode.VALIDATION_FAILED.getStatus()).body(detail);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ProblemDetail> handleMaxUploadSize(
            MaxUploadSizeExceededException ex, HttpServletRequest request) {
        ProblemDetail detail = createProblemDetail(
                ErrorCode.PAYLOAD_TOO_LARGE,
                "Uploaded file exceeds the configured maximum upload size.",
                request);
        return ResponseEntity.status(ErrorCode.PAYLOAD_TOO_LARGE.getStatus()).body(detail);
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ProblemDetail> handleMissingPart(
            MissingServletRequestPartException ex, HttpServletRequest request) {
        ProblemDetail detail = createProblemDetail(
                ErrorCode.BAD_REQUEST,
                "Required multipart field '" + ex.getRequestPartName() + "' is missing.",
                request);
        return ResponseEntity.status(ErrorCode.BAD_REQUEST.getStatus()).body(detail);
    }

    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ProblemDetail> handleMultipartException(
            MultipartException ex, HttpServletRequest request) {
        ProblemDetail detail = createProblemDetail(
                ErrorCode.BAD_REQUEST,
                "Malformed multipart upload request. Please send a valid multipart/form-data payload.",
                request);
        return ResponseEntity.status(ErrorCode.BAD_REQUEST.getStatus()).body(detail);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadableJson(
            HttpMessageNotReadableException ex, HttpServletRequest request) {
        ProblemDetail detail = createProblemDetail(
                ErrorCode.BAD_REQUEST,
                "Malformed or unreadable JSON request payload.",
                request);
        return ResponseEntity.status(ErrorCode.BAD_REQUEST.getStatus()).body(detail);
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
    public ResponseEntity<ProblemDetail> handleParameterBindingError(
            Exception ex, HttpServletRequest request) {
        String message = ex instanceof MethodArgumentTypeMismatchException mismatch
                ? "Invalid value for parameter '" + mismatch.getName() + "'."
                : "Required request parameter is missing.";
        ProblemDetail detail = createProblemDetail(ErrorCode.VALIDATION_FAILED, message, request);
        return ResponseEntity.status(ErrorCode.VALIDATION_FAILED.getStatus()).body(detail);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ProblemDetail> handleNotFound(
            NoResourceFoundException ex, HttpServletRequest request) {
        ProblemDetail detail = createProblemDetail(
                ErrorCode.RESOURCE_NOT_FOUND,
                "The requested endpoint does not exist.",
                request);
        return ResponseEntity.status(ErrorCode.RESOURCE_NOT_FOUND.getStatus()).body(detail);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMethodNotAllowed(
            HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
        ProblemDetail detail = createProblemDetail(
                ErrorCode.METHOD_NOT_ALLOWED, ex.getMessage(), request);
        return ResponseEntity.status(ErrorCode.METHOD_NOT_ALLOWED.getStatus()).body(detail);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(
            Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception for {} {}", request.getMethod(), request.getRequestURI(), ex);
        ProblemDetail detail = createProblemDetail(
                ErrorCode.INTERNAL_ERROR,
                "An unexpected error occurred. Reference the correlationId when investigating logs.",
                request);
        return ResponseEntity.status(ErrorCode.INTERNAL_ERROR.getStatus()).body(detail);
    }

    private ProblemDetail createProblemDetail(
            ErrorCode code, String message, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(code.getStatus(), message);
        problem.setType(URI.create("urn:hirelens:error:" + code.name().toLowerCase()));
        problem.setTitle(code.getDefaultTitle());
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("errorCode", code.name());
        problem.setProperty("timestamp", Instant.now().toString());
        String correlationId = MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY);
        if (correlationId != null) {
            problem.setProperty("correlationId", correlationId);
        }
        return problem;
    }
}
