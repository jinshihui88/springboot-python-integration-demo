package com.example.pyintegration.service.task;

import com.example.pyintegration.dto.PredictRequest;
import com.example.pyintegration.service.PayloadValidator;
import com.example.pyintegration.service.PythonHttpService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

/**
 * 模型预测任务：通过 HTTP 调用 Python FastAPI 服务。
 */
@Component
public class PredictTaskHandler implements PythonTaskHandler {

    public static final String TASK_TYPE = "PREDICT";

    private final PythonHttpService httpService;

    private final PayloadValidator payloadValidator;

    public PredictTaskHandler(PythonHttpService httpService, PayloadValidator payloadValidator) {
        this.httpService = httpService;
        this.payloadValidator = payloadValidator;
    }

    @Override
    public String taskType() {
        return TASK_TYPE;
    }

    @Override
    public void validate(JsonNode payload) {
        payloadValidator.convert(payload, PredictRequest.class);
    }

    @Override
    public JsonNode execute(JsonNode payload) {
        PredictRequest request = payloadValidator.convert(payload, PredictRequest.class);
        return httpService.predict(request);
    }
}
