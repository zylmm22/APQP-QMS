package com.apqp.tools.fmea.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 第 3 层请求：已确认的功能与特性，作为失效链推导的输入。 */
public record FmeaAiFailureRequest(
        @NotEmpty(message = "至少选择一个功能")
        @Size(max = 8, message = "一次最多选择 8 个功能")
        @Valid List<FmeaAiFunctionSelectionRequest.FunctionRef> functions,
        @Size(max = 16, message = "一次最多选择 16 个特性")
        @Valid List<SelectedCharacteristic> characteristics
) {

    public record SelectedCharacteristic(
            @NotBlank(message = "特性必须归属一个功能") String functionDesc,
            @Valid FmeaAiDraft.Characteristic characteristic
    ) {
    }
}
