package com.enterprise.itsm.shared.error;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    VALIDATION_FAILED(HttpStatus.UNPROCESSABLE_CONTENT, "error.validation_failed"),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "error.unauthenticated"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "error.forbidden"),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "error.resource_not_found"),
    DUPLICATE_RESOURCE(HttpStatus.CONFLICT, "error.duplicate_resource"),
    RESOURCE_IN_USE(HttpStatus.CONFLICT, "error.resource_in_use"),
    STALE_VERSION(HttpStatus.CONFLICT, "error.stale_version"),
    INVALID_TRANSITION(HttpStatus.CONFLICT, "error.invalid_transition"),
    IMMUTABLE_RESOURCE(HttpStatus.CONFLICT, "error.immutable_resource"),
    RATE_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "error.rate_limit_exceeded"),
    REQUEST_NOT_SUPPORTED(HttpStatus.METHOD_NOT_ALLOWED, "error.request_not_supported"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "error.internal_error");

    private final HttpStatus defaultStatus;
    private final String messageKey;

    ErrorCode(HttpStatus defaultStatus, String messageKey) {
        this.defaultStatus = defaultStatus;
        this.messageKey = messageKey;
    }

    public HttpStatus defaultStatus() {
        return defaultStatus;
    }

    public String messageKey() {
        return messageKey;
    }
}
