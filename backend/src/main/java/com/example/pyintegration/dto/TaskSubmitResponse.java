package com.example.pyintegration.dto;

import com.example.pyintegration.model.TaskStatus;

import java.time.Instant;

/**
 * 提交异步任务响应。
 *
 * @param taskId    任务 ID
 * @param taskType  任务类型
 * @param status    任务状态
 * @param duplicated 是否命中幂等键（true 表示返回的是已存在的任务）
 * @param createdAt 创建时间
 */
public record TaskSubmitResponse(
        String taskId,
        String taskType,
        TaskStatus status,
        boolean duplicated,
        Instant createdAt
) {
}
