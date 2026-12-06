package com.apqp.tools.fmea.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 用户勾选并微调后的 AI 草稿；服务端不采信客户端 AP 和来源字段。 */
public record FmeaAiConfirmRequest(
        @NotEmpty(message = "至少选择一条候选")
        @Size(max = 20, message = "一次最多保存 20 条候选")
        @Valid List<FmeaAiDraft.Candidate> candidates
) {
}
