package com.example.pyintegration.service;

import com.example.pyintegration.exception.BusinessException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * 把任务 payload 转换为强类型 DTO 并执行 Bean Validation。
 */
@Component
public class PayloadValidator {

    private final ObjectMapper objectMapper;

    private final Validator validator;

    public PayloadValidator(ObjectMapper objectMapper, Validator validator) {
        this.objectMapper = objectMapper;
        this.validator = validator;
    }

    public <T> T convert(JsonNode payload, Class<T> type) {
        T value;
        try {
            value = objectMapper.treeToValue(payload, type);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(HttpStatus.BAD_REQUEST,
                    "payload 结构不符合 " + type.getSimpleName() + " 要求: " + ex.getOriginalMessage(), ex);
        }
        if (value == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "payload 不能为空");
        }
        Set<ConstraintViolation<T>> violations = validator.validate(value);
        if (!violations.isEmpty()) {
            String message = violations.stream()
                    .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
                    .sorted()
                    .collect(Collectors.joining("; "));
            throw new BusinessException(HttpStatus.BAD_REQUEST, "payload 校验失败: " + message);
        }
        return value;
    }
}
