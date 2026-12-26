package com.uobkh.workflowplatform.common.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ApiError> handleApiException(ApiException exception, HttpServletRequest request) {
        return response(exception.getStatus(), exception.getCode(), exception.getMessage(), List.of(), request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> handleInvalidArgument(MethodArgumentNotValidException exception,
                                                    HttpServletRequest request) {
        List<String> details = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .toList();
        return response(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Request validation failed", details, request);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<ApiError> handleConstraintViolation(ConstraintViolationException exception,
                                                       HttpServletRequest request) {
        return response(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", exception.getMessage(), List.of(), request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> handleUnreadableRequest(HttpMessageNotReadableException exception,
                                                     HttpServletRequest request) {
        return response(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Request body is not valid JSON",
                List.of(), request);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ApiError> handleNoResource(NoResourceFoundException exception,
                                              HttpServletRequest request) {
        return response(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "The requested resource was not found",
                List.of(), request);
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<ApiError> handleOptimisticLock(OptimisticLockingFailureException exception,
                                                  HttpServletRequest request) {
        return response(HttpStatus.CONFLICT, "DRAFT_CONCURRENTLY_MODIFIED",
                "The draft was changed by another session; reload before saving", List.of(), request);
    }

    @ExceptionHandler(com.uobkh.workflowplatform.internalactivity.CaseStatusClient.CaseStatusUnavailableException.class)
    ResponseEntity<ApiError> handleCaseStatusUnavailable(
            com.uobkh.workflowplatform.internalactivity.CaseStatusClient.CaseStatusUnavailableException exception,
            HttpServletRequest request) {
        return response(exception.getStatus(), exception.getCode(), exception.getMessage(), List.of(), request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> handleUnexpected(Exception exception, HttpServletRequest request) {
        ApiException applicationFailure = ApiException.findCause(exception);
        if (applicationFailure != null) return handleApiException(applicationFailure, request);
        var caseStatusFailure = com.uobkh.workflowplatform.internalactivity.CaseStatusClient.CaseStatusUnavailableException
                .findCause(exception);
        if (caseStatusFailure != null) return handleCaseStatusUnavailable(caseStatusFailure, request);
        String traceId = traceId(request);
        log.error("Unhandled API error traceId={}", traceId, exception);
        return new ResponseEntity<>(new ApiError(Instant.now(), 500, "INTERNAL_ERROR",
                "An unexpected error occurred", traceId, List.of()), HttpStatus.INTERNAL_SERVER_ERROR);
    }

    private ResponseEntity<ApiError> response(HttpStatus status, String code, String message,
                                              List<String> details, HttpServletRequest request) {
        return new ResponseEntity<>(new ApiError(Instant.now(), status.value(), code, message,
                traceId(request), details), status);
    }

    private String traceId(HttpServletRequest request) {
        Object existing = request.getAttribute("traceId");
        return existing == null ? UUID.randomUUID().toString() : existing.toString();
    }
}
