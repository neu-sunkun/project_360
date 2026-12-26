package com.uobkh.pif.common;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.List;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ApiError> api(ApiException exception) {
        return response(exception.status(), exception.code(), exception.getMessage(), exception.details());
    }

    @ExceptionHandler(com.uobkh.pif.directory.Directory.Unavailable.class)
    ResponseEntity<ApiError> directoryUnavailable(com.uobkh.pif.directory.Directory.Unavailable exception) {
        log.warn("A PIF directory lookup is temporarily unavailable");
        return response(HttpStatus.SERVICE_UNAVAILABLE, "DIRECTORY_UNAVAILABLE",
                "A directory lookup is temporarily unavailable. Please retry.", List.of());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> validation(MethodArgumentNotValidException exception) {
        return response(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Request validation failed",
                exception.getBindingResult().getFieldErrors().stream()
                        .map(error -> error.getField() + ": " + error.getDefaultMessage()).toList());
    }

    @ExceptionHandler({ConstraintViolationException.class, HttpMessageNotReadableException.class})
    ResponseEntity<ApiError> malformed(Exception exception) {
        return response(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Request body is not valid", List.of());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ApiError> conflict(DataIntegrityViolationException exception) {
        return response(HttpStatus.CONFLICT, "DATA_CONFLICT", "The requested change conflicts with existing data", List.of());
    }

    @ExceptionHandler(TypeMismatchException.class)
    ResponseEntity<ApiError> typeMismatch(TypeMismatchException exception) {
        return response(HttpStatus.BAD_REQUEST, "INVALID_REQUEST",
                "'" + exception.getPropertyName() + "' has an invalid value", List.of());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> unexpected(Exception exception) {
        // Spring MVC's own request errors (unknown path, wrong method or media type, missing parameter) carry
        // their status; handled here because a handler for the ErrorResponse interface would lose to this one.
        if (exception instanceof ErrorResponse error && error.getStatusCode().is4xxClientError()) {
            HttpStatus status = HttpStatus.valueOf(error.getStatusCode().value());
            String detail = error.getBody().getDetail();
            return response(status, status.name(), detail == null ? status.getReasonPhrase() : detail, List.of());
        }
        log.error("Unhandled PIF Service error", exception);
        return response(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "An unexpected error occurred", List.of());
    }

    private ResponseEntity<ApiError> response(HttpStatus status, String code, String message, List<String> details) {
        return new ResponseEntity<>(new ApiError(Instant.now(), status.value(), code, message, details), status);
    }
}
