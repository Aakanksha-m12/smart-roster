package in.datastraw.roster.web;

import org.springframework.http.HttpStatus;

/**
 * One exception type for expected API failures, so controllers and services can say
 * "this is a 409" without inventing a class per case. Unexpected failures stay generic
 * and never leak a stack trace or SQL message.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final Object details;

    public ApiException(HttpStatus status, String message) {
        this(status, message, null);
    }

    public ApiException(HttpStatus status, String message, Object details) {
        super(message);
        this.status = status;
        this.details = details;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public Object getDetails() {
        return details;
    }
}
