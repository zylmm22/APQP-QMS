package com.apqp.tools.project.service;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 演示数据体检与清理。
 *
 * <p>历史 Flyway 迁移（V4/V6/V8/V10/V16/V18）会写入项目 PRJ-RJ-001。正式使用前
 * 必须让管理员确认并清理；本服务不做自动删除，避免把在演示项目上录入的真实数据误删。</p>
 *
 * <p>“是否已使用”采用保守判断：只要出现种子之外的记录或业务状态变化，就拒绝清理并
 * 列出原因。即使判断通过，清理仍要求管理员显式确认项目编号，并建议先备份。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DemoDataService {

    private static final String DEMO_CODE = "PRJ-RJ-001";
    private static final List<Long> FLOW_IDS = List.of(1L, 2L);
    private static final List<Long> STEP_IDS = List.of(101L, 102L, 103L, 104L, 201L, 202L, 203L,
            204L, 205L, 206L, 207L, 208L);
    private static final List<Long> LINK_IDS = List.of(1001L, 1002L, 1003L, 1004L, 1005L, 1006L, 1007L);
    private static final List<Long> NODE_IDS = List.of(301L, 302L, 303L, 304L, 305L, 306L, 307L,
            308L, 309L, 310L, 311L, 312L, 313L, 314L);
    private static final List<Long> FMEA_HEADER_IDS = List.of(1L, 2L);
    private static final List<Long> FMEA_STRUCTURE_IDS = List.of(1001L, 1002L, 1003L, 1004L,
            1005L, 1006L, 1007L, 1008L, 1009L, 1010L, 2001L, 2002L, 2003L, 2004L, 2005L, 2006L);
    private static final List<Long> FMEA_ROW_IDS = List.of(3001L, 3002L, 3003L, 3004L, 3005L,
            3101L, 3102L);
    private static final List<Long> CP_ROW_IDS = List.of(4001L, 4002L, 4003L, 4004L);
    private static final List<Long> FLOOR_MARKER_IDS = List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L);

    private final JdbcTemplate jdbc;

    public DemoInspect inspect() {
        return inspect(true);
    }

    /** 启动检查用：不要求登录，不暴露给普通接口。 */
    public DemoInspect inspectRaw() {
        return inspect(false);
    }

    private DemoInspect inspect(boolean requireAdmin) {
        if (requireAdmin) {
            requireAdmin();
        }
        List<Map<String, Object>> projects = jdbc.queryForList(
                "SELECT id, code, name, customer, part_no, product_name, owner, status "
                        + "FROM apqp_project WHERE code = ? AND deleted = 0", DEMO_CODE);
        if (projects.isEmpty()) {
            return new DemoInspect(false, null, DEMO_CODE, null, false, List.of(), Map.of());
        }
        Map<String, Object> project = projects.getFirst();
        Long projectId = ((Number) project.get("id")).longValue();
        String name = String.valueOf(project.get("name"));

        Map<String, Integer> counts = counts(projectId);
        List<String> reasons = usedReasons(project, projectId);
        return new DemoInspect(true, projectId, DEMO_CODE, name, !reasons.isEmpty(), reasons, counts);
    }

    @Transactional
    public DemoCleanResult clean(String confirmCode, boolean dryRun, boolean force) {
        requireAdmin();
        DemoInspect inspect = inspect(false);
        if (!inspect.exists()) {
            return new DemoCleanResult(dryRun, false, 0, Map.of(), List.of("没有找到演示项目"));
        }
        Long projectId = inspect.projectId();
        if (dryRun) {
            return new DemoCleanResult(true, false, 0, inspect.counts(), inspect.reasons());
        }
        if (confirmCode == null || !DEMO_CODE.equals(confirmCode.trim())) {
            throw new BizException("请输入演示项目编号 " + DEMO_CODE + " 确认清理");
        }
        if (inspect.used() && !force) {
            throw new BizException("演示项目已有业务记录，拒绝清理：" + String.join("；", inspect.reasons()));
        }

        Map<String, Integer> deleted = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        deleted.put("平面图图元", delete("DELETE FROM biz_floor_marker WHERE plan_id IN "
                + "(SELECT id FROM biz_floor_plan WHERE project_id = ?)", projectId));
        deleted.put("平面图", delete("DELETE FROM biz_floor_plan WHERE project_id = ?", projectId));
        deleted.put("MSA 计划", delete("DELETE FROM msa_plan WHERE project_id = ? "
                + "OR origin_deliverable_id IN (SELECT id FROM apqp_deliverable WHERE project_id = ?)",
                projectId, projectId));
        deleted.put("演示 MSA 计划", delete("DELETE FROM msa_plan WHERE code IN "
                + "('MP-2026-001','MP-2026-002') AND project_id IS NULL AND study_id IS NULL "
                + "AND status = '计划'"));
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

        int demos = cleanupDemoGauges(warnings);
        if (demos > 0) {
            deleted.put("演示量具", demos);
        }
        int total = deleted.values().stream().mapToInt(Integer::intValue).sum();
        log.warn("演示项目 {} 已清理：{} 条记录，操作人 {}，force={}",
                DEMO_CODE, total, StpUtil.getLoginIdAsString(), force);
        return new DemoCleanResult(false, true, total, deleted, warnings);
    }

    /** 只清理“仍只被演示数据引用”的种子量具；被其他项目/研究引用时保留。 */
    private int cleanupDemoGauges(List<String> warnings) {
        int removed = 0;
        for (int i = 1; i <= 7; i++) {
            String code = "G-00" + i;
            Integer refs = jdbc.queryForObject("SELECT COUNT(*) FROM msa_plan WHERE gauge_code = ? "
                    + "OR gauge_id IN (SELECT id FROM msa_gauge WHERE code = ?)", Integer.class, code, code);
            Integer studies = jdbc.queryForObject("SELECT COUNT(*) FROM msa_study WHERE gauge_code = ? "
                    + "OR gauge_id IN (SELECT id FROM msa_gauge WHERE code = ?)", Integer.class, code, code);
            if ((refs != null && refs > 0) || (studies != null && studies > 0)) {
                warnings.add("量具 " + code + " 仍被其他 MSA 记录引用，保留");
                continue;
            }
            removed += delete("DELETE FROM msa_gauge WHERE id = ? AND code = ?", i, code);
        }
        return removed;
    }

    private Map<String, Integer> counts(Long projectId) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("项目", count("SELECT COUNT(*) FROM apqp_project WHERE id = ?", projectId));
        counts.put("阶段", count("SELECT COUNT(*) FROM apqp_stage WHERE project_id = ?", projectId));
        counts.put("交付物", count("SELECT COUNT(*) FROM apqp_deliverable WHERE project_id = ?", projectId));
        counts.put("PFD 流程", count("SELECT COUNT(*) FROM biz_process_flow WHERE project_id = ?", projectId));
        counts.put("PFD 工序", count("SELECT COUNT(*) FROM biz_process_step WHERE flow_id IN "
                + "(SELECT id FROM biz_process_flow WHERE project_id = ?)", projectId));
        counts.put("产品结构节点", count("SELECT COUNT(*) FROM biz_product_node WHERE project_id = ?", projectId));
        counts.put("产品结构图", count("SELECT COUNT(*) FROM biz_product_structure_image WHERE project_id = ?", projectId));
        counts.put("FMEA 头", count("SELECT COUNT(*) FROM fmea_header WHERE project_id = ?", projectId));
        counts.put("FMEA 行", count("SELECT COUNT(*) FROM fmea_row WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?)", projectId));
        counts.put("FMEA 特性", count("SELECT COUNT(*) FROM fmea_characteristic WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?) OR structure_id IN "
                + "(SELECT id FROM fmea_structure WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?))", projectId, projectId));
        counts.put("控制计划", count("SELECT COUNT(*) FROM control_plan WHERE project_id = ?", projectId));
        counts.put("控制计划行", count("SELECT COUNT(*) FROM cp_row WHERE cp_id IN "
                + "(SELECT id FROM control_plan WHERE project_id = ?)", projectId));
        counts.put("SPC 监控项", count("SELECT COUNT(*) FROM spc_measurement WHERE project_id = ?", projectId));
        counts.put("MSA 研究", count("SELECT COUNT(*) FROM msa_study WHERE project_id = ?", projectId));
        counts.put("MSA 计划", count("SELECT COUNT(*) FROM msa_plan WHERE project_id = ?", projectId));
        counts.put("演示 MSA 计划", count("SELECT COUNT(*) FROM msa_plan WHERE code IN "
                + "('MP-2026-001','MP-2026-002') AND project_id IS NULL"));
        counts.put("PPAP 提交", count("SELECT COUNT(*) FROM ppap_submission WHERE project_id = ?", projectId));
        counts.put("平面图", count("SELECT COUNT(*) FROM biz_floor_plan WHERE project_id = ?", projectId));
        counts.put("项目可见性", count("SELECT COUNT(*) FROM apqp_project_visibility WHERE project_id = ?", projectId));
        return counts;
    }

    private List<String> usedReasons(Map<String, Object> project, Long projectId) {
        List<String> reasons = new ArrayList<>();
        if (!"RJ 系列 1/4W 金属膜电阻器".equals(project.get("name"))) {
            reasons.add("项目名称已修改");
        }
        if (!"示例客户".equals(project.get("customer"))
                || !"RJ-1/4W-100R".equals(project.get("part_no"))
                || !"金属膜电阻器".equals(project.get("product_name"))
                || !"张工".equals(project.get("owner"))
                || !"进行中".equals(project.get("status"))) {
            reasons.add("项目基本信息已修改");
        }
        addIf(reasons, "项目有交付物填写、审批或退回记录", count(
                "SELECT COUNT(*) FROM apqp_deliverable WHERE project_id = ? AND "
                        + "(status <> '未开始' OR content IS NOT NULL OR data_json IS NOT NULL "
                        + "OR submitted_at IS NOT NULL OR approved_at IS NOT NULL "
                        + "OR rejected_at IS NOT NULL OR reject_reason IS NOT NULL)",
                projectId) > 0);
        addIf(reasons, "阶段已有门径评审记录", count(
                "SELECT COUNT(*) FROM apqp_stage WHERE project_id = ? AND "
                        + "(gate_reviewer IS NOT NULL OR gate_comment IS NOT NULL "
                        + "OR gate_reviewed_at IS NOT NULL OR started_at IS NOT NULL OR finished_at IS NOT NULL)",
                projectId) > 0);
        addIf(reasons, "控制计划已批准或改版", count(
                "SELECT COUNT(*) FROM control_plan WHERE project_id = ? AND (status <> '草稿' OR version <> 'V1.0')",
                projectId) > 0);
        addIf(reasons, "控制计划行被人工修改", count(
                "SELECT COUNT(*) FROM cp_row WHERE cp_id IN (SELECT id FROM control_plan WHERE project_id = ?) "
                        + "AND manual_override = 1", projectId) > 0);
        addIf(reasons, "存在种子之外的控制计划行", count(
                "SELECT COUNT(*) FROM cp_row WHERE cp_id IN (SELECT id FROM control_plan WHERE project_id = ?) "
                        + "AND id NOT IN (" + joinIds(CP_ROW_IDS) + ")", projectId) > 0);
        addIf(reasons, "FMEA 已发布、规划或填写", count(
                "SELECT COUNT(*) FROM fmea_header WHERE project_id = ? AND "
                        + "(status <> '草稿' OR revision <> 'r1' OR approved_at IS NOT NULL "
                        + "OR plan_team IS NOT NULL OR plan_scope IS NOT NULL OR plan_schedule IS NOT NULL "
                        + "OR plan_tools IS NOT NULL OR plan_task IS NOT NULL OR summary IS NOT NULL "
                        + "OR structure_image IS NOT NULL)", projectId) > 0);
        addIf(reasons, "存在种子之外的 FMEA 分析行", count(
                "SELECT COUNT(*) FROM fmea_row WHERE fmea_id IN (SELECT id FROM fmea_header WHERE project_id = ?) "
                        + "AND id NOT IN (" + joinIds(FMEA_ROW_IDS) + ")", projectId) > 0);
        addIf(reasons, "存在种子之外的 FMEA 结构", count(
                "SELECT COUNT(*) FROM fmea_structure WHERE fmea_id IN (SELECT id FROM fmea_header WHERE project_id = ?) "
                        + "AND id NOT IN (" + joinIds(FMEA_STRUCTURE_IDS) + ")", projectId) > 0);
        addIf(reasons, "存在 FMEA 措施记录", count(
                "SELECT COUNT(*) FROM fmea_action WHERE row_id IN (SELECT id FROM fmea_row WHERE fmea_id IN "
                        + "(SELECT id FROM fmea_header WHERE project_id = ?))", projectId) > 0);
        // 种子数据没有特性：出现任何一条都说明用户往里录了东西，清理前必须提示。
        addIf(reasons, "存在用户新增的 FMEA 特性", count(
                "SELECT COUNT(*) FROM fmea_characteristic WHERE fmea_id IN "
                        + "(SELECT id FROM fmea_header WHERE project_id = ?)", projectId) > 0);
        addIf(reasons, "存在 SPC 监控项或子组", count(
                "SELECT COUNT(*) FROM spc_measurement WHERE project_id = ?", projectId) > 0);
        // 开发 profile 的 MSA 演示研究（MSA-0001/MSA-0002）属于种子，不算“已使用”。
        addIf(reasons, "存在 MSA 研究", count(
                "SELECT COUNT(*) FROM msa_study WHERE project_id = ? "
                        + "AND code NOT IN ('MSA-0001','MSA-0002')", projectId) > 0);
        addIf(reasons, "存在 MSA 计划", count(
                "SELECT COUNT(*) FROM msa_plan WHERE project_id = ? AND (study_id IS NULL OR study_id NOT IN "
                        + "(SELECT id FROM msa_study WHERE code IN ('MSA-0001','MSA-0002')))", projectId) > 0);
        addIf(reasons, "演示 MSA 计划已被使用或修改", count(
                "SELECT COUNT(*) FROM msa_plan WHERE code IN ('MP-2026-001','MP-2026-002') AND "
                        + "(project_id IS NOT NULL OR study_id IS NOT NULL OR status <> '计划' "
                        + "OR char_name NOT IN ('阻值厚度','阻值示值误差'))") > 0);
        addIf(reasons, "PPAP 已填写或提交", count(
                "SELECT COUNT(*) FROM ppap_submission WHERE project_id = ? AND "
                        + "(status <> '准备中' OR submission_reason <> '新零件首次提交' "
                        + "OR customer <> '示例客户' OR organization <> '示例电阻器有限公司' "
                        + "OR part_revision <> 'A' OR requested_by <> 'admin' "
                        + "OR approved_by IS NOT NULL OR requested_at IS NOT NULL OR approved_at IS NOT NULL)",
                projectId) > 0);
        addIf(reasons, "PPAP 要素已有证据或状态变更", count(
                "SELECT COUNT(*) FROM ppap_element WHERE project_id = ? AND "
                        + "(status <> '未完成' OR (evidence IS NOT NULL AND evidence <> '') "
                        + "OR (note IS NOT NULL AND note <> ''))", projectId) > 0);
        addIf(reasons, "存在 PPAP 打包记录", count(
                "SELECT COUNT(*) FROM ppap_package WHERE project_id = ?", projectId) > 0);
        addIf(reasons, "平面布置图有改动", count(
                "SELECT COUNT(*) FROM biz_floor_plan WHERE project_id = ? AND (id <> 1 OR name <> '一号厂房平面布置图')",
                projectId) > 0 || count("SELECT COUNT(*) FROM biz_floor_marker WHERE plan_id IN "
                        + "(SELECT id FROM biz_floor_plan WHERE project_id = ?) AND id NOT IN ("
                        + joinIds(FLOOR_MARKER_IDS) + ")", projectId) > 0);
        addIf(reasons, "存在种子之外的 PFD 流程", count(
                "SELECT COUNT(*) FROM biz_process_flow WHERE project_id = ? AND id NOT IN ("
                        + joinIds(FLOW_IDS) + ")", projectId) > 0);
        addIf(reasons, "存在种子之外的 PFD 工序", count(
                "SELECT COUNT(*) FROM biz_process_step WHERE flow_id IN "
                        + "(SELECT id FROM biz_process_flow WHERE project_id = ?) AND id NOT IN ("
                        + joinIds(STEP_IDS) + ")", projectId) > 0);
        addIf(reasons, "存在种子之外的 PFD 连线", count(
                "SELECT COUNT(*) FROM biz_step_link WHERE flow_id IN "
                        + "(SELECT id FROM biz_process_flow WHERE project_id = ?) AND id NOT IN ("
                        + joinIds(LINK_IDS) + ")", projectId) > 0);
        addIf(reasons, "存在种子之外的产品结构节点", count(
                "SELECT COUNT(*) FROM biz_product_node WHERE project_id = ? AND id NOT IN ("
                        + joinIds(NODE_IDS) + ")", projectId) > 0);
        return reasons;
    }

    private void addIf(List<String> reasons, String reason, boolean condition) {
        if (condition) {
            reasons.add(reason);
        }
    }

    private String joinIds(List<Long> ids) {
        return ids.stream().map(String::valueOf).reduce((left, right) -> left + "," + right).orElse("NULL");
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private int delete(String sql, Object... args) {
        return jdbc.update(sql, args);
    }

    private void requireAdmin() {
        if (!StpUtil.hasRole("admin")) {
            throw new BizException(403, "仅管理员可以查看或清理演示数据");
        }
    }

    public record DemoInspect(boolean exists, Long projectId, String code, String name,
                              boolean used, List<String> reasons, Map<String, Integer> counts) {
    }

    public record DemoCleanResult(boolean dryRun, boolean deleted, int totalDeleted,
                                  Map<String, Integer> deletedCounts, List<String> warnings) {
    }
}
