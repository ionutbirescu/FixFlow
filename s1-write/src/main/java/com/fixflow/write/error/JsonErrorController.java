package com.fixflow.write.error;

import com.fixflow.contracts.api.ErrorResponse;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Replaces Spring Boot's {@code /error} page, which the servlet container calls for errors that never reached a
 * controller (a request the firewall rejected, an exception in a filter, ...). It answers with the same
 * {@link ErrorResponse} JSON as everything else.
 */
@RestController
public class JsonErrorController implements ErrorController {

    private final ErrorResponseWriter errors;

    public JsonErrorController(ErrorResponseWriter errors) {
        this.errors = errors;
    }

    @RequestMapping("${server.error.path:/error}")
    public ResponseEntity<ErrorResponse> error(HttpServletRequest request) {
        HttpStatus status = statusOf(request);
        String path = (String) request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
        String message = status.is5xxServerError() ? ApiExceptionHandler.INTERNAL_ERROR : status.getReasonPhrase();
        ErrorResponse body = errors.body(request, status, message);
        return ResponseEntity.status(status)
                .body(new ErrorResponse(body.timestamp(), body.status(), body.error(), body.message(),
                        path != null ? path : request.getRequestURI()));
    }

    private static HttpStatus statusOf(HttpServletRequest request) {
        Object code = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        HttpStatus status = code instanceof Integer value ? HttpStatus.resolve(value) : null;
        return status != null && status.isError() ? status : HttpStatus.INTERNAL_SERVER_ERROR;
    }
}
