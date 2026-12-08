package com.example.pyintegration.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Python 计算结果。
 *
 * @param status 固定为 success
 * @param result 计算结果
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CalculateResponse(String status, double result) {
}
