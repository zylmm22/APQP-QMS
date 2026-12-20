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

import java.util.LinkedHashMap;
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
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("项目", count("SELECT COUNT(*) FROM apqp_project WHERE id = ?", projectId));
        counts.put("阶段", count("SELECT COUNT(*) FROM apqp_stage WHERE project_id = ?", projectId));
        counts.put("交付物", count("SELECT COUNT(*) FROM apqp_deliverable WHERE project_id = ?", projectId));
        counts.put("PFD 流程", count("SELECT COUNT(*) FROM biz_process_flow WHERE project_id = ?", projectId));
        counts.put("PFD 工序", count("SELECT COUNT(*) FROM biz_process_step WHERE flow_id IN "
                + "(SELECT id FROM biz_process_flow WHERE project_id = ?)", projectId));
        counts.put("PFD 连线", count("SELECT COUNT(*) FROM biz_step_link WHERE flow_id IN "
                + "(SELECT id FROM biz_process_flow WHERE project_id = ?)", projectId));
        counts.put("产品结构节点", count("SELECT COUNT(*) FROM biz_product_node WHERE project_id = ?", projectId));
        counts.put("产品结构图", count("SELECT COUNT(*) FROM biz_product_structure_image WHERE project_id = ?", projectId));
        counts.put("FMEA 头", count("SELECT COUNT(*) FROM fmea_header WHERE project_id = ?", projectId));
        counts.put("FMEA 结构", count("SELECT COUNT(*) FROM fmea_structure WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?)", projectId));
        counts.put("FMEA 行", count("SELECT COUNT(*) FROM fmea_row WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?)", projectId));
        counts.put("FMEA 特性", count("SELECT COUNT(*) FROM fmea_characteristic WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?) OR structure_id IN "
                + "(SELECT id FROM fmea_structure WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?))", projectId, projectId));
        counts.put("FMEA 措施", count("SELECT COUNT(*) FROM fmea_action WHERE row_id IN "
                + "(SELECT id FROM fmea_row WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?))", projectId));
        counts.put("控制计划", count("SELECT COUNT(*) FROM control_plan WHERE project_id = ?", projectId));
        counts.put("控制计划行", count("SELECT COUNT(*) FROM cp_row WHERE cp_id IN "
                + "(SELECT id FROM control_plan WHERE project_id = ?)", projectId));
        counts.put("SPC 监控项", count("SELECT COUNT(*) FROM spc_measurement WHERE project_id = ?", projectId));
        counts.put("SPC 子组", count("SELECT COUNT(*) FROM spc_subgroup WHERE measurement_id IN "
                + "(SELECT id FROM spc_measurement WHERE project_id = ?)", projectId));
        counts.put("MSA 研究", count("SELECT COUNT(*) FROM msa_study WHERE project_id = ?", projectId));
        counts.put("MSA 计划", count("SELECT COUNT(*) FROM msa_plan WHERE project_id = ? "
                + "OR origin_deliverable_id IN (SELECT id FROM apqp_deliverable WHERE project_id = ?)",
                projectId, projectId));
        counts.put("PPAP 提交", count("SELECT COUNT(*) FROM ppap_submission WHERE project_id = ?", projectId));
        counts.put("PPAP 要素", count("SELECT COUNT(*) FROM ppap_element WHERE project_id = ?", projectId));
        counts.put("PPAP 包", count("SELECT COUNT(*) FROM ppap_package WHERE project_id = ?", projectId));
        counts.put("平面图", count("SELECT COUNT(*) FROM biz_floor_plan WHERE project_id = ?", projectId));
        counts.put("平面图图元", count("SELECT COUNT(*) FROM biz_floor_marker WHERE plan_id IN "
                + "(SELECT id FROM biz_floor_plan WHERE project_id = ?)", projectId));
        counts.put("项目成员", count("SELECT COUNT(*) FROM apqp_project_member WHERE project_id = ?", projectId));
        counts.put("项目可见性", count("SELECT COUNT(*) FROM apqp_project_visibility WHERE project_id = ?", projectId));
        return counts;
    }

    /** 按依赖顺序硬删除；包含逻辑删除历史，避免留下孤儿数据。 */
    private Map<String, Integer> deleteAll(Long projectId) {
        Map<String, Integer> deleted = new LinkedHashMap<>();
        deleted.put("平面图图元", delete("DELETE FROM biz_floor_marker WHERE plan_id IN "
                + "(SELECT id FROM biz_floor_plan WHERE project_id = ?)", projectId));
        deleted.put("平面图", delete("DELETE FROM biz_floor_plan WHERE project_id = ?", projectId));
        deleted.put("MSA 计划", delete("DELETE FROM msa_plan WHERE project_id = ? "
                + "OR origin_deliverable_id IN (SELECT id FROM apqp_deliverable WHERE project_id = ?)",
                projectId, projectId));
        deleted.put("SPC 子组", delete("DELETE FROM spc_subgroup WHERE measurement_id IN "
                + "(SELECT id FROM spc_measurement WHERE project_id = ?)", projectId));
        deleted.put("SPC 监控项", delete("DELETE FROM spc_measurement WHERE project_id = ?", projectId));
        deleted.put("MSA 研究", delete("DELETE FROM msa_study WHERE project_id = ?", projectId));
        deleted.put("PPAP 包", delete("DELETE FROM ppap_package WHERE project_id = ?", projectId));
        deleted.put("PPAP 要素", delete("DELETE FROM ppap_element WHERE project_id = ?", projectId));
        deleted.put("PPAP 提交", delete("DELETE FROM ppap_submission WHERE project_id = ?", projectId));
        deleted.put("控制计划行", delete("DELETE FROM cp_row WHERE cp_id IN "
                + "(SELECT id FROM control_plan WHERE project_id = ?)", projectId));
        deleted.put("控制计划", delete("DELETE FROM control_plan WHERE project_id = ?", projectId));
        deleted.put("FMEA 措施", delete("DELETE FROM fmea_action WHERE row_id IN "
                + "(SELECT id FROM fmea_row WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?))", projectId));
        deleted.put("FMEA 行", delete("DELETE FROM fmea_row WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?)", projectId));
        deleted.put("FMEA 特性", delete("DELETE FROM fmea_characteristic WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?) OR structure_id IN "
                + "(SELECT id FROM fmea_structure WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?))", projectId, projectId));
        deleted.put("FMEA 结构", delete("DELETE FROM fmea_structure WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?)", projectId));
        deleted.put("FMEA 头", delete("DELETE FROM fmea_header WHERE project_id = ?", projectId));
        deleted.put("交付物", delete("DELETE FROM apqp_deliverable WHERE project_id = ?", projectId));
        deleted.put("阶段", delete("DELETE FROM apqp_stage WHERE project_id = ?", projectId));
        deleted.put("PFD 连线", delete("DELETE FROM biz_step_link WHERE flow_id IN "
                + "(SELECT id FROM biz_process_flow WHERE project_id = ?)", projectId));
        deleted.put("PFD 工序", delete("DELETE FROM biz_process_step WHERE flow_id IN "
                + "(SELECT id FROM biz_process_flow WHERE project_id = ?)", projectId));
        deleted.put("PFD 流程", delete("DELETE FROM biz_process_flow WHERE project_id = ?", projectId));
        deleted.put("产品结构图", delete("DELETE FROM biz_product_structure_image WHERE project_id = ?", projectId));
        deleted.put("产品结构节点", delete("DELETE FROM biz_product_node WHERE project_id = ?", projectId));
        deleted.put("项目成员", delete("DELETE FROM apqp_project_member WHERE project_id = ?", projectId));
        deleted.put("项目可见性", delete("DELETE FROM apqp_project_visibility WHERE project_id = ?", projectId));
        deleted.put("项目", delete("DELETE FROM apqp_project WHERE id = ?", projectId));
        return deleted;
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

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private int delete(String sql, Object... args) {
        return jdbc.update(sql, args);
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
