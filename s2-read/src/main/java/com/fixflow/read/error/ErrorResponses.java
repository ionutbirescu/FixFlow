package com.fixflow.read.error;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fixflow.contracts.api.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Shared helpers for building and writing {@link ErrorResponse} bodies consistently across
 * Spring Security handlers and {@link GlobalExceptionHandler}.
 */
public final class ErrorResponses {

    private ErrorResponses() {
    }

    public static ErrorResponse of(HttpStatus status, String message, HttpServletRequest request) {
        String safeMessage = (message == null || message.isBlank()) ? status.getReasonPhrase() : message;
        return new ErrorResponse(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                safeMessage,
                request.getRequestURI());
    }

    public static ResponseEntity<ErrorResponse> entity(HttpStatus status, String message, HttpServletRequest request) {
        return ResponseEntity.status(status).body(of(status, message, request));
    }

    public static void write(
            ObjectMapper objectMapper,
            HttpServletRequest request,
            HttpServletResponse response,
            HttpStatus status,
            String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), of(status, message, request));
    }
}
