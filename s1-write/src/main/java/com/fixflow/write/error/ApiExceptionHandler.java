package com.fixflow.write.error;

import com.fixflow.contracts.api.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns exceptions from the controllers into the standard {@link ErrorResponse} JSON. */
@RestControllerAdvice
public class ApiExceptionHandler {

    private final ErrorResponseWriter errors;

    public ApiExceptionHandler(ErrorResponseWriter errors) {
        this.errors = errors;
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ErrorResponse> handleApiException(ApiException e, HttpServletRequest request) {
        return respond(request, e.getStatus(), e.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorResponse> handleUnreadableBody(HttpMessageNotReadableException e, HttpServletRequest request) {
        return respond(request, HttpStatus.BAD_REQUEST, "The request body is missing or is not valid JSON");
    }

    private ResponseEntity<ErrorResponse> respond(HttpServletRequest request, HttpStatus status, String message) {
        return ResponseEntity.status(status).body(errors.body(request, status, message));
    }
}
