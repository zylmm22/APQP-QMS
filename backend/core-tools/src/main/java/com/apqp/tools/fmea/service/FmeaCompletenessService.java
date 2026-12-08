package com.apqp.tools.fmea.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.fmea.dto.FmeaCompleteness;
import com.apqp.tools.fmea.dto.FmeaRowLinkView;
import com.apqp.tools.fmea.entity.FmeaHeader;
import com.apqp.tools.fmea.entity.FmeaRow;
import com.apqp.tools.fmea.entity.FmeaStructure;
import com.apqp.tools.fmea.mapper.FmeaHeaderMapper;
import com.apqp.tools.fmea.mapper.FmeaRowMapper;
import com.apqp.tools.fmea.mapper.FmeaStructureMapper;
import com.apqp.tools.pfd.entity.BizProcessFlow;
import com.apqp.tools.pfd.mapper.BizProcessFlowMapper;
import com.apqp.tools.project.service.ProjectAccessService;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AIAG-VDA 七步法的只读完成度计算。
 *
 * <p>草稿阶段用于引导，只有 publish() 调用时才作为硬门禁；不会为了显示完成度
 * 自动修复或回写 AP/业务数据，兼容历史上已经存在的草稿。</p>
 */
@Service
@RequiredArgsConstructor
public class FmeaCompletenessService {

    private final FmeaHeaderMapper headerMapper;
    private final FmeaStructureMapper structureMapper;
    private final FmeaRowMapper rowMapper;
    private final BizProcessFlowMapper flowMapper;
    private final ProjectAccessService projectAccessService;
    private final ApMatrixService apMatrixService;
    private final FmeaReferenceService referenceService;

    public FmeaCompleteness check(Long projectId, String type) {
        return check(projectId, type, null);
    }

    public FmeaCompleteness check(Long projectId, String type, Long pfdId) {
        projectAccessService.requireMember(projectId);
        FmeaHeader header = header(projectId, normalizeType(type));
        return check(header, pfdId);
    }

    public FmeaCompleteness checkForPublish(FmeaHeader header) {
        return check(header, null);
    }

    public FmeaCompleteness checkForPublish(FmeaHeader header, Long pfdId) {
        return check(header, pfdId);
    }

    private FmeaCompleteness check(FmeaHeader header, Long pfdId) {
        validatePfd(header, pfdId);
        List<FmeaStructure> allStructures = structureMapper.selectList(Wrappers.<FmeaStructure>lambdaQuery()
                .eq(FmeaStructure::getFmeaId, header.getId())
                .orderByAsc(FmeaStructure::getSeq, FmeaStructure::getId));
        StructureScope scope = structureScope(allStructures, pfdId);
        List<FmeaStructure> structures = scope.structures();
        List<FmeaRow> allRows = rowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery()
                .eq(FmeaRow::getFmeaId, header.getId())
                .orderByAsc(FmeaRow::getSeq));
        List<FmeaRow> rows = allRows.stream()
                .filter(row -> row.getStructureId() != null && scope.structureIds().contains(row.getStructureId()))
                .toList();

        List<FmeaRowLinkView> references = referenceService.resolveCanvas(header, allStructures, allRows)
                .stream()
                .filter(reference -> reference.sourceStructureId() != null
                        && scope.structureIds().contains(reference.sourceStructureId()))
                .toList();

        List<String> blocking = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<FmeaCompleteness.Step> steps = new ArrayList<>();

        steps.add(planStep(header, blocking));
        steps.add(structureStep(header, structures, pfdId != null, blocking, warnings));
        steps.add(functionStep(header, structures, blocking, warnings));
        steps.add(failureStep(header, structures, rows, references, blocking, warnings));
        steps.add(riskStep(rows, allStructures, references, blocking, warnings));
        steps.add(optimizationStep(rows, blocking, warnings));

        int summaryCompleted = StringUtils.hasText(header.getSummary()) ? 1 : 0;
        List<String> resultMessages = new ArrayList<>();
        if (summaryCompleted == 0) {
            resultMessages.add("第 7 步：结果总结不能为空");
            blocking.add("第 7 步结果总结未填写");
        }
        steps.add(new FmeaCompleteness.Step(7, "结果文件", summaryCompleted, 1,
                summaryCompleted == 1, resultMessages));
        return new FmeaCompleteness(blocking.isEmpty(), steps,
                distinct(blocking), distinct(warnings));
    }

    private FmeaCompleteness.Step planStep(FmeaHeader header, List<String> blocking) {
        List<String> fields = java.util.Arrays.asList(header.getTitle(), header.getPlanTeam(), header.getPlanScope(),
                header.getPlanSchedule(), header.getPlanTools(), header.getPlanTask());
        List<String> labels = List.of("标题", "团队", "范围", "进度安排", "工具/方法", "任务与目标");
        List<String> messages = new ArrayList<>();
        for (int i = 0; i < fields.size(); i++) {
            if (!StringUtils.hasText(fields.get(i))) {
                messages.add("缺少" + labels.get(i));
            }
        }
        if (!messages.isEmpty()) {
            blocking.add("第 1 步规划和准备未完成：" + String.join("、", messages));
        }
        return new FmeaCompleteness.Step(1, "规划和准备", fields.size() - messages.size(),
                fields.size(), messages.isEmpty(), messages);
    }

    private FmeaCompleteness.Step structureStep(FmeaHeader header, List<FmeaStructure> structures,
                                                 boolean pfdScoped,
                                                 List<String> blocking, List<String> warnings) {
        List<String> messages = new ArrayList<>();
        if (structures.isEmpty()) {
            messages.add("尚未建立结构树");
        } else if ("PFMEA".equals(header.getFmeaType())
                && structures.stream().noneMatch(node -> "过程步骤".equals(node.getNodeType()))) {
            messages.add(pfdScoped ? "当前流程图尚未映射过程步骤" : "PFMEA 尚未建立过程步骤");
        }
        Set<Long> ids = new HashSet<>();
        Map<Long, FmeaStructure> byId = new HashMap<>();
        int roots = 0;
        for (FmeaStructure node : structures) {
            ids.add(node.getId());
            byId.put(node.getId(), node);
            if (node.getParentId() == null) roots++;
            if (!StringUtils.hasText(node.getName())) messages.add("存在空名称节点");
            if (!allowedNodeType(header.getFmeaType(), node.getNodeType())) {
                messages.add("节点「" + node.getName() + "」类型不符合 " + header.getFmeaType());
            }
            if (node.getPosX() != null && (node.getPosX() < 0 || node.getPosX() > 100)
                    || node.getPosY() != null && (node.getPosY() < 0 || node.getPosY() > 100)) {
                messages.add("节点「" + node.getName() + "」坐标超出 0-100");
            }
        }
        if (!structures.isEmpty() && roots == 0) messages.add("没有根节点");
        for (FmeaStructure node : structures) {
            if (node.getParentId() != null && !ids.contains(node.getParentId())) {
                messages.add("节点「" + node.getName() + "」的父节点不存在");
            }
            if (hasCycle(node, byId)) messages.add("结构树存在父子循环");
        }
        if ("PFMEA".equals(header.getFmeaType()) && structures.stream()
                .anyMatch(node -> "过程步骤".equals(node.getNodeType()) && node.getStepId() == null)) {
            warnings.add("部分 PFMEA 过程步骤未关联 PFD 工序");
        }
        if (!messages.isEmpty()) blocking.add("第 2 步结构分析未完成：" + String.join("、", distinct(messages)));
        return new FmeaCompleteness.Step(2, "结构分析", Math.max(0, structures.size() - messages.size()),
                Math.max(1, structures.size()), messages.isEmpty() && !structures.isEmpty(), distinct(messages));
    }

    private FmeaCompleteness.Step functionStep(FmeaHeader header, List<FmeaStructure> structures,
                                                List<String> blocking, List<String> warnings) {
        List<String> messages = new ArrayList<>();
        List<FmeaCompleteness.StepTarget> targets = new ArrayList<>();
        int completed = 0;
        List<FmeaStructure> required = analysisNodes(header, structures);
        boolean includeDescendants = "PFMEA".equals(header.getFmeaType());
        for (FmeaStructure node : required) {
            List<FmeaStructure> subtree = includeDescendants ? subtree(node, structures) : List.of(node);
            boolean hasFunction = subtree.stream().anyMatch(item -> StringUtils.hasText(item.getFunctionDesc()));
            boolean hasRequirement = subtree.stream().anyMatch(item -> StringUtils.hasText(item.getRequirement()));
            if (hasFunction) {
                completed++;
            } else {
                messages.add("节点「" + node.getName() + "」缺少功能描述");
                targets.add(target(node));
            }
            if (!hasRequirement) {
                warnings.add("节点「" + node.getName() + "」缺少功能要求/可测特性");
            }
        }
        pfdRootWarnings(header, structures, warnings);
        if (required.isEmpty() && !structures.isEmpty()) messages.add("当前范围没有可校验的过程步骤");
        if (!messages.isEmpty()) blocking.add("第 3 步功能分析未完成：" + joinFirst(messages));
        return new FmeaCompleteness.Step(3, "功能分析", completed, required.size(),
                !required.isEmpty() && messages.isEmpty(), distinct(messages), distinctTargets(targets));
    }

    private FmeaCompleteness.Step failureStep(FmeaHeader header, List<FmeaStructure> structures,
                                               List<FmeaRow> rows,
                                               List<FmeaRowLinkView> references,
                                               List<String> blocking, List<String> warnings) {
        List<String> messages = new ArrayList<>();
        List<FmeaCompleteness.StepTarget> targets = new ArrayList<>();
        Map<Long, List<FmeaRow>> rowsByStructure = new HashMap<>();
        rows.forEach(row -> rowsByStructure.computeIfAbsent(row.getStructureId(), key -> new ArrayList<>()).add(row));
        Map<Long, List<FmeaRowLinkView>> referencesBySource = new HashMap<>();
        references.forEach(reference -> referencesBySource
                .computeIfAbsent(reference.sourceRowId(), key -> new ArrayList<>()).add(reference));
        int completed = 0;
        List<FmeaStructure> required = analysisNodes(header, structures);
        boolean includeDescendants = "PFMEA".equals(header.getFmeaType());
        for (FmeaStructure node : required) {
            List<FmeaStructure> subtree = includeDescendants ? subtree(node, structures) : List.of(node);
            List<FmeaRow> chainRows = subtree.stream()
                    .flatMap(item -> rowsByStructure.getOrDefault(item.getId(), List.of()).stream())
                    .toList();
            if (chainRows.stream().anyMatch(this::validFailureChain)
                    || chainRows.stream().anyMatch(row -> hasReferencedCause(row, referencesBySource))) {
                completed++;
            } else {
                messages.add("节点「" + node.getName() + "」没有完整的 FE/FM/FC 失效链");
                targets.add(target(node));
            }
        }
        references.stream().filter(reference -> !reference.resolved())
                .findFirst().ifPresent(reference ->
                        messages.add("存在无法解析的失效引用，请删除或修复"));
        if (required.isEmpty() && !structures.isEmpty()) messages.add("当前范围没有可校验的过程步骤");
        if (!messages.isEmpty()) blocking.add("第 4 步失效分析未完成：" + joinFirst(messages));
        return new FmeaCompleteness.Step(4, "失效分析", completed, required.size(),
                !required.isEmpty() && rows.size() > 0 && messages.isEmpty(),
                distinct(messages), distinctTargets(targets));
    }

    private boolean hasReferencedCause(FmeaRow row, Map<Long, List<FmeaRowLinkView>> referencesBySource) {
        if (!StringUtils.hasText(row.getFeDesc()) || !StringUtils.hasText(row.getFmDesc())) {
            return false;
        }
        return referencesBySource.getOrDefault(row.getId(), List.of()).stream()
                .anyMatch(reference -> "CAUSE".equals(reference.linkType())
                        && reference.resolved()
                        && StringUtils.hasText(reference.targetDesc()));
    }

    private FmeaCompleteness.Step riskStep(List<FmeaRow> rows, List<FmeaStructure> structures,
                                            List<FmeaRowLinkView> references,
                                            List<String> blocking, List<String> warnings) {
        List<String> messages = new ArrayList<>();
        Set<Long> elementIds = new HashSet<>();
        structures.stream().filter(node -> "工作要素".equals(node.getNodeType()))
                .forEach(node -> elementIds.add(node.getId()));
        int completed = 0;
        for (FmeaRow row : rows) {
            // 4M 要素失效是原因源，不参与工序 FM 的 S/O/D 硬校验。
            if (row.getStructureId() != null && elementIds.contains(row.getStructureId())) {
                continue;
            }
            if (validScore(row.getSeverity()) && validScore(row.getOccurrence())
                    && validScore(row.getDetection())) {
                String current = apMatrixService.lookup(row.getSeverity(), row.getOccurrence(), row.getDetection());
                if (!current.equals(row.getAp())) messages.add("存在 AP 过期或缺失的风险行");
                else completed++;
                if ("H".equals(current) && !StringUtils.hasText(row.getDecision())) {
                    messages.add("AP=H 的风险行缺少处置决定");
                }
            } else {
                messages.add("存在 S/O/D 未完整或超出 1-10 的风险行");
            }
            if (!StringUtils.hasText(row.getPcDesc()) || !StringUtils.hasText(row.getDcDesc())) {
                warnings.add("存在 PC/DC 未完整的风险行");
            }
        }
        for (FmeaRowLinkView reference : references) {
            if (!reference.resolved()) {
                messages.add("存在无法解析的失效引用，请删除或修复");
                continue;
            }
            if ("CAUSE".equals(reference.linkType())
                    && (!validScore(reference.occurrence()) || !validScore(reference.detection()))) {
                messages.add("引用原因「" + reference.targetDesc() + "」缺少频度/探测度");
            }
        }
        if (!messages.isEmpty()) blocking.add("第 5 步风险分析未完成：" + joinFirst(messages));
        return new FmeaCompleteness.Step(5, "风险分析", completed, Math.max(1, rows.size()),
                !rows.isEmpty() && messages.isEmpty(), distinct(messages));
    }

    private FmeaCompleteness.Step optimizationStep(List<FmeaRow> rows, List<String> blocking,
                                                    List<String> warnings) {
        List<String> messages = new ArrayList<>();
        List<FmeaRow> optimizeRows = rows.stream().filter(this::requiresOptimization).toList();
        int completed = 0;
        for (FmeaRow row : optimizeRows) {
            boolean action = StringUtils.hasText(row.getActionDesc());
            boolean ownerDate = StringUtils.hasText(row.getActionOwner()) && row.getActionDue() != null;
            boolean done = !"已完成".equals(row.getActionStatus())
                    || (StringUtils.hasText(row.getActionTaken()) && row.getActionDoneAt() != null);
            boolean postComplete = validScore(row.getPostSeverity()) && validScore(row.getPostOccurrence())
                    && validScore(row.getPostDetection());
            if (action && ownerDate && done && postComplete) completed++;
            if (!action) messages.add("存在优化行缺少优化措施");
            if (action && !ownerDate) messages.add("存在措施缺少责任人或目标日期");
            if (!done) messages.add("已完成措施缺少实际措施或完成日期");
            if (!postComplete) messages.add("存在优化行缺少有效的措施后 S/O/D");
            if (postComplete) {
                String postAp = apMatrixService.lookup(row.getPostSeverity(), row.getPostOccurrence(), row.getPostDetection());
                if (!postAp.equals(row.getPostAp())) messages.add("存在措施后 AP 过期或缺失的行");
                if ("H".equals(postAp)) warnings.add("措施后仍有 AP=H 的残余风险，请补充接受/转移说明");
            }
        }
        if (!messages.isEmpty()) blocking.add("第 6 步优化未完成：" + joinFirst(messages));
        return new FmeaCompleteness.Step(6, "优化", completed, optimizeRows.size(),
                messages.isEmpty(), distinct(messages));
    }

    private void validatePfd(FmeaHeader header, Long pfdId) {
        if (pfdId == null) return;
        if (!"PFMEA".equals(header.getFmeaType())) {
            throw new BizException("pfdId 仅适用于 PFMEA");
        }
        BizProcessFlow flow = flowMapper.selectOne(Wrappers.<BizProcessFlow>lambdaQuery()
                .eq(BizProcessFlow::getId, pfdId)
                .eq(BizProcessFlow::getProjectId, header.getProjectId())
                .eq(BizProcessFlow::getPfdMode, "PROCESS"));
        if (flow == null) throw new BizException(404, "当前项目不存在该过程流程图");
    }

    /**
     * PFD 数据行只取当前流程图工序及其手写下级节点；共享祖先仅用于结构树展示与校验。
     */
    private StructureScope structureScope(List<FmeaStructure> structures, Long pfdId) {
        if (pfdId == null) {
            Set<Long> ids = structures.stream().map(FmeaStructure::getId).collect(java.util.stream.Collectors.toSet());
            return new StructureScope(structures, ids);
        }
        Map<Long, FmeaStructure> byId = new HashMap<>();
        Map<Long, List<FmeaStructure>> children = new HashMap<>();
        structures.forEach(node -> {
            byId.put(node.getId(), node);
            if (node.getParentId() != null) {
                children.computeIfAbsent(node.getParentId(), key -> new ArrayList<>()).add(node);
            }
        });

        Set<Long> scopedIds = structures.stream()
                .filter(node -> pfdId.equals(node.getSourcePfdId()))
                .map(FmeaStructure::getId)
                .collect(java.util.stream.Collectors.toCollection(HashSet::new));
        ArrayDeque<Long> queue = new ArrayDeque<>(scopedIds);
        while (!queue.isEmpty()) {
            for (FmeaStructure child : children.getOrDefault(queue.removeFirst(), List.of())) {
                if (scopedIds.add(child.getId())) queue.addLast(child.getId());
            }
        }

        Set<Long> displayIds = new HashSet<>(scopedIds);
        for (Long id : scopedIds) {
            FmeaStructure node = byId.get(id);
            Long parentId = node == null ? null : node.getParentId();
            while (parentId != null && displayIds.add(parentId)) {
                FmeaStructure parent = byId.get(parentId);
                parentId = parent == null ? null : parent.getParentId();
            }
        }
        if (scopedIds.isEmpty()) {
            structures.stream().filter(node -> node.getParentId() == null)
                    .forEach(node -> displayIds.add(node.getId()));
        }
        List<FmeaStructure> scopedStructures = structures.stream()
                .filter(node -> displayIds.contains(node.getId()))
                .toList();
        return new StructureScope(scopedStructures, scopedIds);
    }

    /** PFMEA 以过程步骤为校验锚点；下级节点上的功能与失效链同样计入该步骤。 */
    private List<FmeaStructure> analysisNodes(FmeaHeader header, List<FmeaStructure> structures) {
        if (!"PFMEA".equals(header.getFmeaType())) return structures;
        return structures.stream().filter(node -> "过程步骤".equals(node.getNodeType())).toList();
    }

    private List<FmeaStructure> subtree(FmeaStructure root, List<FmeaStructure> structures) {
        List<FmeaStructure> result = new ArrayList<>();
        ArrayDeque<FmeaStructure> queue = new ArrayDeque<>();
        queue.add(root);
        while (!queue.isEmpty()) {
            FmeaStructure node = queue.removeFirst();
            result.add(node);
            structures.stream()
                    .filter(child -> node.getId().equals(child.getParentId()))
                    .forEach(queue::addLast);
        }
        return result;
    }

    private void pfdRootWarnings(FmeaHeader header, List<FmeaStructure> structures, List<String> warnings) {
        if (!"PFMEA".equals(header.getFmeaType())) return;
        structures.stream()
                .filter(node -> node.getParentId() == null && "过程项".equals(node.getNodeType()))
                .filter(node -> !StringUtils.hasText(node.getFunctionDesc()))
                .forEach(node -> warnings.add("过程项根节点「" + node.getName()
                        + "」未填写功能描述，仅作为结构容器，不参与第 3/4 步必检"));
    }

    private boolean validFailureChain(FmeaRow row) {
        return StringUtils.hasText(row.getFeDesc()) && StringUtils.hasText(row.getFmDesc())
                && StringUtils.hasText(row.getFcDesc());
    }

    private boolean requiresOptimization(FmeaRow row) {
        return "H".equals(row.getAp()) || "降低".equals(row.getDecision())
                || StringUtils.hasText(row.getActionDesc());
    }

    private FmeaCompleteness.StepTarget target(FmeaStructure node) {
        return new FmeaCompleteness.StepTarget(String.valueOf(node.getId()), node.getName());
    }

    private List<FmeaCompleteness.StepTarget> distinctTargets(List<FmeaCompleteness.StepTarget> targets) {
        return targets.stream().distinct().toList();
    }

    private boolean validScore(Integer value) { return value != null && value >= 1 && value <= 10; }

    private boolean allowedNodeType(String type, String nodeType) {
        // 与建节点的白名单共用一份，避免「允许建、发布却不认」的死锁
        return ("PFMEA".equals(type) ? FmeaService.PFMEA_NODES : FmeaService.DFMEA_NODES)
                .contains(nodeType);
    }

    private boolean hasCycle(FmeaStructure node, Map<Long, FmeaStructure> byId) {
        Set<Long> visited = new HashSet<>();
        Long parent = node.getParentId();
        while (parent != null) {
            if (!visited.add(parent)) return true;
            FmeaStructure next = byId.get(parent);
            parent = next == null ? null : next.getParentId();
        }
        return false;
    }

    private FmeaHeader header(Long projectId, String type) {
        FmeaHeader header = headerMapper.selectOne(Wrappers.<FmeaHeader>lambdaQuery()
                .eq(FmeaHeader::getProjectId, projectId).eq(FmeaHeader::getFmeaType, type));
        if (header == null) throw new BizException(404, "该项目还没有 " + type);
        return header;
    }

    private String normalizeType(String type) {
        String normalized = type == null ? "" : type.trim().toUpperCase();
        if (!List.of("DFMEA", "PFMEA").contains(normalized)) throw new BizException("FMEA 类型只能是 DFMEA / PFMEA");
        return normalized;
    }

    private List<String> distinct(List<String> values) { return values.stream().distinct().toList(); }
    private String joinFirst(List<String> values) { return String.join("；", distinct(values).stream().limit(3).toList()); }

    private record StructureScope(List<FmeaStructure> structures, Set<Long> structureIds) {
    }
}
