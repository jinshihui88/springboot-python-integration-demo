package com.example.pyintegration.model;

/**
 * 异步任务状态。
 */
public enum TaskStatus {

    /** 已创建，等待 Worker 领取。 */
    PENDING,

    /** Worker 已开始执行。 */
    RUNNING,

    /** 执行成功。 */
    SUCCESS,

    /** 执行失败。 */
    FAILED,

    /** 执行超时。 */
    TIMEOUT,

    /** 已取消。 */
    CANCELLED;

    public boolean isTerminal() {
        return this == SUCCESS || this == FAILED || this == TIMEOUT || this == CANCELLED;
    }
}
