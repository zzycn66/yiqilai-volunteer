package com.yiqilai.volunteer.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(
        String code,
        String message,
        T data,
        String requestId,
        String serverTime,
        List<FieldDetail> details) {

    public record FieldDetail(String field, String reason) {}

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>("OK", "success", data, RequestIds.current(), Instant.now().toString(), null);
    }

    public static <T> ApiResponse<T> error(String code, String message, List<FieldDetail> details) {
        return new ApiResponse<>(code, message, null, RequestIds.current(), Instant.now().toString(), details);
    }

    public static <T> ApiResponse<T> error(String code, String message, T data, List<FieldDetail> details) {
        return new ApiResponse<>(code, message, data, RequestIds.current(), Instant.now().toString(), details);
    }
}
