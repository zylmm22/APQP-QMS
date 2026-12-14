package com.apqp.tools.project.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 项目级业务数据的逐表统计与硬删除。
 *
 * <p>管理员强删项目、清理演示项目共用同一份清单：新增项目级表时只改这里一次，
 * 避免两个入口各维护一份、加表时漏删（V45/V46 的 FMEA 关联表就这样漏过）。</p>
 *
 * <p>表名全部来自本类固定白名单；项目 ID 与其它值一律用占位符绑定。</p>
 */
@Component
@RequiredArgsConstructor
public class ProjectDataCascade {

    private final JdbcTemplate jdbc;

    /** 预览用：按表统计该项目下的记录数。 */
    public Map<String, Integer> counts(Long projectId) {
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
        counts.put("FMEA 失效引用", count("SELECT COUNT(*) FROM fmea_row_link WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?)", projectId));
        counts.put("FMEA 关系关联", count("SELECT COUNT(*) FROM fmea_relation_link WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?)", projectId));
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

    /** 按依赖顺序硬删除，包含逻辑删除历史，避免留下孤儿数据。 */
    public Map<String, Integer> deleteAll(Long projectId) {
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
        // 关联表按 fmea_id 挂载，没有 project_id；必须显式删除，否则强删项目后仍残留业务文本。
        deleted.put("FMEA 失效引用", delete("DELETE FROM fmea_row_link WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?)", projectId));
        deleted.put("FMEA 关系关联", delete("DELETE FROM fmea_relation_link WHERE fmea_id IN "
                + "(SELECT id FROM fmea_header WHERE project_id = ?)", projectId));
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

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private int delete(String sql, Object... args) {
        return jdbc.update(sql, args);
    }
}
