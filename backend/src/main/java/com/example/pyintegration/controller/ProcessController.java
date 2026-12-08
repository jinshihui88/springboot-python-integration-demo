package com.example.pyintegration.controller;

import com.example.pyintegration.common.ApiResponse;
import com.example.pyintegration.dto.CalculateRequest;
import com.example.pyintegration.dto.CalculateResponse;
import com.example.pyintegration.service.PythonProcessService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 方式一：ProcessBuilder 调用本地 Python 脚本。
 */
@RestController
@RequestMapping("/api/process")
public class ProcessController {

    private final PythonProcessService processService;

    private final ObjectMapper objectMapper;

    public ProcessController(PythonProcessService processService, ObjectMapper objectMapper) {
        this.processService = processService;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/calculate")
    public ApiResponse<CalculateResponse> calculate(@Valid @RequestBody CalculateRequest request) {
        JsonNode node = processService.execute("calculate.py", objectMapper.valueToTree(request));
        return ApiResponse.ok(objectMapper.convertValue(node, CalculateResponse.class));
    }
}
