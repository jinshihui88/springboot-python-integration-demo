package com.example.pyintegration.controller;

import com.example.pyintegration.common.ApiResponse;
import com.example.pyintegration.dto.TaskDetailResponse;
import com.example.pyintegration.dto.TaskSubmitRequest;
import com.example.pyintegration.dto.TaskSubmitResponse;
import com.example.pyintegration.service.TaskService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 方式三：异步任务接口。提交后立即返回 taskId，客户端轮询查询状态与结果。
 */
@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    private final TaskService taskService;

    public TaskController(TaskService taskService) {
        this.taskService = taskService;
    }

    /** 提交任务。 */
    @PostMapping
    public ApiResponse<TaskSubmitResponse> submit(@Valid @RequestBody TaskSubmitRequest request) {
        return ApiResponse.ok(taskService.submit(request));
    }

    /** 查询任务详情。 */
    @GetMapping("/{taskId}")
    public ApiResponse<TaskDetailResponse> detail(@PathVariable String taskId) {
        return ApiResponse.ok(taskService.detail(taskId));
    }

    /** 查询最近任务列表。 */
    @GetMapping
    public ApiResponse<List<TaskDetailResponse>> list(@RequestParam(defaultValue = "20") int limit) {
        return ApiResponse.ok(taskService.list(limit));
    }

    /** 取消任务。 */
    @PostMapping("/{taskId}/cancel")
    public ApiResponse<TaskDetailResponse> cancel(@PathVariable String taskId) {
        return ApiResponse.ok(taskService.cancel(taskId));
    }

    /** 支持的任务类型。 */
    @GetMapping("/types")
    public ApiResponse<List<String>> types() {
        return ApiResponse.ok(taskService.supportedTaskTypes());
    }
}
