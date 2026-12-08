package com.example.pyintegration.controller;

import com.example.pyintegration.common.ApiResponse;
import com.example.pyintegration.service.PythonEnvironmentService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Python 运行环境自检接口。
 */
@RestController
@RequestMapping("/api/python")
public class PythonHealthController {

    private final PythonEnvironmentService environmentService;

    public PythonHealthController(PythonEnvironmentService environmentService) {
        this.environmentService = environmentService;
    }

    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        return ApiResponse.ok(environmentService.check());
    }
}
