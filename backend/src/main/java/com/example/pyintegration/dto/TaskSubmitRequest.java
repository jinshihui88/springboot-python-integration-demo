package com.example.pyintegration.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 提交异步任务请求。
 *
 * @param taskType    任务类型，例如 ANALYZE、PREDICT
 * @param payload     任务参数，结构由 taskType 决定
 * @param businessKey 业务幂等键，相同取值重复提交时返回已有任务
 */
public record TaskSubmitRequest(

        @NotBlank(message = "taskType 不能为空")
        @Size(max = 32, message = "taskType 长度不能超过 32")
        String taskType,

        @NotNull(message = "payload 不能为空")
        JsonNode payload,

        @Size(max = 128, message = "businessKey 长度不能超过 128")
        String businessKey
) {
}
