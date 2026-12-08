package com.example.pyintegration.exception;

import org.springframework.http.HttpStatus;

/**
 * 业务异常，携带 HTTP 状态码与业务码。
 */
public class BusinessException extends RuntimeException {

    private final HttpStatus status;

    private final int code;

    public BusinessException(HttpStatus status, String message) {
        super(message);
        this.status = status;
        this.code = status.value();
    }

    public BusinessException(HttpStatus status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.code = status.value();
    }

    public HttpStatus getStatus() {
        return status;
    }

    public int getCode() {
        return code;
    }
}
