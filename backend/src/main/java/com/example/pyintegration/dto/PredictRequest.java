package com.example.pyintegration.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 模型预测请求（方式二与方式三共用）。
 *
 * @param features 特征值列表
 * @param delayMs  模拟耗时，便于观察异步任务状态流转
 */
public record PredictRequest(

        @NotEmpty(message = "features 不能为空")
        @Size(max = 100, message = "features 最多 100 个元素")
        List<Double> features,

        @Min(value = 0, message = "delayMs 不能小于 0")
        @Max(value = 60000, message = "delayMs 不能大于 60000")
        Integer delayMs
) {
}
