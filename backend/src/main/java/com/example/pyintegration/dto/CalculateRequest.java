package com.example.pyintegration.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * 四则运算请求，方式一与方式二共用。
 *
 * @param a         左操作数
 * @param b         右操作数
 * @param operation 运算类型，仅允许 add / subtract / multiply / divide
 */
public record CalculateRequest(

        @NotNull(message = "a 不能为空")
        Double a,

        @NotNull(message = "b 不能为空")
        Double b,

        @NotBlank(message = "operation 不能为空")
        @Pattern(regexp = "add|subtract|multiply|divide", message = "operation 仅支持 add、subtract、multiply、divide")
        String operation
) {
}
