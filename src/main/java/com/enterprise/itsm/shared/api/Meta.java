package com.enterprise.itsm.shared.api;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record Meta(
        String traceId,
        Integer page,
        Integer size,
        Long totalElements,
        Integer totalPages
) {
    public static Meta of(String traceId) {
        return new Meta(traceId, null, null, null, null);
    }

    public static Meta page(String traceId, int page, int size, long totalElements, int totalPages) {
        return new Meta(traceId, page, size, totalElements, totalPages);
    }
}
