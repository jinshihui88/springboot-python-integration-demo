package com.example.pyintegration.exception;

/**
 * 调用 Python 过程中的错误分类。
 */
public enum PythonErrorCode {

    /** Python 进程或 HTTP 调用超时。 */
    TIMEOUT,

    /** Python 脚本返回了业务错误（例如除数为 0），通常由调用参数引起。 */
    BUSINESS_ERROR,

    /** Python 脚本异常退出（非业务错误），例如脚本报错、解释器不存在。 */
    SCRIPT_ERROR,

    /** Python 进程输出不是合法 JSON。 */
    INVALID_OUTPUT,

    /** Python HTTP 服务不可达。 */
    SERVICE_UNAVAILABLE,

    /** Python HTTP 服务返回了非 2xx 响应。 */
    REMOTE_ERROR,

    /** 调用线程被中断（例如任务被取消）。 */
    INTERRUPTED
}
