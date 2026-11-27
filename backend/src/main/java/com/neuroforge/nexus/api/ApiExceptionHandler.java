package com.neuroforge.nexus.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger logger = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ErrorResponse> handleStatus(ResponseStatusException exception) {
        return error(HttpStatus.valueOf(exception.getStatusCode().value()),
                exception.getReason() == null ? "Request failed" : exception.getReason());
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException exception) {
        return error(HttpStatus.FORBIDDEN, "The authenticated user does not have permission for this operation");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException exception) {
        String message = exception.getBindingResult().getFieldErrors().stream()
                .map(field -> field.getField() + ": " + field.getDefaultMessage())
                .findFirst()
                .orElse("Request validation failed");
        return error(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorResponse> handleUnreadableBody(HttpMessageNotReadableException exception) {
        return error(HttpStatus.BAD_REQUEST, "Request body is missing or invalid");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ErrorResponse> handleDataConflict(DataIntegrityViolationException exception) {
        String requestId = UUID.randomUUID().toString();
        logger.warn("Request conflicts with persisted application data; requestId={}", requestId, exception);
        return error(HttpStatus.CONFLICT, "The request conflicts with an existing record", requestId);
    }

    @ExceptionHandler(RestClientResponseException.class)
    ResponseEntity<ErrorResponse> handleExternalResponse(RestClientResponseException exception) {
        String requestId = UUID.randomUUID().toString();
        int upstreamStatus = exception.getStatusCode().value();
        logger.warn("Identity provider request failed with HTTP status {}; requestId={}",
                upstreamStatus, requestId, exception);
        if (upstreamStatus == HttpStatus.CONFLICT.value()) {
            return error(HttpStatus.CONFLICT, "An identity with this email already exists in Keycloak", requestId);
        }
        return error(HttpStatus.BAD_GATEWAY, "The identity provider rejected the provisioning request", requestId);
    }

    @ExceptionHandler(ResourceAccessException.class)
    ResponseEntity<ErrorResponse> handleExternalConnection(ResourceAccessException exception) {
        String requestId = UUID.randomUUID().toString();
        logger.warn("Unable to reach the identity provider; requestId={}", requestId, exception);
        return error(HttpStatus.SERVICE_UNAVAILABLE, "The identity provider is temporarily unavailable", requestId);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> handleUnexpected(Exception exception) {
        String requestId = UUID.randomUUID().toString();
        logger.error("Unexpected API failure; requestId={}", requestId, exception);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred", requestId);
    }

    private ResponseEntity<ErrorResponse> error(HttpStatus status, String message) {
        return error(status, message, UUID.randomUUID().toString());
    }

    private ResponseEntity<ErrorResponse> error(HttpStatus status, String message, String requestId) {
        return ResponseEntity.status(status)
                .header("X-Request-Id", requestId)
                .body(new ErrorResponse(
                        false, message, new ErrorDetail(status.name(), List.of()), Instant.now().toString(), requestId));
    }

    public record ErrorResponse(
            boolean success, String message, ErrorDetail error, String timestamp, String requestId) {
    }

    public record ErrorDetail(String code, List<Object> details) {
    }
}
