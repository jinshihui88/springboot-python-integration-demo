package com.example.pyintegration.service;

import com.example.pyintegration.config.PythonProperties;
import com.example.pyintegration.dto.CalculateRequest;
import com.example.pyintegration.dto.PredictRequest;
import com.example.pyintegration.exception.PythonCallException;
import com.example.pyintegration.exception.PythonErrorCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

/**
 * 方式二：通过 HTTP/REST 调用独立的 Python FastAPI 服务。
 */
@Service
public class PythonHttpService {

    private static final Logger log = LoggerFactory.getLogger(PythonHttpService.class);

    private static final int MAX_MESSAGE_LENGTH = 500;

    private final RestClient restClient;

    private final ObjectMapper objectMapper;

    private final PythonProperties properties;

    public PythonHttpService(RestClient pythonRestClient, ObjectMapper objectMapper, PythonProperties properties) {
        this.restClient = pythonRestClient;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    /** 调用 Python 四则运算接口。 */
    public JsonNode calculate(CalculateRequest request) {
        return post("/api/calculate", request);
    }

    /** 调用 Python 模型预测接口。 */
    public JsonNode predict(PredictRequest request) {
        return post("/api/predict", request);
    }

    /** 调用 Python 健康检查接口。 */
    public JsonNode health() {
        try {
            JsonNode node = restClient.get().uri("/health").retrieve().body(JsonNode.class);
            return node == null ? objectMapper.createObjectNode() : node;
        } catch (RestClientResponseException ex) {
            throw new PythonCallException(PythonErrorCode.REMOTE_ERROR, false,
                    "Python 健康检查失败: " + extractDetail(ex), ex.getStatusCode().value(), ex);
        } catch (ResourceAccessException ex) {
            throw unavailable(ex);
        }
    }

    private JsonNode post(String uri, Object body) {
        try {
            JsonNode node = restClient.post()
                    .uri(uri)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
            if (node == null) {
                throw new PythonCallException(PythonErrorCode.INVALID_OUTPUT, false,
                        "Python 服务返回空响应: " + uri);
            }
            return node;
        } catch (HttpClientErrorException ex) {
            // 4xx：参数问题，不重试
            throw new PythonCallException(PythonErrorCode.REMOTE_ERROR, false,
                    "Python 服务返回参数错误: " + extractDetail(ex), ex.getStatusCode().value(), ex);
        } catch (HttpServerErrorException ex) {
            // 5xx：服务端临时故障，可重试
            throw new PythonCallException(PythonErrorCode.REMOTE_ERROR, true,
                    "Python 服务内部错误: " + extractDetail(ex), ex.getStatusCode().value(), ex);
        } catch (ResourceAccessException ex) {
            throw unavailable(ex);
        }
    }

    private PythonCallException unavailable(ResourceAccessException ex) {
        Throwable cause = ex.getMostSpecificCause();
        if (cause instanceof SocketTimeoutException) {
            // 读取超时默认不重试，避免长耗时请求被重复提交
            return new PythonCallException(PythonErrorCode.TIMEOUT, false,
                    "调用 Python 服务超时: " + properties.getService().getBaseUrl(), ex);
        }
        return new PythonCallException(PythonErrorCode.SERVICE_UNAVAILABLE, true,
                "Python 服务不可达（" + properties.getService().getBaseUrl() + "），请确认已启动: " + cause.getMessage(), ex);
    }

    /** 提取 FastAPI 返回的 detail 字段，避免把完整响应体抛给客户端。 */
    private String extractDetail(RestClientResponseException ex) {
        String body = ex.getResponseBodyAsString(StandardCharsets.UTF_8);
        if (body == null || body.isBlank()) {
            return ex.getStatusText();
        }
        try {
            JsonNode node = objectMapper.readTree(body);
            JsonNode detail = node.get("detail");
            if (detail != null && !detail.isNull()) {
                return detail.isTextual() ? detail.asText() : abbreviate(detail.toString());
            }
        } catch (JsonProcessingException ignored) {
            // 非 JSON 响应，走下面的兜底逻辑
        }
        return abbreviate(body);
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        return trimmed.length() <= MAX_MESSAGE_LENGTH ? trimmed : trimmed.substring(0, MAX_MESSAGE_LENGTH) + "...";
    }
}
