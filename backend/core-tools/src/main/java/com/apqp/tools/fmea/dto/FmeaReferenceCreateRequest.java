package com.apqp.tools.fmea.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/** 手工勾选失效原因 / 后果后批量建立引用。 */
public record FmeaReferenceCreateRequest(
        @NotNull Long sourceRowId,
        @NotBlank String linkType,
        @NotEmpty List<@Valid Item> items
) {
    public record Item(
            @NotBlank String targetKind,
            Long targetRowId,
            Long targetStructureId,
            String targetDescription,
            Integer targetSeverity
    ) {
    }
}
