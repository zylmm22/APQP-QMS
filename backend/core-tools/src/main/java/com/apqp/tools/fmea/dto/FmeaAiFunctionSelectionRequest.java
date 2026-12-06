package com.apqp.tools.fmea.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 第 2 层请求：已确认的功能列表，作为特性推导的输入。 */
public record FmeaAiFunctionSelectionRequest(
        @NotEmpty(message = "至少选择一个功能")
        @Size(max = 8, message = "一次最多选择 8 个功能")
        @Valid List<FunctionRef> functions
) {

    public record FunctionRef(
            @NotBlank(message = "功能描述不能为空") String functionDesc,
            String functionCategory,
            String requirement
    ) {
    }
}
