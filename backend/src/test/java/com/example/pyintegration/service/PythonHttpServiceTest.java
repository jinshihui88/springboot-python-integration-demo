package com.example.pyintegration.service;

import com.example.pyintegration.config.PythonProperties;
import com.example.pyintegration.dto.CalculateRequest;
import com.example.pyintegration.exception.PythonCallException;
import com.example.pyintegration.exception.PythonErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 方式二单元测试：使用 MockRestServiceServer 模拟 Python FastAPI 服务。
 */
class PythonHttpServiceTest {

    private static final String BASE_URL = "http://127.0.0.1:8000";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private MockRestServiceServer server;

    private PythonHttpService service;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();

        PythonProperties properties = new PythonProperties();
        properties.getService().setBaseUrl(BASE_URL);
        service = new PythonHttpService(builder.build(), objectMapper, properties);
    }

    @Test
    @DisplayName("正常调用：返回计算结果")
    void shouldCalculateSuccessfully() {
        server.expect(requestTo(BASE_URL + "/api/calculate"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andRespond(withSuccess("{\"status\":\"success\",\"result\":3.0}", MediaType.APPLICATION_JSON));

        JsonNode result = service.calculate(new CalculateRequest(1.0, 2.0, "add"));

        assertEquals("success", result.get("status").asText());
        assertEquals(3.0, result.get("result").asDouble());
        server.verify();
    }

    @Test
    @DisplayName("Python 返回 400：抛出不可重试异常并透传 detail")
    void shouldThrowNotRetryableWhenPythonReturns400() {
        server.expect(requestTo(BASE_URL + "/api/calculate"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"detail\":\"除数不能为 0\"}"));

        PythonCallException exception = assertThrows(PythonCallException.class,
                () -> service.calculate(new CalculateRequest(1.0, 0.0, "divide")));

        assertEquals(PythonErrorCode.REMOTE_ERROR, exception.getErrorCode());
        assertFalse(exception.isRetryable());
        assertEquals(400, exception.getRemoteStatus());
        assertTrue(exception.getMessage().contains("除数不能为 0"));
        server.verify();
    }

    @Test
    @DisplayName("Python 返回 500：抛出可重试异常")
    void shouldThrowRetryableWhenPythonReturns500() {
        server.expect(requestTo(BASE_URL + "/api/calculate"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"detail\":\"internal error\"}"));

        PythonCallException exception = assertThrows(PythonCallException.class,
                () -> service.calculate(new CalculateRequest(1.0, 2.0, "add")));

        assertEquals(PythonErrorCode.REMOTE_ERROR, exception.getErrorCode());
        assertTrue(exception.isRetryable());
        assertEquals(500, exception.getRemoteStatus());
        server.verify();
    }

    @Test
    @DisplayName("健康检查：返回 Python 服务状态")
    void shouldReturnHealth() {
        server.expect(requestTo(BASE_URL + "/health"))
                .andRespond(withSuccess("{\"status\":\"UP\"}", MediaType.APPLICATION_JSON));

        JsonNode result = service.health();

        assertEquals("UP", result.get("status").asText());
        server.verify();
    }
}
