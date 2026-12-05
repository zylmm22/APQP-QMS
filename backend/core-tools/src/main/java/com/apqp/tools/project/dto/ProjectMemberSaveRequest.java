package com.apqp.tools.project.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 新增 / 修改项目成员。
 *
 * @param userId     用户 ID
 * @param memberRole 项目经理 / 成员 / 只读；留空按「成员」处理
 */
public record ProjectMemberSaveRequest(
        @NotNull(message = "请选择用户")
        Long userId,
        String memberRole
) {
}
