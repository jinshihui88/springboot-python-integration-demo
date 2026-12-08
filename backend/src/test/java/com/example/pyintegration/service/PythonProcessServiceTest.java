package com.example.pyintegration.service;

import com.example.pyintegration.config.PythonProperties;
import com.example.pyintegration.exception.BusinessException;
import com.example.pyintegration.exception.PythonCallException;
import com.example.pyintegration.exception.PythonErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 方式一单元测试：真实启动 Python 进程执行脚本。
 */
class PythonProcessServiceTest {

    private static final String EXECUTABLE =
            System.getProperty("python.executable", "C:/Python315/python.exe");

    private final ObjectMapper objectMapper = new ObjectMapper();

    private PythonProcessService service;

    @BeforeEach
    void setUp() {
        Assumptions.assumeTrue(Files.isRegularFile(Paths.get(EXECUTABLE)),
                "未找到 Python 解释器，跳过进程调用测试: " + EXECUTABLE);

        PythonProperties properties = new PythonProperties();
        properties.setExecutable(EXECUTABLE);
        properties.setScriptsDir("../python/scripts");
        properties.getProcess().setTimeout(Duration.ofSeconds(20));
        service = new PythonProcessService(objectMapper, properties, new ScriptPathResolver(properties));
    }

    @Test
    @DisplayName("正常计算：返回 success 与结果")
    void shouldCalculateSuccessfully() {
        JsonNode result = service.execute("calculate.py", calculatePayload(1.5, 2.5, "add"));

        assertEquals("success", result.get("status").asText());
        assertEquals(4.0, result.get("result").asDouble());
    }

    @Test
    @DisplayName("业务错误：除数为 0 时抛出不可重试的 BUSINESS_ERROR")
    void shouldThrowBusinessErrorWhenDivideByZero() {
        PythonCallException exception = assertThrows(PythonCallException.class,
                () -> service.execute("calculate.py", calculatePayload(1, 0, "divide")));

        assertEquals(PythonErrorCode.BUSINESS_ERROR, exception.getErrorCode());
        assertFalse(exception.isRetryable());
        assertEquals("除数不能为 0", exception.getMessage());
    }

    @Test
    @DisplayName("脚本名非法：拒绝目录穿越")
    void shouldRejectIllegalScriptName() {
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.execute("../evil.py", objectMapper.createObjectNode()));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
    }

    @Test
    @DisplayName("脚本不存在：返回 404")
    void shouldRejectMissingScript() {
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.execute("not-exists.py", objectMapper.createObjectNode()));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
    }

    @Test
    @DisplayName("统计分析：返回统计指标")
    void shouldAnalyzeValues() {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.putArray("values").add(1).add(2).add(3).add(4);

        JsonNode result = service.execute("analyze.py", payload);

        assertEquals("success", result.get("status").asText());
        JsonNode data = result.get("data");
        assertEquals(4, data.get("count").asInt());
        assertEquals(10.0, data.get("sum").asDouble());
        assertEquals(2.5, data.get("mean").asDouble());
        assertEquals(1.0, data.get("min").asDouble());
        assertEquals(4.0, data.get("max").asDouble());
    }

    @Test
    @DisplayName("超时：强制结束进程并抛出不可重试的 TIMEOUT")
    void shouldThrowTimeoutWhenScriptTooSlow() {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.putArray("values").add(1).add(2);
        payload.put("delayMs", 5000);

        PythonCallException exception = assertThrows(PythonCallException.class,
                () -> service.execute("analyze.py", payload, Duration.ofSeconds(1)));

        assertEquals(PythonErrorCode.TIMEOUT, exception.getErrorCode());
        assertFalse(exception.isRetryable());
    }

    private JsonNode calculatePayload(double a, double b, String operation) {
        return objectMapper.createObjectNode()
                .put("a", a)
                .put("b", b)
                .put("operation", operation);
    }
}
