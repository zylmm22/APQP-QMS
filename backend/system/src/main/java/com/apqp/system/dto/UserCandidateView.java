package com.apqp.system.dto;

/** 项目成员选择器使用的最小用户摘要，不暴露密码及管理字段。 */
public record UserCandidateView(
        Long id,
        String username,
        String displayName,
        String deptName
) {
}
