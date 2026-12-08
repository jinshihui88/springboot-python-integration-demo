package com.example.pyintegration.controller;

import com.example.pyintegration.common.ApiResponse;
import com.example.pyintegration.dto.CalculateRequest;
import com.example.pyintegration.dto.CalculateResponse;
import com.example.pyintegration.dto.PredictRequest;
import com.example.pyintegration.dto.PredictResponse;
import com.example.pyintegration.service.PythonHttpService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 方式二：HTTP/REST 调用 Python FastAPI 服务。
 */
@RestController
@RequestMapping("/api/http")
public class HttpController {

    private final PythonHttpService httpService;

    private final ObjectMapper objectMapper;

    public HttpController(PythonHttpService httpService, ObjectMapper objectMapper) {
        this.httpService = httpService;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/calculate")
    public ApiResponse<CalculateResponse> calculate(@Valid @RequestBody CalculateRequest request) {
        JsonNode node = httpService.calculate(request);
        return ApiResponse.ok(objectMapper.convertValue(node, CalculateResponse.class));
    }

    @PostMapping("/predict")
    public ApiResponse<PredictResponse> predict(@Valid @RequestBody PredictRequest request) {
        JsonNode node = httpService.predict(request);
        return ApiResponse.ok(objectMapper.convertValue(node, PredictResponse.class));
    }
}
