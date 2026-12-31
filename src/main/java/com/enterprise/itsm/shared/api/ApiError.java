package com.enterprise.itsm.shared.api;

import com.enterprise.itsm.shared.error.ErrorCode;

public record ApiError(
        ErrorCode code,
        String field,
        String detail
) {
}
