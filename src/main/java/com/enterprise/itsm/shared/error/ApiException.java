package com.enterprise.itsm.shared.error;

import org.springframework.http.HttpStatus;

public class ApiException extends RuntimeException {

    private final ErrorCode code;
    private final HttpStatus status;
    private final String field;
    private final String detailKey;
    private final Object[] args;

    public ApiException(ErrorCode code, String field, String detailKey, Object... args) {
        this(code, code.defaultStatus(), field, detailKey, args);
    }

    public ApiException(ErrorCode code, HttpStatus status, String field, String detailKey, Object... args) {
        super(detailKey);
        this.code = code;
        this.status = status;
        this.field = field;
        this.detailKey = detailKey;
        this.args = args;
    }

    public ErrorCode code() {
        return code;
    }

    public HttpStatus status() {
        return status;
    }

    public String field() {
        return field;
    }

    public String detailKey() {
        return detailKey;
    }

    public Object[] args() {
        return args;
    }
}
