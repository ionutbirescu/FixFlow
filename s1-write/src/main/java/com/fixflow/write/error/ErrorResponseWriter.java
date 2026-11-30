package com.fixflow.write.error;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fixflow.contracts.api.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;

/** Builds the standard {@link ErrorResponse} body, for the exception handler and the security filters. */
@Component
public class ErrorResponseWriter {

    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ErrorResponseWriter(ObjectMapper objectMapper, Clock clock) {
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public ErrorResponse body(HttpServletRequest request, HttpStatus status, String message) {
        return new ErrorResponse(clock.instant(), status.value(), status.getReasonPhrase(), message, request.getRequestURI());
    }

    /** Writes the body directly, for code that runs before Spring MVC (the security filter chain). */
    public void write(HttpServletRequest request, HttpServletResponse response, HttpStatus status, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), body(request, status, message));
    }
}
