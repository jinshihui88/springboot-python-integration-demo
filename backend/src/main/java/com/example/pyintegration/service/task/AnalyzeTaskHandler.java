package com.example.pyintegration.service.task;

import com.example.pyintegration.dto.AnalyzeRequest;
import com.example.pyintegration.service.PayloadValidator;
import com.example.pyintegration.service.PythonProcessService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

/**
 * 统计分析任务：通过 ProcessBuilder 调用 analyze.py。
 */
@Component
public class AnalyzeTaskHandler implements PythonTaskHandler {

    public static final String TASK_TYPE = "ANALYZE";

    private static final String SCRIPT_NAME = "analyze.py";

    private final PythonProcessService processService;

    private final PayloadValidator payloadValidator;

    public AnalyzeTaskHandler(PythonProcessService processService, PayloadValidator payloadValidator) {
        this.processService = processService;
        this.payloadValidator = payloadValidator;
    }

    @Override
    public String taskType() {
        return TASK_TYPE;
    }

    @Override
    public void validate(JsonNode payload) {
        payloadValidator.convert(payload, AnalyzeRequest.class);
    }

    @Override
    public JsonNode execute(JsonNode payload) {
        JsonNode node = processService.execute(SCRIPT_NAME, payload);
        return node.has("data") ? node.get("data") : node;
    }
}
