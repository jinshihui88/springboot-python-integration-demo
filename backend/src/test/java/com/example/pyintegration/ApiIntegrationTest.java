package com.example.pyintegration;

import com.example.pyintegration.dto.TaskDetailResponse;
import com.example.pyintegration.dto.TaskSubmitRequest;
import com.example.pyintegration.dto.TaskSubmitResponse;
import com.example.pyintegration.model.TaskStatus;
import com.example.pyintegration.service.TaskService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 接口集成测试：真实启动 Spring 上下文与 Python 进程。
 */
@SpringBootTest
@AutoConfigureMockMvc
class ApiIntegrationTest {

    private static final String EXECUTABLE =
            System.getProperty("python.executable", "C:/Python315/python.exe");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TaskService taskService;

    @Test
    @DisplayName("方式一：计算成功")
    void shouldCalculateThroughProcess() throws Exception {
        assumePythonAvailable();

        mockMvc.perform(post("/api/process/calculate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"a\":1,\"b\":2,\"operation\":\"add\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("success"))
                .andExpect(jsonPath("$.data.result").value(3.0))
                .andExpect(jsonPath("$.requestId").isNotEmpty());
    }

    @Test
    @DisplayName("方式一：除数为 0 返回 400，并携带 Python 的错误信息")
    void shouldReturnBadRequestWhenDivideByZero() throws Exception {
        assumePythonAvailable();

        mockMvc.perform(post("/api/process/calculate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"a\":1,\"b\":0,\"operation\":\"divide\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("除数不能为 0"));
    }

    @Test
    @DisplayName("参数校验：非法 operation 返回 400")
    void shouldRejectInvalidOperation() throws Exception {
        mockMvc.perform(post("/api/process/calculate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"a\":1,\"b\":2,\"operation\":\"pow\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    @DisplayName("参数校验：缺少字段返回 400")
    void shouldRejectMissingField() throws Exception {
        mockMvc.perform(post("/api/process/calculate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"a\":1,\"operation\":\"add\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("方式三：提交异步任务并轮询到 SUCCESS")
    void shouldSubmitTaskAndPollUntilSuccess() throws Exception {
        assumePythonAvailable();

        ObjectNode payload = objectMapper.createObjectNode();
        payload.putArray("values").add(10).add(20).add(30);

        MvcResult submitResult = mockMvc.perform(post("/api/tasks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new TaskSubmitRequest("ANALYZE", payload, "integration-test-1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.taskId").isNotEmpty())
                .andReturn();

        JsonNode response = objectMapper.readTree(submitResult.getResponse().getContentAsString());
        String taskId = response.at("/data/taskId").asText();
        assertNotNull(taskId);

        TaskDetailResponse detail = awaitTerminal(taskId);
        assertEquals(TaskStatus.SUCCESS, detail.status());
        assertEquals(3, detail.result().get("count").asInt());
        assertEquals(60.0, detail.result().get("sum").asDouble());
    }

    @Test
    @DisplayName("方式三：不支持的任务类型返回 400")
    void shouldRejectUnsupportedTaskType() throws Exception {
        mockMvc.perform(post("/api/tasks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskType\":\"UNKNOWN\",\"payload\":{}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    @DisplayName("方式三：payload 校验失败返回 400")
    void shouldRejectInvalidPayload() throws Exception {
        mockMvc.perform(post("/api/tasks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskType\":\"ANALYZE\",\"payload\":{\"values\":[]}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    @DisplayName("任务不存在返回 404")
    void shouldReturnNotFoundForUnknownTask() throws Exception {
        mockMvc.perform(get("/api/tasks/not-exists"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("环境自检接口可用")
    void shouldReturnPythonEnvironment() throws Exception {
        mockMvc.perform(get("/api/python/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.executable").isNotEmpty())
                .andExpect(jsonPath("$.data.scriptsDirAvailable").value(true));
    }

    private void assumePythonAvailable() {
        Assumptions.assumeTrue(Files.isRegularFile(Paths.get(EXECUTABLE)),
                "未找到 Python 解释器，跳过需要 Python 的测试: " + EXECUTABLE);
    }

    private TaskDetailResponse awaitTerminal(String taskId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            TaskDetailResponse detail = taskService.detail(taskId);
            if (detail.status().isTerminal()) {
                return detail;
            }
            Thread.sleep(50);
        }
        return taskService.detail(taskId);
    }
}
