package com.krikbuzz.common;

import org.springframework.http.HttpStatus;

/**
 * Lightweight runtime exception carrying an explicit HTTP status code.
 * Lets services report 401, 403, 404, 409, 422, or 429 cleanly.
 */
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
