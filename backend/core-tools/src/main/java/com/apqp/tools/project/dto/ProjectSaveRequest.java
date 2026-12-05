package com.apqp.tools.project.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

public record ProjectSaveRequest(
        @NotBlank(message = "项目编号不能为空") @Size(max = 64) String code,
        @NotBlank(message = "项目名称不能为空") @Size(max = 200) String name,
        @Size(max = 200) String customer,
        @Size(max = 100) String partNo,
        @Size(max = 200) String productName,
        @Size(max = 64) String owner,
        LocalDate startDate) {
}
