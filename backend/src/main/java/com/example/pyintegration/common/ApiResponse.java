package com.example.pyintegration.common;

import org.slf4j.MDC;

import java.time.Instant;

/**
 * 统一响应结构。
 *
 * @param code      业务码，0 表示成功
 * @param message   提示信息
 * @param data      业务数据
 * @param requestId 请求追踪 ID，与日志中的 req= 一致
 * @param timestamp 响应时间
 */
public record ApiResponse<T>(int code, String message, T data, String requestId, Instant timestamp) {

    public static final String REQUEST_ID_KEY = "requestId";

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(0, "success", data, currentRequestId(), Instant.now());
    }

    public static <T> ApiResponse<T> fail(int code, String message) {
        return new ApiResponse<>(code, message, null, currentRequestId(), Instant.now());
    }

    private static String currentRequestId() {
        return MDC.get(REQUEST_ID_KEY);
    }
}
