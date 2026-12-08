package com.example.pyintegration.exception;

/**
 * 调用 Python 失败时抛出的统一异常。
 */
public class PythonCallException extends RuntimeException {

    private final PythonErrorCode errorCode;

    private final boolean retryable;

    private final Integer remoteStatus;

    public PythonCallException(PythonErrorCode errorCode, boolean retryable, String message) {
        this(errorCode, retryable, message, null, null);
    }

    public PythonCallException(PythonErrorCode errorCode, boolean retryable, String message, Throwable cause) {
        this(errorCode, retryable, message, null, cause);
    }

    public PythonCallException(PythonErrorCode errorCode,
                               boolean retryable,
                               String message,
                               Integer remoteStatus,
                               Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
        this.retryable = retryable;
        this.remoteStatus = remoteStatus;
    }

    public PythonErrorCode getErrorCode() {
        return errorCode;
    }

    public boolean isRetryable() {
        return retryable;
    }

    /** Python 服务返回的原始 HTTP 状态码，仅 REMOTE_ERROR 时可能有值。 */
    public Integer getRemoteStatus() {
        return remoteStatus;
    }
}
