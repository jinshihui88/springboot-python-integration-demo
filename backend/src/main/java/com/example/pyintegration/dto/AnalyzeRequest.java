package com.example.pyintegration.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 批量统计分析请求（方式一与方式三共用）。
 *
 * @param values  待统计的数值列表
 * @param delayMs 模拟耗时，便于观察异步任务状态流转
 */
public record AnalyzeRequest(

        @NotEmpty(message = "values 不能为空")
        @Size(max = 100000, message = "values 最多 100000 个元素")
        List<Double> values,

        @Min(value = 0, message = "delayMs 不能小于 0")
        @Max(value = 60000, message = "delayMs 不能大于 60000")
        Integer delayMs
) {
}
