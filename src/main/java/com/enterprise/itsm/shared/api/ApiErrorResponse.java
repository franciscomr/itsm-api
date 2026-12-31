package com.enterprise.itsm.shared.api;

import java.util.List;

public record ApiErrorResponse(
        List<ApiError> errors,
        String message,
        int status,
        Meta meta
) {
}
