package com.apqp.tools.fmea.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/** AI 候选确认后批量保存；每条都必须带有效结构和显式 S/O/D。 */
public record FmeaRowBulkRequest(
        @NotEmpty(message = "至少选择一条候选")
        @Size(max = 20, message = "一次最多保存 20 条候选")
        List<@Valid FmeaRowSaveRequest> rows
) {
}
