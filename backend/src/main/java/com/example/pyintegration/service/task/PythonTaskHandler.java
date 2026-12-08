package com.example.pyintegration.service.task;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 异步任务处理器。每种任务类型对应一个实现，由 {@code TaskService} 按 taskType 路由。
 */
public interface PythonTaskHandler {

    /** 任务类型，例如 ANALYZE、PREDICT。 */
    String taskType();

    /** 提交任务时同步校验 payload，校验失败直接返回 400。 */
    void validate(JsonNode payload);

    /** 执行任务并返回结果 JSON。 */
    JsonNode execute(JsonNode payload);
}
