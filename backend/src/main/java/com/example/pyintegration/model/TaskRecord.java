package com.example.pyintegration.model;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;

/**
 * 异步任务记录（不可变），每次状态变更都生成新实例，由仓储原子替换。
 *
 * @param taskId      任务 ID
 * @param taskType    任务类型
 * @param businessKey 业务幂等键，可为空
 * @param payload     任务参数
 * @param status      当前状态
 * @param attempts    已执行次数
 * @param maxAttempts 最大尝试次数
 * @param createdAt   创建时间
 * @param startedAt   最近一次开始执行时间
 * @param finishedAt  结束时间
 * @param result      执行结果
 * @param errorCode   错误码
 * @param errorMessage 错误摘要
 */
public record TaskRecord(
        String taskId,
        String taskType,
        String businessKey,
        JsonNode payload,
        TaskStatus status,
        int attempts,
        int maxAttempts,
        Instant createdAt,
        Instant startedAt,
        Instant finishedAt,
        JsonNode result,
        String errorCode,
        String errorMessage
) {

    public static TaskRecord pending(String taskId,
                                     String taskType,
                                     String businessKey,
                                     JsonNode payload,
                                     int maxAttempts,
                                     Instant createdAt) {
        return new TaskRecord(taskId, taskType, businessKey, payload,
                TaskStatus.PENDING, 0, maxAttempts, createdAt,
                null, null, null, null, null);
    }

    public TaskRecord withRunning(int attempt, Instant startedAt) {
        return new TaskRecord(taskId, taskType, businessKey, payload,
                TaskStatus.RUNNING, attempt, maxAttempts, createdAt,
                startedAt, null, null, null, null);
    }

    public TaskRecord withSuccess(JsonNode result, Instant finishedAt) {
        return new TaskRecord(taskId, taskType, businessKey, payload,
                TaskStatus.SUCCESS, attempts, maxAttempts, createdAt,
                startedAt, finishedAt, result, null, null);
    }

    public TaskRecord withFailure(TaskStatus status, String errorCode, String errorMessage, Instant finishedAt) {
        return new TaskRecord(taskId, taskType, businessKey, payload,
                status, attempts, maxAttempts, createdAt,
                startedAt, finishedAt, null, errorCode, errorMessage);
    }

    public TaskRecord withCancelled(Instant finishedAt) {
        return new TaskRecord(taskId, taskType, businessKey, payload,
                TaskStatus.CANCELLED, attempts, maxAttempts, createdAt,
                startedAt, finishedAt, null, "CANCELLED", "任务已被取消");
    }

    public boolean isTerminal() {
        return status.isTerminal();
    }

    /** 执行耗时（毫秒），未结束返回 null。 */
    public Long durationMs() {
        if (startedAt == null || finishedAt == null) {
            return null;
        }
        return finishedAt.toEpochMilli() - startedAt.toEpochMilli();
    }
}
