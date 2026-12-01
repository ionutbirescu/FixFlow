package com.fixflow.write.error;

import com.fixflow.contracts.api.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * The one place that turns every exception from a controller into the standard {@link ErrorResponse} JSON, so the
 * client can always show {@code message}:
 *
 * <ul>
 *   <li>{@link ApiException}: our own expected failures, with their status and message</li>
 *   <li>Spring MVC's own exceptions (bad JSON, wrong method or content type, unknown path, upload too large,
 *       ...), through {@link ResponseEntityExceptionHandler}, with their usual status</li>
 *   <li>a constraint the database refused: {@code 409}</li>
 *   <li>anything else: {@code 500} with a generic message; the details only go to the log</li>
 * </ul>
 *
 * Errors that never reach a controller (security, the servlet container) get the same JSON from
 * {@link JsonErrorController} and the security chain.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    static final String INTERNAL_ERROR = "Something went wrong on the server. Try again later.";

    private final ErrorResponseWriter errors;

    public ApiExceptionHandler(ErrorResponseWriter errors) {
        this.errors = errors;
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ErrorResponse> handleApiException(ApiException e, HttpServletRequest request) {
        if (e.getStatus().is5xxServerError()) {
            log.warn("{} {} -> {}: {}", request.getMethod(), request.getRequestURI(), e.getStatus().value(), e.getMessage());
        }
        return respond(request, e.getStatus(), e.getMessage());
    }

    /** A race that our own checks didn't catch, e.g. a foreign key or a unique constraint. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ErrorResponse> handleConstraint(DataIntegrityViolationException e, HttpServletRequest request) {
        log.warn("{} {} refused by the database: {}", request.getMethod(), request.getRequestURI(),
                e.getMostSpecificCause().getMessage());
        return respond(request, HttpStatus.CONFLICT, "The change conflicts with existing data");
    }

    /** Anything unexpected. The stack trace goes to the log, never to the client. */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> handleUnexpected(Exception e, HttpServletRequest request) {
        log.error("{} {} failed", request.getMethod(), request.getRequestURI(), e);
        return respond(request, HttpStatus.INTERNAL_SERVER_ERROR, INTERNAL_ERROR);
    }

    /** Every Spring MVC exception goes through here: replace Spring's ProblemDetail body with ours. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception e, @Nullable Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest webRequest) {
        HttpServletRequest request = ((ServletWebRequest) webRequest).getRequest();
        HttpStatus status = HttpStatus.valueOf(statusCode.value());
        if (status.is5xxServerError()) {
            log.warn("{} {} -> {}: {}", request.getMethod(), request.getRequestURI(), status.value(), e.toString());
        }
        return ResponseEntity.status(status).headers(headers).body(errors.body(request, status, messageFor(e, status)));
    }

    private static String messageFor(Exception e, HttpStatus status) {
        if (e instanceof MaxUploadSizeExceededException) {
            return "The image is larger than 10 MB";
        }
        if (e instanceof AsyncRequestTimeoutException) {
            return "The server is busy. Try again in a moment.";
        }
        if (e instanceof HttpMessageNotReadableException) {
            return "The request body is missing or is not valid JSON";
        }
        if (e instanceof MethodArgumentTypeMismatchException mismatch) {
            return mismatch.getName() + " is not valid: " + mismatch.getValue();
        }
        if (e instanceof org.springframework.web.ErrorResponse spring && spring.getBody().getDetail() != null) {
            return spring.getBody().getDetail(); // e.g. "Content-Type 'text/plain' is not supported."
        }
        return status.getReasonPhrase();
    }

    private ResponseEntity<ErrorResponse> respond(HttpServletRequest request, HttpStatus status, String message) {
        return ResponseEntity.status(status).body(errors.body(request, status, message));
    }
}
