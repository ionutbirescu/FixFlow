package com.fixflow.write.error;

import com.fixflow.contracts.api.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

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

    /** A path variable that isn't the right type, e.g. {@code /machines/not-a-uuid}. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErrorResponse> handleBadPathVariable(MethodArgumentTypeMismatchException e, HttpServletRequest request) {
        return respond(request, HttpStatus.BAD_REQUEST, e.getName() + " is not valid: " + e.getValue());
    }

    /** The servlet container refused the upload before it reached a controller (over {@code spring.servlet.multipart.*}). */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ErrorResponse> handleUploadTooLarge(MaxUploadSizeExceededException e, HttpServletRequest request) {
        return respond(request, HttpStatus.PAYLOAD_TOO_LARGE, "The image is larger than 10 MB");
    }

    /** An upload waited longer than {@code spring.mvc.async.request-timeout} for the upload pool. */
    @ExceptionHandler(AsyncRequestTimeoutException.class)
    ResponseEntity<ErrorResponse> handleAsyncTimeout(AsyncRequestTimeoutException e, HttpServletRequest request) {
        return respond(request, HttpStatus.SERVICE_UNAVAILABLE, "The server is busy. Try again in a moment.");
    }

    private ResponseEntity<ErrorResponse> respond(HttpServletRequest request, HttpStatus status, String message) {
        return ResponseEntity.status(status).body(errors.body(request, status, message));
    }
}
