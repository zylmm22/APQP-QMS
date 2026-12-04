package com.apqp.tools.project.dto;

/**
 * 项目成员视图：带上用户显示名，前端直接渲染，不用再逐个查用户。
 *
 * @param id         成员记录 ID
 * @param userId     用户 ID
 * @param username   登录名
 * @param displayName 姓名
 * @param deptName   部门名（可为空）
 * @param memberRole 项目经理 / 成员 / 只读
 */
public record ProjectMemberView(
        Long id,
        Long userId,
        String username,
        String displayName,
        String deptName,
        String memberRole
) {
}
