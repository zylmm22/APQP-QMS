package com.apqp.tools.apqp.service;

import com.apqp.tools.apqp.dto.FormSchema;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 权限点目录（中文标签）。
 *
 * <p>交付物权限细化到单份表单 × 三个动作：{@code doc.<编号>.view / edit / approve}。
 * 编号取自表单模板（classpath:forms/*.json），模板增删交付物时权限点自动跟着变，
 * 不需要再手工维护一份清单。</p>
 *
 * <p>向后兼容：仍然认可粗粒度的 {@code doc.edit} / {@code doc.approve}——
 * 判定时「单份权限 或 粗粒度权限」任一命中即可，老角色不用重配。</p>
 */
@Service
@RequiredArgsConstructor
public class PermissionCatalogService {

    private static final Map<String, String> PHASE_NAMES = Map.of(
            "P1", "阶段一 · 策划和定义",
            "P2", "阶段二 · 产品设计和开发",
            "P3", "阶段三 · 过程设计和开发",
            "P4", "阶段四 · 产品和过程确认",
            "P5", "阶段五 · 反馈与纠正措施");

    private final FormSchemaService formSchemaService;

    public record Point(String code, String label) {
    }

    public record Group(String name, List<Point> points) {
    }

    public List<Group> catalog() {
        List<Group> groups = new ArrayList<>();

        // 交付物：按阶段分组，每份表单三个动作
        Map<String, List<Point>> byPhase = new LinkedHashMap<>();
        for (FormSchema schema : formSchemaService.all()) {
            String code = schema.getCode();
            String phase = code.length() >= 2 ? code.substring(0, 2) : "P1";
            List<Point> points = byPhase.computeIfAbsent(phase, key -> new ArrayList<>());
            if (points.isEmpty()) {
                points.add(new Point("doc.view", "交付物 · 查看（全部）"));
            }
            points.add(new Point("doc." + code + ".view", code + " " + schema.getName() + " · 查看"));
            points.add(new Point("doc." + code + ".edit", code + " " + schema.getName() + " · 编制"));
            points.add(new Point("doc." + code + ".approve", code + " " + schema.getName() + " · 审批"));
        }
        byPhase.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> groups.add(new Group(
                        PHASE_NAMES.getOrDefault(entry.getKey(), entry.getKey()), entry.getValue())));

        groups.add(new Group("交付物（粗粒度，兼容旧角色）", List.of(
                new Point("doc.edit", "全部交付物 · 编制"),
                new Point("doc.approve", "全部交付物 · 审批"),
                new Point("doc.complete", "交付物 · 归档完成"))));

        groups.add(new Group("项目与门径", List.of(
                new Point("project.manage", "项目 · 管理"),
                new Point("gate.fill", "阶段门径 · 填写评审"),
                new Point("gate.decide", "阶段门径 · 判定通过/退回"))));

        groups.add(new Group("质量工具", List.of(
                new Point("pfd.edit", "工艺流程图 PFD · 编辑"),
                new Point("fmea.edit", "FMEA · 编辑"),
                new Point("fmea.approve", "FMEA · 批准"),
                new Point("cp.edit", "控制计划 · 编辑"),
                new Point("cp.approve", "控制计划 · 批准"),
                new Point("spc.edit", "SPC · 录入与同步"),
                new Point("msa.edit", "MSA 研究 · 编辑"),
                new Point("msa.gauge.edit", "量具台账 · 维护"),
                new Point("msa.assess", "MSA · 判定"))));

        groups.add(new Group("PPAP 与变更", List.of(
                new Point("ppap.edit", "PPAP · 编辑与导出"),
                new Point("ppap.approve", "PPAP · 提交批准"),
                new Point("ecr.edit", "工程变更 · 发起"),
                new Point("ecr.approve", "工程变更 · 批准"))));

        groups.add(new Group("基础数据", List.of(
                new Point("dict.edit", "基础数据 · 维护"),
                new Point("floor.edit", "平面布置图 · 编辑"),
                new Point("bom.edit", "产品结构树 · 编辑"),
                new Point("apmatrix.manage", "AP 矩阵 · 维护"),
                new Point("template.edit", "表单模板 · 维护"),
                new Point("template.approve", "表单模板 · 批准"),
                new Point("baseline.freeze", "基线 · 冻结"),
                new Point("activity.request", "活动 · 申请"),
                new Point("activity.approve", "活动 · 批准"),
                new Point("purchase.edit", "采购 · 维护"),
                new Point("equipment.edit", "设备 · 维护"),
                new Point("facility.edit", "设施 · 维护"))));

        groups.add(new Group("系统", List.of(
                new Point("user.manage", "用户 / 部门 / 角色 · 管理"),
                new Point("backup.manage", "备份 · 管理"),
                new Point("*", "全部权限（超级管理员）"))));

        return groups;
    }

    /** 权限码 → 中文标签，供前端把存量的英文权限码显示成中文。 */
    public Map<String, String> labels() {
        Map<String, String> map = new LinkedHashMap<>();
        for (Group group : catalog()) {
            for (Point point : group.points()) {
                map.put(point.code(), point.label());
            }
        }
        return map;
    }
}
