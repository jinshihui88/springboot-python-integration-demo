package com.example.pyintegration.dto;

import com.example.pyintegration.model.TaskStatus;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;

/**
 * 异步任务详情。
 */
public record TaskDetailResponse(
        String taskId,
        String taskType,
        String businessKey,
        TaskStatus status,
        int attempts,
        int maxAttempts,
        Instant createdAt,
        Instant startedAt,
        Instant finishedAt,
        Long durationMs,
        JsonNode payload,
        JsonNode result,
        String errorCode,
        String errorMessage
) {
}
