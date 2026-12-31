package com.enterprise.itsm.shared.api;

public record ApiResponse<T>(
        T data,
        String message,
        int status,
        Meta meta
) {
    public static <T> ApiResponse<T> of(T data, String message, int status, Meta meta) {
        return new ApiResponse<>(data, message, status, meta);
    }
}
