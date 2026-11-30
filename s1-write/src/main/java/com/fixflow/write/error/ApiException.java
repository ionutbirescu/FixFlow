package com.fixflow.write.error;

import org.springframework.http.HttpStatus;

/** An expected failure with the HTTP status and the message to show the user, rendered as an {@code ErrorResponse}. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
