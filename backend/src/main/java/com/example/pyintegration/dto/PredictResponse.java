package com.example.pyintegration.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 模型预测结果。
 *
 * @param modelCode 模型编码
 * @param score     风险评分，0~1
 * @param level     风险等级
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PredictResponse(String modelCode, double score, String level) {
}
