package com.apqp.tools.project.service;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.tools.project.entity.ApqpProject;
import com.apqp.tools.project.entity.ProjectForceDeleteAudit;
import com.apqp.tools.project.mapper.ProjectForceDeleteAuditMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

/**
 * 管理员受控强制删除项目。
 *
 * <p>普通 {@code DELETE /api/projects/{id}} 仍只允许删除精确空白骨架；
 * 本服务是单独入口：必须先预览逐表数量、输入项目编号，并在事务内锁定项目行后
 * 按依赖顺序硬删除全部项目级记录。系统级角色、部门、权限、AP 矩阵和共享量具不删除。</p>
 *
 * <p>删除成功后写入独立审计表，记录操作人、项目编号/名称和逐表删除数量。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectForceDeleteService {

    private final JdbcTemplate jdbc;
    private final ProjectLifecycleService lifecycleService;
    private final ProjectAccessService accessService;
    private final ProjectForceDeleteAuditMapper auditMapper;
    private final ObjectMapper objectMapper;
    private final ProjectDataCascade cascade;

    public Preview preview(Long projectId) {
        requireAdmin();
        Map<String, Object> project = project(projectId);
        Map<String, Integer> counts = counts(projectId);
        return new Preview(projectId, String.valueOf(project.get("code")),
                project.get("name") == null ? null : String.valueOf(project.get("name")),
                project.get("business_started") == null ? 0
                        : ((Number) project.get("business_started")).intValue(),
                counts, total(counts));
    }

    @Transactional
    public Result forceDelete(Long projectId, String confirmCode, String reason) {
        requireAdmin();
        ApqpProject project = lifecycleService.lockAlive(projectId);
        String code = project.getCode();
        if (!StringUtils.hasText(confirmCode) || !code.equals(confirmCode.trim())) {
            throw new BizException("请输入项目编号 " + code + " 确认永久删除");
        }
        Map<String, Integer> deleted = deleteAll(projectId);
        int total = total(deleted);

        ProjectForceDeleteAudit audit = new ProjectForceDeleteAudit();
        audit.setProjectId(projectId);
        audit.setProjectCode(code);
        audit.setProjectName(project.getName());
        audit.setOperator(operator());
        audit.setDeletedCounts(toJson(deleted));
        audit.setReason(StringUtils.hasText(reason) ? reason.trim() : null);
        auditMapper.insert(audit);

        accessService.invalidateProject(projectId);
        log.warn("管理员 {} 强制删除项目 {}（id={}）：{} 条记录，原因：{}",
                audit.getOperator(), code, projectId, total,
                StringUtils.hasText(reason) ? reason.trim() : "未填写");
        return new Result(projectId, code, project.getName(), total, deleted, audit.getId());
    }

    private Map<String, Integer> counts(Long projectId) {
        return cascade.counts(projectId);
    }

    /** 按依赖顺序硬删除；清单由 {@link ProjectDataCascade} 统一维护。 */
    private Map<String, Integer> deleteAll(Long projectId) {
        return cascade.deleteAll(projectId);
    }

    private Map<String, Object> project(Long projectId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, code, name, business_started FROM apqp_project WHERE id = ? AND deleted = 0",
                projectId);
        if (rows.isEmpty()) {
            throw new BizException(404, "项目不存在或已删除");
        }
        return rows.getFirst();
    }

    private int total(Map<String, Integer> counts) {
        return counts.values().stream().mapToInt(Integer::intValue).sum();
    }

    private String toJson(Map<String, Integer> counts) {
        try {
            return objectMapper.writeValueAsString(counts);
        } catch (Exception exception) {
            return counts.toString();
        }
    }

    private String operator() {
        try {
            Object username = StpUtil.getSession().get("username");
            if (username != null && StringUtils.hasText(username.toString())) {
                return username.toString();
            }
        } catch (Exception ignored) {
            // 测试或会话存储不可用时退回登录 ID
        }
        return StpUtil.getLoginIdAsString();
    }

    private void requireAdmin() {
        if (!StpUtil.hasRole("admin")) {
            throw new BizException(403, "只有系统管理员可以强制删除项目");
        }
    }

    public record Preview(Long projectId, String code, String name, int businessStarted,
                          Map<String, Integer> counts, int total) {
    }

    public record Result(Long projectId, String code, String name, int totalDeleted,
                         Map<String, Integer> deletedCounts, Long auditId) {
    }
}
