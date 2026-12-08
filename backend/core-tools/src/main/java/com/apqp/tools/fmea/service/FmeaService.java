package com.apqp.tools.fmea.service;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.common.core.PageResult;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.project.service.ProjectLifecycleService;
import com.apqp.tools.fmea.dto.AnalysisNodeSaveRequest;
import com.apqp.tools.fmea.dto.CharacteristicLibraryRequest;
import com.apqp.tools.fmea.dto.CharacteristicSaveRequest;
import com.apqp.tools.fmea.dto.CharacteristicView;
import com.apqp.tools.fmea.dto.FmeaCanvas;
import com.apqp.tools.fmea.dto.FmeaAiCharacteristic;
import com.apqp.tools.fmea.dto.FmeaAiInlineWriteResult;
import com.apqp.tools.fmea.dto.FmeaAiNodeApplyRequest;
import com.apqp.tools.fmea.dto.FmeaAiProfileRequest;
import com.apqp.tools.fmea.dto.FmeaAiStructureApplyRequest;
import com.apqp.tools.fmea.dto.FmeaPlanRequest;
import com.apqp.tools.fmea.dto.FmeaCompleteness;
import com.apqp.tools.fmea.dto.FmeaRowBulkRequest;
import com.apqp.tools.fmea.dto.FmeaRowSaveRequest;
import com.apqp.tools.fmea.dto.FmeaRowView;
import com.apqp.tools.fmea.dto.StructureBulkRequest;
import com.apqp.tools.fmea.dto.StructureNodeView;
import com.apqp.tools.fmea.dto.StructureSaveRequest;
import com.apqp.tools.cp.entity.CpRow;
import com.apqp.tools.cp.mapper.CpRowMapper;
import com.apqp.tools.pfd.entity.BizProcessFlow;
import com.apqp.tools.pfd.entity.BizProcessStep;
import com.apqp.tools.pfd.entity.BizStepLink;
import com.apqp.tools.pfd.mapper.BizStepLinkMapper;
import com.apqp.tools.product.entity.BizProductNode;
import com.apqp.tools.product.mapper.BizProductNodeMapper;
import com.apqp.tools.fmea.entity.FmeaAction;
import com.apqp.tools.fmea.entity.FmeaCharacteristic;
import com.apqp.tools.fmea.entity.FmeaCharacteristicLibrary;
import com.apqp.tools.fmea.entity.FmeaHeader;
import com.apqp.tools.fmea.entity.FmeaRow;
import com.apqp.tools.fmea.entity.FmeaStructure;
import com.apqp.tools.fmea.mapper.FmeaActionMapper;
import com.apqp.tools.fmea.mapper.FmeaCharacteristicLibraryMapper;
import com.apqp.tools.fmea.mapper.FmeaCharacteristicMapper;
import com.apqp.tools.fmea.mapper.FmeaHeaderMapper;
import com.apqp.tools.fmea.mapper.FmeaRowMapper;
import com.apqp.tools.fmea.mapper.FmeaStructureMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * AIAG-VDA FMEA 七步法。
 *
 * <p>第 1-2 步：结构分析与功能分析 → {@code fmea_structure}；
 * 第 3-4 步：失效分析与风险分析 → {@code fmea_row}（S/O/D → 查表得 AP）；
 * 第 5-6 步：优化与结果文件 → {@code fmea_action} + 处置决定。</p>
 */
@Service
@RequiredArgsConstructor
public class FmeaService {

    private static final Set<String> TYPES = Set.of("DFMEA", "PFMEA");
    private static final Set<String> PFD_SYNC_MODES = Set.of("SYNC", "RESET");
    /** 节点类型白名单：发布完整度校验（FmeaCompletenessService）也引用这一份。 */
    static final Set<String> PFMEA_NODES = Set.of("过程项", "过程步骤", "工作要素");
    static final Set<String> DFMEA_NODES = Set.of("系统", "子系统", "零件", "特性");
    private static final Set<String> DECISIONS = Set.of("降低", "接受", "转移");
    private static final Set<String> ANALYSIS_NODE_KINDS = Set.of(
            "failureMode", "failureEffect", "failureCause", "preventionControl", "detectionControl");

    private final FmeaHeaderMapper headerMapper;
    private final FmeaStructureMapper structureMapper;
    private final FmeaRowMapper rowMapper;
    private final FmeaActionMapper actionMapper;
    private final FmeaCharacteristicMapper characteristicMapper;
    private final FmeaCharacteristicLibraryMapper characteristicLibraryMapper;
    private final ApMatrixService apMatrixService;
    private final com.apqp.tools.pfd.mapper.BizProcessFlowMapper flowMapper;
    private final com.apqp.tools.pfd.mapper.BizProcessStepMapper stepMapper;
    private final BizStepLinkMapper linkMapper;
    private final BizProductNodeMapper productNodeMapper;
    private final CpRowMapper cpRowMapper;
    private final com.apqp.tools.cp.service.StaleSourceService staleSourceService;
    private final ProjectLifecycleService projectLifecycleService;
    private final ProjectAccessService projectAccessService;
    private final FmeaCompletenessService completenessService;
    private final FmeaRootNameService rootNameService;
    private final FmeaReferenceService referenceService;
    private final FmeaRelationService relationService;

    /** 读取时需要补齐历史行的 AP，因此按写权限决定是否回写落库。 */
    @Transactional
    public FmeaCanvas canvas(Long projectId, String type) {
        FmeaHeader header = requireHeader(projectId, normalizeType(type));
        // 结构图可能几百 KB，画布不带着走；前端按需调 /fmea/structure-image
        header.setStructureImage(null);
        List<FmeaStructure> structures = structureMapper.selectList(
                Wrappers.<FmeaStructure>lambdaQuery()
                        .eq(FmeaStructure::getFmeaId, header.getId())
                        .orderByAsc(FmeaStructure::getSeq)
                        .orderByAsc(FmeaStructure::getId));
        rootNameService.applyPfdRootNames(header, structures);
        List<FmeaRow> rows = rowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery()
                .eq(FmeaRow::getFmeaId, header.getId())
                .orderByAsc(FmeaRow::getSeq));
        boolean canPersistAp = !projectAccessService.isReadOnlyMember(projectId)
                && !"已发布".equals(header.getStatus());
        if (canPersistAp && rows.stream().anyMatch(row -> !StringUtils.hasText(row.getAp()))) {
            requireHeaderByIdForWrite(header.getId());
            rows = rowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery()
                    .eq(FmeaRow::getFmeaId, header.getId()).orderByAsc(FmeaRow::getSeq));
        }
        List<FmeaAction> actions = rows.isEmpty() ? List.of() : actionMapper.selectList(
                Wrappers.<FmeaAction>lambdaQuery().in(FmeaAction::getRowId,
                        rows.stream().map(FmeaRow::getId).toList()));

        Map<Long, List<FmeaAction>> actionsByRow = new LinkedHashMap<>();
        actions.forEach(action -> actionsByRow.computeIfAbsent(action.getRowId(), key -> new ArrayList<>())
                .add(action));

        Map<String, Long> summary = new LinkedHashMap<>();
        summary.put("H", 0L);
        summary.put("M", 0L);
        summary.put("L", 0L);
        List<FmeaRowView> rowViews = rows.stream()
                .map(row -> {
                    // 只有 S/O/D 完整时才允许补算 AP；独立 FM/PC/DC 草稿不能伪造默认评分。
                    String ap = row.getAp();
                    if ((ap == null || ap.isBlank()) && validScore(row.getSeverity())
                            && validScore(row.getOccurrence()) && validScore(row.getDetection())) {
                        ap = apMatrixService.lookup(
                                row.getSeverity(), row.getOccurrence(), row.getDetection());
                        row.setAp(ap);
                        if (canPersistAp) {
                            rowMapper.updateById(row);
                        }
                    }
                    if (StringUtils.hasText(ap)) {
                        summary.merge(ap, 1L, Long::sum);
                    }
                    return FmeaRowView.of(row, actionsByRow.getOrDefault(row.getId(), List.of()));
                })
                .toList();

        Map<Long, List<CharacteristicView>> characteristics = characteristicMapper.selectList(
                        Wrappers.<FmeaCharacteristic>lambdaQuery()
                                .eq(FmeaCharacteristic::getFmeaId, header.getId())
                                .orderByAsc(FmeaCharacteristic::getSeq)
                                .orderByAsc(FmeaCharacteristic::getId))
                .stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        FmeaCharacteristic::getStructureId,
                        LinkedHashMap::new,
                        java.util.stream.Collectors.mapping(CharacteristicView::of,
                                java.util.stream.Collectors.toList())));
        return new FmeaCanvas(header, buildTree(structures, characteristics), rowViews,
                referenceService.resolveCanvas(header, structures, rows),
                relationService.resolveCanvas(header.getId()), summary);
    }

    /* ------------------------------------------- 第 1 步 / 第 7 步 */

    /** 保存「规划和准备」与「结果文件」的表头字段。 */
    public com.apqp.tools.fmea.dto.FmeaCompleteness completeness(Long projectId, String type) {
        return completeness(projectId, type, null);
    }

    public com.apqp.tools.fmea.dto.FmeaCompleteness completeness(Long projectId, String type, Long pfdId) {
        return completenessService.check(projectId, type, pfdId);
    }

    @Transactional
    public void updatePlan(Long projectId, String type, FmeaPlanRequest request) {
        FmeaHeader header = requireHeaderForWrite(projectId, normalizeType(type));
        if (StringUtils.hasText(request.title())) {
            header.setTitle(request.title().trim());
        }
        header.setPlanTeam(request.planTeam());
        header.setPlanScope(request.planScope());
        header.setPlanSchedule(request.planSchedule());
        header.setPlanTools(request.planTools());
        header.setPlanTask(request.planTask());
        header.setSummary(request.summary());
        // 显式 set：updateById 会跳过 null，清空团队/范围/总结等字段将不生效
        var update = Wrappers.<FmeaHeader>lambdaUpdate()
                .eq(FmeaHeader::getId, header.getId())
                .set(FmeaHeader::getPlanTeam, header.getPlanTeam())
                .set(FmeaHeader::getPlanScope, header.getPlanScope())
                .set(FmeaHeader::getPlanSchedule, header.getPlanSchedule())
                .set(FmeaHeader::getPlanTools, header.getPlanTools())
                .set(FmeaHeader::getPlanTask, header.getPlanTask())
                .set(FmeaHeader::getSummary, header.getSummary());
        if (StringUtils.hasText(request.title())) {
            update.set(FmeaHeader::getTitle, header.getTitle());
        }
        headerMapper.update(null, update);
    }

    /* ------------------------------------------------------- 结构 */

    @Transactional
    public Long createStructure(Long projectId, String type, StructureSaveRequest request) {
        FmeaHeader header = requireHeaderForWrite(projectId, normalizeType(type));
        FmeaStructure structure = new FmeaStructure();
        structure.setFmeaId(header.getId());
        applyStructure(structure, request, header);
        if ("PFMEA".equals(header.getFmeaType()) && structure.getParentId() == null) {
            structure.setName(rootNameService.projectProductName(header.getProjectId()));
        }
        structure.setSeq(nextStructureSeq(header.getId()));
        structureMapper.insert(structure);
        return structure.getId();
    }

    @Transactional
    public void updateStructure(Long id, StructureSaveRequest request) {
        FmeaStructure structure = requireStructureForWrite(id);
        FmeaHeader header = headerMapper.selectById(structure.getFmeaId());
        applyStructure(structure, request, header);
        if ("PFMEA".equals(header.getFmeaType()) && structure.getParentId() == null) {
            structure.setName(rootNameService.projectProductName(header.getProjectId()));
        }
        // 显式 set：清空功能描述/类别、把节点移回树顶（parentId=null）都要真正落库
        structureMapper.update(null, Wrappers.<FmeaStructure>lambdaUpdate()
                .eq(FmeaStructure::getId, structure.getId())
                .set(FmeaStructure::getParentId, structure.getParentId())
                .set(FmeaStructure::getNodeType, structure.getNodeType())
                .set(FmeaStructure::getName, structure.getName())
                .set(FmeaStructure::getFunctionDesc, structure.getFunctionDesc())
                .set(FmeaStructure::getFunctionCategory, structure.getFunctionCategory())
                .set(FmeaStructure::getRequirement, structure.getRequirement())
                .set(FmeaStructure::getWorkElementCategory, structure.getWorkElementCategory())
                .set(FmeaStructure::getPosX, structure.getPosX())
                .set(FmeaStructure::getPosY, structure.getPosY()));
    }

    @Transactional
    public void deleteStructure(Long id) {
        FmeaStructure structure = requireStructureForWrite(id);
        Long children = structureMapper.selectCount(
                Wrappers.<FmeaStructure>lambdaQuery().eq(FmeaStructure::getParentId, id));
        if (children != null && children > 0) {
            throw new BizException("该节点下仍有 " + children + " 个子节点，请先删除子节点");
        }
        Long rows = rowMapper.selectCount(
                Wrappers.<FmeaRow>lambdaQuery().eq(FmeaRow::getStructureId, id));
        if (rows != null && rows > 0) {
            throw new BizException("该节点已有 " + rows + " 条分析行，请先删除分析行");
        }
        Long characteristics = characteristicMapper.selectCount(
                Wrappers.<FmeaCharacteristic>lambdaQuery().eq(FmeaCharacteristic::getStructureId, id));
        if (characteristics != null && characteristics > 0) {
            throw new BizException("该节点已有 " + characteristics + " 条特性，请先删除特性");
        }
        if (referenceService.hasLinksForStructure(id)) {
            throw new BizException("该节点被失效原因/后果引用，请先解除引用");
        }
        relationService.deleteForStructures(Set.of(id));
        structureMapper.deleteById(id);
    }

    private record PfdMappingContext(
            FmeaHeader header,
            BizProcessFlow flow,
            List<BizProcessStep> steps,
            List<FmeaStructure> existing,
            FmeaStructure root,
            List<FmeaStructure> pfdNodes,
            Map<String, FmeaStructure> matchedByStepNo,
            Map<Long, BizProcessStep> oldSteps,
            List<FmeaStructure> obsolete
    ) {
    }

    /** 前端映射前预览：不写库，只返回可同步、新增和将移除的工序数量。 */
    @Transactional(readOnly = true)
    public Map<String, Object> previewStructureFromPfd(Long projectId, String type, Long flowId) {
        FmeaHeader header = requireHeader(projectId, "PFMEA");
        PfdMappingContext context = loadPfdMappingContext(header, flowId);
        Map<String, Object> result = pfdMappingSummary("PREVIEW", context);
        result.put("requiresChoice", !context.pfdNodes().isEmpty());
        result.put("obsoleteWithRows", context.obsolete().stream()
                .filter(node -> !rowsInSubtree(node.getId(), context.existing()).isEmpty())
                .count());
        return result;
    }

    @Transactional
    public Map<String, Object> structureFromPfd(Long projectId, String type, Long flowId) {
        return structureFromPfd(projectId, type, flowId, "SYNC");
    }

    /**
     * PFMEA ← PFD 同步。SYNC 按工序号更新现有节点并保留分析行；RESET 明确删除旧 PFD 子树后重建。
     */
    @Transactional
    public Map<String, Object> structureFromPfd(Long projectId, String type, Long flowId, String syncMode) {
        FmeaHeader header = requireHeaderForWrite(projectId, "PFMEA");
        String mode = syncMode == null ? "SYNC" : syncMode.trim().toUpperCase();
        if (!PFD_SYNC_MODES.contains(mode)) {
            throw new BizException("PFD 同步方式只能是 SYNC 或 RESET");
        }
        PfdMappingContext context = loadPfdMappingContext(header, flowId);
        List<FmeaStructure> existing = new ArrayList<>(context.existing());
        List<FmeaStructure> pfdNodes = new ArrayList<>(context.pfdNodes());
        Map<String, FmeaStructure> matched = new LinkedHashMap<>(context.matchedByStepNo());
        int resetRemoved = 0;
        int referencedCpRows = 0;

        if ("RESET".equals(mode)) {
            // 重建前先看有多少控制计划行引用了将被删除的分析行：删完后 fmea_row_id 会悬空，
            // 已批准的控制计划必须能在页面上看到「需复核」而不是继续显示一切正常。
            Set<Long> resetStructureIds = new HashSet<>();
            pfdNodes.forEach(node -> resetStructureIds.addAll(subtreeIds(node.getId(), existing)));
            if (!resetStructureIds.isEmpty()) {
                List<Long> resetRowIds = rowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery()
                                .in(FmeaRow::getStructureId, resetStructureIds))
                        .stream().map(FmeaRow::getId).toList();
                if (!resetRowIds.isEmpty()) {
                    Long refs = cpRowMapper.selectCount(Wrappers.<CpRow>lambdaQuery()
                            .in(CpRow::getFmeaRowId, resetRowIds));
                    referencedCpRows = refs == null ? 0 : refs.intValue();
                    if (referencedCpRows > 0) {
                        // 草稿控制计划也要断开：只标已批准计划会留下悬空的 fmea_row_id，
                        // 草稿之后被直接批准时页面看不出依据已经没了。
                        cpRowMapper.update(null, Wrappers.<CpRow>lambdaUpdate()
                                .in(CpRow::getFmeaRowId, resetRowIds)
                                .set(CpRow::getFmeaRowId, null));
                    }
                }
            }
            resetRemoved = pfdNodes.size();
            pfdNodes.forEach(node -> deleteStructureSubtree(node.getId(), existing));
            pfdNodes.clear();
            matched.clear();
        }

        FmeaStructure root = context.root();
        boolean rootCreated = false;
        String productName = rootNameService.projectProductName(header.getProjectId());
        if (root == null) {
            root = new FmeaStructure();
            root.setFmeaId(header.getId());
            root.setNodeType("过程项");
            root.setName(productName);
            root.setFunctionDesc(context.flow().getDescription());
            root.setSeq(nextStructureSeq(header.getId()));
            structureMapper.insert(root);
            existing.add(root);
            rootCreated = true;
        } else {
            root.setName(productName);
            if (!StringUtils.hasText(root.getFunctionDesc()) && StringUtils.hasText(context.flow().getDescription())) {
                root.setFunctionDesc(context.flow().getDescription());
            }
            structureMapper.updateById(root);
        }

        int inserted = 0;
        int updated = 0;
        List<BizProcessStep> ordered = context.steps();
        for (int index = 0; index < ordered.size(); index++) {
            BizProcessStep step = ordered.get(index);
            FmeaStructure node = matched.get(stepNo(step));
            if (node == null) {
                node = new FmeaStructure();
                node.setFmeaId(header.getId());
                node.setParentId(root.getId());
                node.setNodeType("过程步骤");
                applyPfdStep(node, step, context.flow().getId(), root.getId(), index + 1, false);
                structureMapper.insert(node);
                existing.add(node);
                inserted++;
            } else {
                applyPfdStep(node, step, context.flow().getId(), root.getId(), index + 1, true);
                structureMapper.updateById(node);
                updated++;
            }
        }

        Set<String> currentStepNos = ordered.stream().map(this::stepNo)
                .collect(java.util.stream.Collectors.toSet());
        int removed = resetRemoved;
        int keptObsolete = 0;
        if (!"RESET".equals(mode)) {
            for (FmeaStructure obsolete : context.obsolete()) {
                if (currentStepNos.contains(stepNoOfNode(obsolete, context.oldSteps()))) {
                    continue;
                }
                if (rowsInSubtree(obsolete.getId(), existing).isEmpty()) {
                    deleteStructureSubtree(obsolete.getId(), existing);
                    removed++;
                } else {
                    obsolete.setSeq(ordered.size() + ++keptObsolete);
                    structureMapper.updateById(obsolete);
                }
            }
        }

        if ("RESET".equals(mode)) {
            staleSourceService.markControlPlans(header.getProjectId(),
                    "PFMEA 依据 PFD 重建，请复核控制计划依据");
        }

        Map<String, Object> result = pfdMappingSummary(mode, context);
        result.put("rootCreated", rootCreated);
        result.put("rootName", productName);
        result.put("inserted", inserted);
        result.put("updated", updated);
        result.put("removed", removed);
        result.put("keptObsolete", keptObsolete);
        result.put("referencedCpRows", referencedCpRows);
        result.put("sourceFlowId", context.flow().getId());
        result.put("sourceFlowName", context.flow().getName());
        return result;
    }

    private PfdMappingContext loadPfdMappingContext(FmeaHeader header, Long flowId) {
        if (!"PFMEA".equals(header.getFmeaType())) {
            throw new BizException("只有 PFMEA 能从工艺流程图映射");
        }
        BizProcessFlow flow = flowMapper.selectById(flowId);
        if (flow == null) {
            throw new BizException(404, "流程图不存在");
        }
        if (!java.util.Objects.equals(header.getProjectId(), flow.getProjectId())) {
            throw new BizException("流程图不属于当前项目");
        }
        if (!"PROCESS".equalsIgnoreCase(flow.getPfdMode())) {
            throw new BizException("请选择「过程流程图」映射，初始流程图不含工序细节");
        }
        List<BizProcessStep> steps = orderedProcessSteps(flowId);
        if (steps.isEmpty()) {
            throw new BizException("该流程图还没有工序，先在 PFD 里画好再映射");
        }

        List<FmeaStructure> existing = structureMapper.selectList(
                Wrappers.<FmeaStructure>lambdaQuery()
                        .eq(FmeaStructure::getFmeaId, header.getId())
                        .orderByAsc(FmeaStructure::getSeq));
        FmeaStructure root = existing.stream()
                .filter(node -> node.getParentId() == null && "过程项".equals(node.getNodeType()))
                .findFirst().orElse(null);
        Set<Long> currentStepIds = steps.stream().map(BizProcessStep::getId)
                .collect(java.util.stream.Collectors.toSet());
        List<FmeaStructure> pfdNodes = existing.stream()
                .filter(node -> java.util.Objects.equals(node.getSourcePfdId(), flowId)
                        || (node.getSourcePfdId() == null
                        && sourcePfdNodeId(node) != null
                        && currentStepIds.contains(sourcePfdNodeId(node))))
                .toList();
        Set<Long> oldStepIds = pfdNodes.stream().map(this::sourcePfdNodeId)
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        Map<Long, BizProcessStep> oldSteps = oldStepIds.isEmpty() ? Map.of()
                : stepMapper.selectBatchIds(oldStepIds).stream()
                .collect(java.util.stream.Collectors.toMap(BizProcessStep::getId, step -> step));
        Map<String, FmeaStructure> matched = new LinkedHashMap<>();
        for (FmeaStructure node : pfdNodes) {
            String no = stepNoOfNode(node, oldSteps);
            if (StringUtils.hasText(no)) {
                matched.putIfAbsent(no, node);
            }
        }
        Set<String> current = steps.stream().map(this::stepNo)
                .collect(java.util.stream.Collectors.toSet());
        List<FmeaStructure> obsolete = pfdNodes.stream()
                .filter(node -> !current.contains(stepNoOfNode(node, oldSteps)))
                .toList();
        return new PfdMappingContext(header, flow, steps, existing, root, pfdNodes, matched, oldSteps, obsolete);
    }

    private Map<String, Object> pfdMappingSummary(String mode, PfdMappingContext context) {
        Set<String> current = context.steps().stream().map(this::stepNo)
                .collect(java.util.stream.Collectors.toSet());
        long matched = context.steps().stream().filter(step -> context.matchedByStepNo().containsKey(stepNo(step))).count();
        Set<Long> previousPfdIds = new LinkedHashSet<>();
        context.pfdNodes().stream().map(FmeaStructure::getSourcePfdId)
                .filter(java.util.Objects::nonNull).forEach(previousPfdIds::add);
        context.oldSteps().values().stream().map(BizProcessStep::getFlowId)
                .filter(java.util.Objects::nonNull).forEach(previousPfdIds::add);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mode", mode);
        result.put("flowId", context.flow().getId());
        result.put("flow", context.flow().getName());
        result.put("steps", context.steps().size());
        result.put("existingPfdSteps", context.pfdNodes().size());
        result.put("matched", matched);
        result.put("added", context.steps().size() - matched);
        result.put("obsolete", context.obsolete().size());
        result.put("previousPfdIds", previousPfdIds);
        result.put("currentStepNos", current);
        result.putAll(pfdAuthoredAnalysisSummary(context));
        return result;
    }

    private Map<String, Object> pfdAuthoredAnalysisSummary(PfdMappingContext context) {
        Set<Long> subtreeIds = new HashSet<>();
        context.pfdNodes().forEach(node ->
                subtreeIds.addAll(subtreeIds(node.getId(), context.existing())));
        List<FmeaStructure> structures = context.existing().stream()
                .filter(node -> subtreeIds.contains(node.getId()))
                .toList();
        long editedStructures = structures.stream()
                .filter(node -> hasEditedStructureAnalysis(node, context.oldSteps()))
                .count();
        List<FmeaRow> rows = subtreeIds.isEmpty() ? List.of()
                : rowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery()
                .in(FmeaRow::getStructureId, subtreeIds));
        long authoredRows = rows.size();
        long total = editedStructures + authoredRows;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("authoredAnalysisCount", total);
        result.put("authoredRowCount", authoredRows);
        result.put("hasAuthoredAnalysis", total > 0);
        return result;
    }

    private boolean hasEditedStructureAnalysis(FmeaStructure node, Map<Long, BizProcessStep> steps) {
        if (!StringUtils.hasText(node.getFunctionDesc()) && !StringUtils.hasText(node.getRequirement())) {
            return false;
        }
        Long sourceNodeId = sourcePfdNodeId(node);
        BizProcessStep source = sourceNodeId == null ? null : steps.get(sourceNodeId);
        if (source == null) {
            return true;
        }
        String mappedFunction = source.getOutputDesc();
        String mappedRequirement = firstText(source.getProductChar(), source.getProcessChar(), source.getKeyChar());
        return !sameText(node.getFunctionDesc(), mappedFunction)
                || !sameText(node.getRequirement(), mappedRequirement);
    }

    private boolean sameText(String left, String right) {
        String a = left == null ? "" : left.trim();
        String b = right == null ? "" : right.trim();
        return a.equals(b);
    }

    private List<BizProcessStep> orderedProcessSteps(Long flowId) {
        List<BizProcessStep> steps = stepMapper.selectList(Wrappers.<BizProcessStep>lambdaQuery()
                .eq(BizProcessStep::getFlowId, flowId)
                .orderByAsc(BizProcessStep::getSeq)
                .orderByAsc(BizProcessStep::getStepNo));
        if (steps.isEmpty()) {
            return steps;
        }
        Map<Long, BizProcessStep> byId = new LinkedHashMap<>();
        steps.forEach(step -> byId.put(step.getId(), step));
        Map<Long, Integer> indegree = new HashMap<>();
        Map<Long, Set<Long>> next = new HashMap<>();
        steps.forEach(step -> {
            indegree.put(step.getId(), 0);
            next.put(step.getId(), new LinkedHashSet<>());
        });
        java.util.function.BiConsumer<Long, Long> addEdge = (source, target) -> {
            if (source == null || target == null || source.equals(target) || !byId.containsKey(source)
                    || !byId.containsKey(target)) {
                return;
            }
            if (next.get(source).add(target)) {
                indegree.merge(target, 1, Integer::sum);
            }
        };
        steps.forEach(step -> addEdge.accept(step.getParentStepId(), step.getId()));
        linkMapper.selectList(Wrappers.<BizStepLink>lambdaQuery()
                        .eq(BizStepLink::getFlowId, flowId))
                .forEach(link -> addEdge.accept(link.getSourceStepId(), link.getTargetStepId()));
        Comparator<BizProcessStep> order = Comparator
                .comparing((BizProcessStep step) -> step.getSeq() == null ? Integer.MAX_VALUE : step.getSeq())
                .thenComparing(step -> step.getStepNo() == null ? "" : step.getStepNo())
                .thenComparing(BizProcessStep::getId);
        PriorityQueue<BizProcessStep> ready = new PriorityQueue<>(order);
        steps.stream().filter(step -> indegree.get(step.getId()) == 0).forEach(ready::add);
        List<BizProcessStep> result = new ArrayList<>();
        while (!ready.isEmpty()) {
            BizProcessStep step = ready.poll();
            result.add(step);
            for (Long target : next.get(step.getId())) {
                int left = indegree.merge(target, -1, Integer::sum);
                if (left == 0) {
                    ready.add(byId.get(target));
                }
            }
        }
        if (result.size() < steps.size()) {
            Set<Long> used = result.stream().map(BizProcessStep::getId)
                    .collect(java.util.stream.Collectors.toSet());
            steps.stream().filter(step -> !used.contains(step.getId())).sorted(order).forEach(result::add);
        }
        return result;
    }

    private void applyPfdStep(FmeaStructure node, BizProcessStep step, Long flowId, Long rootId,
                              int seq, boolean preserveAnalysis) {
        node.setParentId(rootId);
        node.setNodeType("过程步骤");
        node.setName(displayName(step));
        if (!preserveAnalysis || !StringUtils.hasText(node.getFunctionDesc())) {
            node.setFunctionDesc(step.getOutputDesc());
        }
        if (!preserveAnalysis || !StringUtils.hasText(node.getRequirement())) {
            node.setRequirement(firstText(step.getProductChar(), step.getProcessChar(), step.getKeyChar()));
        }
        node.setStepId(step.getId());
        node.setSourcePfdId(flowId);
        node.setSourcePfdNodeId(step.getId());
        node.setSeq(seq);
    }

    private String stepNo(BizProcessStep step) {
        return step.getStepNo() == null ? "" : step.getStepNo().trim();
    }

    private String stepNoOfNode(FmeaStructure node, Map<Long, BizProcessStep> oldSteps) {
        Long sourceNodeId = sourcePfdNodeId(node);
        BizProcessStep step = sourceNodeId == null ? null : oldSteps.get(sourceNodeId);
        if (step != null && StringUtils.hasText(step.getStepNo())) {
            return step.getStepNo().trim();
        }
        String name = node.getName() == null ? "" : node.getName().trim();
        int space = name.indexOf(' ');
        if (space > 0 && name.substring(0, space).matches("\\d+(?:-\\d+)?")) {
            return name.substring(0, space);
        }
        return "";
    }

    private Long sourcePfdNodeId(FmeaStructure node) {
        return node.getSourcePfdNodeId() != null ? node.getSourcePfdNodeId() : node.getStepId();
    }

    private List<FmeaRow> rowsInSubtree(Long rootId, List<FmeaStructure> structures) {
        Set<Long> ids = subtreeIds(rootId, structures);
        return rowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery().in(FmeaRow::getStructureId, ids));
    }

    private void deleteStructureSubtree(Long rootId, List<FmeaStructure> structures) {
        Set<Long> ids = subtreeIds(rootId, structures);
        List<FmeaRow> rows = rowMapper.selectList(
                Wrappers.<FmeaRow>lambdaQuery().in(FmeaRow::getStructureId, ids));
        if (!rows.isEmpty()) {
            List<Long> rowIds = rows.stream().map(FmeaRow::getId).toList();
            relationService.deleteForRows(rowIds);
            actionMapper.delete(Wrappers.<FmeaAction>lambdaQuery()
                    .in(FmeaAction::getRowId, rowIds));
            rowMapper.delete(Wrappers.<FmeaRow>lambdaQuery().in(FmeaRow::getStructureId, ids));
        }
        relationService.deleteForStructures(ids);
        referenceService.deleteLinksForStructures(ids);
        characteristicMapper.delete(Wrappers.<FmeaCharacteristic>lambdaQuery()
                .in(FmeaCharacteristic::getStructureId, ids));
        structureMapper.deleteBatchIds(ids);
        structures.removeIf(node -> ids.contains(node.getId()));
    }

    private Set<Long> subtreeIds(Long rootId, List<FmeaStructure> structures) {
        Set<Long> ids = new HashSet<>();
        ids.add(rootId);
        boolean changed;
        do {
            changed = false;
            for (FmeaStructure structure : structures) {
                if (structure.getParentId() != null && ids.contains(structure.getParentId())
                        && ids.add(structure.getId())) {
                    changed = true;
                }
            }
        } while (changed);
        return ids;
    }

    /**
     * DFMEA ← 产品结构树：保留完整父子层级，并用 productNodeId 记录来源。
     *
     * <p>和 PFMEA 的做法一致，重复映射只补齐新节点，不复制已有引用节点。</p>
     */
    @Transactional
    public Map<String, Object> structureFromProductTree(Long projectId, String type) {
        FmeaHeader header = requireHeaderForWrite(projectId, "DFMEA");
        if (!"DFMEA".equals(header.getFmeaType())) {
            throw new BizException("只有 DFMEA 能从产品结构树引用");
        }
        List<BizProductNode> productNodes = productNodeMapper.selectList(
                Wrappers.<BizProductNode>lambdaQuery()
                        .eq(BizProductNode::getProjectId, projectId)
                        .orderByAsc(BizProductNode::getSeq)
                        .orderByAsc(BizProductNode::getId));
        if (productNodes.isEmpty()) {
            throw new BizException("该项目还没有产品结构树，请先到「产品结构树」识别或维护");
        }

        List<FmeaStructure> existing = structureMapper.selectList(
                Wrappers.<FmeaStructure>lambdaQuery().eq(FmeaStructure::getFmeaId, header.getId()));
        Map<Long, Long> mappedIds = new LinkedHashMap<>();
        existing.stream().filter(node -> node.getProductNodeId() != null)
                .forEach(node -> mappedIds.put(node.getProductNodeId(), node.getId()));

        int inserted = 0;
        int seq = nextStructureSeq(header.getId());
        Map<Long, BizProductNode> productById = new LinkedHashMap<>();
        productNodes.forEach(node -> productById.put(node.getId(), node));
        for (int round = 0; round < productNodes.size() + 1; round++) {
            boolean progressed = false;
            for (BizProductNode source : productNodes) {
                if (mappedIds.containsKey(source.getId())) {
                    continue;
                }
                if (source.getParentId() != null && !mappedIds.containsKey(source.getParentId())) {
                    continue;
                }
                if (source.getParentId() != null && !productById.containsKey(source.getParentId())) {
                    continue;
                }
                FmeaStructure node = new FmeaStructure();
                node.setFmeaId(header.getId());
                node.setParentId(source.getParentId() == null ? null : mappedIds.get(source.getParentId()));
                node.setNodeType(source.getNodeType());
                node.setName(source.getName());
                node.setFunctionDesc(source.getRemark());
                node.setRequirement(source.getSpec());
                node.setProductNodeId(source.getId());
                node.setSeq(seq++);
                structureMapper.insert(node);
                mappedIds.put(source.getId(), node.getId());
                inserted++;
                progressed = true;
            }
            if (!progressed) break;
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tree", "产品结构树");
        result.put("nodes", productNodes.size());
        result.put("inserted", inserted);
        result.put("skipped", productNodes.size() - inserted);
        return result;
    }

    private String firstText(String... values) {
        for (String value : values) {
            if (StringUtils.hasText(value)) return value;
        }
        return null;
    }

    /**
     * AI 识别结果确认后批量建结构树。
     *
     * <p>按 parentIndex 的依赖顺序插入；父节点尚未建好的先挂起，下一轮再试。
     * 类型不合法时按层级纠偏，避免模型把「零件」标在根节点导致整批失败。</p>
     */
    @Transactional
    public Map<String, Object> createStructuresBulk(Long projectId, String type,
                                                    StructureBulkRequest request) {
        FmeaHeader header = requireHeaderForWrite(projectId, normalizeType(type));
        boolean pfmea = "PFMEA".equals(header.getFmeaType());
        Set<String> allowed = pfmea ? PFMEA_NODES : DFMEA_NODES;
        String rootType = pfmea ? "过程项" : "系统";
        String secondType = pfmea ? "过程步骤" : "子系统";
        String thirdType = pfmea ? "工作要素" : "零件";
        List<StructureBulkRequest.Node> nodes = request.nodes();
        Long[] ids = new Long[nodes.size()];
        List<String> messages = new ArrayList<>();
        int created = 0;

        for (int round = 0; round < nodes.size() + 1; round++) {
            boolean progressed = false;
            for (int index = 0; index < nodes.size(); index++) {
                if (ids[index] != null) {
                    continue;
                }
                StructureBulkRequest.Node node = nodes.get(index);
                String name = node.name() == null ? "" : node.name().trim();
                if (name.isBlank()) {
                    continue;
                }
                Integer parentIndex = node.parentIndex();
                boolean root = parentIndex == null;
                if (!root) {
                    if (parentIndex < 0 || parentIndex >= nodes.size() || parentIndex == index) {
                        messages.add("「" + name + "」的父节点下标无效，已跳过");
                        ids[index] = -1L;
                        continue;
                    }
                    if (ids[parentIndex] == null) {
                        // 父节点还没建，下一轮再试
                        continue;
                    }
                    if (ids[parentIndex] == -1L) {
                        messages.add("「" + name + "」的父节点无效，已跳过");
                        ids[index] = -1L;
                        continue;
                    }
                }
                String nodeType = node.nodeType() == null ? "" : node.nodeType().trim();
                if (!allowed.contains(nodeType)) {
                    nodeType = root ? rootType : thirdType;
                    messages.add("「" + name + "」类型按层级补为「" + nodeType + "」");
                }
                if (root && !rootType.equals(nodeType)) {
                    nodeType = rootType;
                    messages.add("根节点「" + name + "」改为「" + rootType + "」");
                }
                if (!root && rootType.equals(nodeType)) {
                    nodeType = secondType;
                    messages.add("「" + name + "」不是根节点，类型改为「" + secondType + "」");
                }
                FmeaStructure structure = new FmeaStructure();
                structure.setFmeaId(header.getId());
                structure.setParentId(root ? null : ids[parentIndex]);
                structure.setNodeType(nodeType);
                structure.setName(root && pfmea ? rootNameService.projectProductName(header.getProjectId()) : name);
                structure.setPosX(node.posX());
                structure.setPosY(node.posY());
                structure.setSeq(nextStructureSeq(header.getId()));
                structureMapper.insert(structure);
                ids[index] = structure.getId();
                created++;
                progressed = true;
            }
            if (!progressed) {
                break;
            }
        }
        int skipped = 0;
        for (Long id : ids) {
            if (id == null || id == -1L) {
                skipped++;
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("created", created);
        result.put("skipped", skipped);
        result.put("messages", messages);
        return result;
    }

    private String displayName(BizProcessStep step) {
        String no = step.getStepNo() == null ? "" : step.getStepNo();
        String name = step.getName() == null ? "" : step.getName();
        return no.isBlank() ? name : no + " " + name;
    }

    /* --------------------------------------- DFMEA 结构图（截图描点） */

    public String structureImage(Long projectId, String type) {
        FmeaHeader header = requireHeader(projectId, normalizeType(type));
        return header.getStructureImage();
    }

    @Transactional
    public void saveStructureImage(Long projectId, String type, String imageData) {
        FmeaHeader header = requireHeaderForWrite(projectId, normalizeType(type));
        if (StringUtils.hasText(imageData) && imageData.length() > 8_000_000) {
            throw new BizException("图片过大（上限约 6MB），请先压缩截图");
        }
        header.setStructureImage(StringUtils.hasText(imageData) ? imageData : null);
        headerMapper.updateById(header);
    }

    /* ------------------------------------------------ 特性库与特性节点 */

    public PageResult<FmeaCharacteristicLibrary> characteristicLibrary(
            Long projectId, String scopeType, String category, String keyword,
            long page, long size, boolean allSources) {
        if (projectId != null && !allSources) {
            projectAccessService.requireMember(projectId);
        }
        String scope = normalizeCharacteristicScope(scopeType);
        long safePage = Math.max(1, page);
        long safeSize = Math.max(1, Math.min(100, size));
        var query = Wrappers.<FmeaCharacteristicLibrary>lambdaQuery()
                .eq(FmeaCharacteristicLibrary::getScopeType, scope)
                .eq(FmeaCharacteristicLibrary::getEnabled, 1)
                .eq(StringUtils.hasText(category), FmeaCharacteristicLibrary::getCategory, category);
        if (!allSources) {
            query.and(projectId == null
                        ? wrapper -> wrapper.isNull(FmeaCharacteristicLibrary::getSourceProjectId)
                        : wrapper -> wrapper.isNull(FmeaCharacteristicLibrary::getSourceProjectId)
                        .or().eq(FmeaCharacteristicLibrary::getSourceProjectId, projectId));
        }
        if (StringUtils.hasText(keyword)) {
            String needle = keyword.trim();
            query.and(wrapper -> wrapper.like(FmeaCharacteristicLibrary::getCode, needle)
                    .or().like(FmeaCharacteristicLibrary::getDescription, needle)
                    .or().like(FmeaCharacteristicLibrary::getTechnicalRequirement, needle));
        }
        query.orderByAsc(FmeaCharacteristicLibrary::getCode)
                .orderByAsc(FmeaCharacteristicLibrary::getId);
        return PageResult.of(characteristicLibraryMapper.selectPage(new Page<>(safePage, safeSize), query));
    }

    @Transactional
    public Long createCharacteristicLibrary(Long projectId, CharacteristicLibraryRequest request) {
        if (projectId != null) {
            projectLifecycleService.beginBusinessWrite(projectId);
        }
        FmeaCharacteristicLibrary item = new FmeaCharacteristicLibrary();
        item.setScopeType(normalizeCharacteristicScope(request.scopeType()));
        item.setCode(blankToNull(request.code()));
        item.setDescription(request.description().trim());
        item.setCategory(blankToNull(request.category()));
        item.setTechnicalRequirement(blankToNull(request.technicalRequirement()));
        item.setSpecialSymbol(blankToNull(request.specialSymbol()));
        item.setSourceProjectId(projectId);
        if (StpUtil.isLogin()) {
            item.setCreatedBy(StpUtil.getLoginIdAsString());
        }
        item.setEnabled(1);
        characteristicLibraryMapper.insert(item);
        return item.getId();
    }

    @Transactional
    public void updateCharacteristicLibrary(Long id, CharacteristicLibraryRequest request) {
        FmeaCharacteristicLibrary item = characteristicLibraryMapper.selectById(id);
        if (item == null) {
            throw new BizException(404, "特性库条目不存在");
        }
        requireCharacteristicLibraryWrite(item);
        item.setScopeType(normalizeCharacteristicScope(request.scopeType()));
        item.setCode(blankToNull(request.code()));
        item.setDescription(request.description().trim());
        item.setCategory(blankToNull(request.category()));
        item.setTechnicalRequirement(blankToNull(request.technicalRequirement()));
        item.setSpecialSymbol(blankToNull(request.specialSymbol()));
        characteristicLibraryMapper.updateById(item);
    }

    @Transactional
    public void deleteCharacteristicLibrary(Long id) {
        FmeaCharacteristicLibrary item = characteristicLibraryMapper.selectById(id);
        if (item == null) {
            throw new BizException(404, "特性库条目不存在");
        }
        requireCharacteristicLibraryWrite(item);
        characteristicLibraryMapper.deleteById(id);
    }

    /** 项目贡献的条目按项目写权限校验；公司级条目只有基础数据维护权限才能改删。 */
    private void requireCharacteristicLibraryWrite(FmeaCharacteristicLibrary item) {
        if (item.getSourceProjectId() != null) {
            projectAccessService.requireWritableMember(item.getSourceProjectId());
        } else if (!StpUtil.hasPermission("dict.edit")) {
            throw new BizException(403, "公司级特性库条目需要基础数据维护权限");
        }
    }

    @Transactional
    public int addCharacteristics(Long structureId, List<CharacteristicSaveRequest> requests) {
        FmeaStructure structure = requireStructureForWrite(structureId);
        int seq = characteristicMapper.selectList(Wrappers.<FmeaCharacteristic>lambdaQuery()
                        .eq(FmeaCharacteristic::getStructureId, structureId))
                .stream().map(FmeaCharacteristic::getSeq).filter(java.util.Objects::nonNull)
                .max(Integer::compareTo).orElse(0);
        for (CharacteristicSaveRequest request : requests) {
            if (request == null || !StringUtils.hasText(request.description())) {
                throw new BizException("特性描述不能为空");
            }
            FmeaCharacteristic item = new FmeaCharacteristic();
            item.setFmeaId(structure.getFmeaId());
            item.setStructureId(structureId);
            item.setLibraryId(request.libraryId());
            item.setCode(blankToNull(request.code()));
            item.setDescription(request.description().trim());
            item.setCategory(blankToNull(request.category()));
            item.setTechnicalRequirement(blankToNull(request.technicalRequirement()));
            item.setSpecialSymbol(blankToNull(request.specialSymbol()));
            item.setSeq(++seq);
            characteristicMapper.insert(item);
        }
        return requests.size();
    }

    @Transactional
    public void updateCharacteristic(Long id, CharacteristicSaveRequest request) {
        FmeaCharacteristic item = characteristicMapper.selectById(id);
        if (item == null) {
            throw new BizException(404, "特性节点不存在");
        }
        requireHeaderByIdForWrite(item.getFmeaId());
        if (!StringUtils.hasText(request.description())) {
            throw new BizException("特性描述不能为空");
        }
        item.setLibraryId(request.libraryId());
        item.setCode(blankToNull(request.code()));
        item.setDescription(request.description().trim());
        item.setCategory(blankToNull(request.category()));
        item.setTechnicalRequirement(blankToNull(request.technicalRequirement()));
        item.setSpecialSymbol(blankToNull(request.specialSymbol()));
        characteristicMapper.updateById(item);
    }

    @Transactional
    public void deleteCharacteristic(Long id) {
        FmeaCharacteristic item = characteristicMapper.selectById(id);
        if (item == null) {
            throw new BizException(404, "特性节点不存在");
        }
        requireHeaderByIdForWrite(item.getFmeaId());
        characteristicMapper.deleteById(id);
    }

    /* ------------------------------------------ FE / FM / FC / PC / DC 局部分析节点 */

    @Transactional
    public Long createAnalysisNode(AnalysisNodeSaveRequest request) {
        if (request.structureId() == null) {
            throw new BizException("结构节点不能为空");
        }
        FmeaStructure structure = requireStructureForWrite(request.structureId());
        FmeaHeader header = requireHeaderByIdForWrite(structure.getFmeaId());
        FmeaRow row = new FmeaRow();
        row.setFmeaId(header.getId());
        row.setStructureId(structure.getId());
        row.setSeq(nextRowSeq(header.getId()));
        row.setSource("MANUAL");
        if (request.sourceRowId() != null) {
            FmeaRow source = rowMapper.selectById(request.sourceRowId());
            if (source == null || !header.getId().equals(source.getFmeaId())) {
                throw new BizException("上级分析节点不属于当前 FMEA");
            }
            copyAnalysisContext(source, row);
        }
        applyAnalysisNode(row, structure, request);
        rowMapper.insert(row);
        persistNullableScores(row);
        markDownstreamStale(header, "独立分析节点被新增");
        return row.getId();
    }

    @Transactional
    public void updateAnalysisNode(Long id, AnalysisNodeSaveRequest request) {
        FmeaRow row = requireRow(id);
        if (request.structureId() != null && !request.structureId().equals(row.getStructureId())) {
            throw new BizException("不能把分析节点移动到另一结构");
        }
        FmeaStructure structure = structureMapper.selectById(row.getStructureId());
        String oldFmDesc = row.getFmDesc();
        applyAnalysisNode(row, structure, request);
        rowMapper.updateById(row);
        if ("failureMode".equals(request.kind())) {
            referenceService.propagateFmText(row.getStructureId(), oldFmDesc, row.getFmDesc());
        }
        referenceService.refreshSnapshotsForRow(row);
        markDownstreamStale(headerMapper.selectById(row.getFmeaId()), "独立分析节点被修改");
    }

    private void applyAnalysisNode(FmeaRow row, FmeaStructure structure, AnalysisNodeSaveRequest request) {
        String kind = request.kind() == null ? "" : request.kind().trim();
        if (!ANALYSIS_NODE_KINDS.contains(kind)) {
            throw new BizException("不支持的分析节点类型");
        }
        if (!StringUtils.hasText(request.description())) {
            throw new BizException("描述不能为空");
        }
        validateOptionalScore(request.severity());
        validateOptionalScore(request.occurrence());
        validateOptionalScore(request.detection());
        String description = request.description().trim();
        boolean elementFailure = "failureMode".equals(kind)
                && structure != null && "工作要素".equals(structure.getNodeType());
        switch (kind) {
            case "failureMode" -> {
                row.setFmDesc(description);
                if (elementFailure) {
                    row.setSeverity(request.severity());
                    row.setOccurrence(request.occurrence());
                    row.setDetection(request.detection());
                    row.setCauseCategory(StringUtils.hasText(request.causeCategory())
                            ? request.causeCategory().trim()
                            : blankToNull(structure.getWorkElementCategory()));
                }
            }
            case "failureEffect" -> {
                row.setFeDesc(description);
                row.setSeverity(request.severity());
                row.setImpactScope(blankToNull(request.impactScope()));
            }
            case "failureCause" -> {
                row.setFcDesc(description);
                row.setCauseCategory(blankToNull(request.causeCategory()));
            }
            case "preventionControl" -> {
                row.setPcDesc(description);
                row.setOccurrence(request.occurrence());
            }
            case "detectionControl" -> {
                row.setDcDesc(description);
                row.setDetection(request.detection());
            }
            default -> throw new BizException("不支持的分析节点类型");
        }
        row.setAp(!elementFailure && validScore(row.getSeverity()) && validScore(row.getOccurrence())
                && validScore(row.getDetection())
                ? apMatrixService.lookup(row.getSeverity(), row.getOccurrence(), row.getDetection())
                : null);
    }

    /** 旧表给 S/O/D 设了 DEFAULT 5；独立节点未评分时必须显式写 NULL，避免假 AP。 */
    private void persistNullableScores(FmeaRow row) {
        rowMapper.update(null, Wrappers.<FmeaRow>lambdaUpdate()
                .eq(FmeaRow::getId, row.getId())
                .set(FmeaRow::getSeverity, row.getSeverity())
                .set(FmeaRow::getOccurrence, row.getOccurrence())
                .set(FmeaRow::getDetection, row.getDetection())
                .set(FmeaRow::getAp, row.getAp()));
    }

    private void copyAnalysisContext(FmeaRow source, FmeaRow target) {
        target.setFeDesc(source.getFeDesc());
        target.setImpactScope(source.getImpactScope());
        target.setFmDesc(source.getFmDesc());
        target.setFcDesc(source.getFcDesc());
        target.setCauseCategory(source.getCauseCategory());
        target.setPcDesc(source.getPcDesc());
        target.setDcDesc(source.getDcDesc());
        target.setSeverity(source.getSeverity());
        target.setOccurrence(source.getOccurrence());
        target.setDetection(source.getDetection());
        target.setDecision(source.getDecision());
        target.setDecisionNote(source.getDecisionNote());
    }

    private void validateOptionalScore(Integer value) {
        if (value != null && (value < 1 || value > 10)) {
            throw new BizException("评分必须在 1-10");
        }
    }

    private String normalizeCharacteristicScope(String value) {
        String scope = value == null ? "" : value.trim().toUpperCase();
        if (!Set.of("PRODUCT", "PROCESS").contains(scope)) {
            throw new BizException("特性库范围只能是 PRODUCT / PROCESS");
        }
        return scope;
    }

    private String blankToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private String normalizeAiText(String value) {
        return value == null ? "" : value.replaceAll("\\s+", "").toLowerCase();
    }

    private String characteristicKey(Long structureId, String description) {
        String text = description == null ? "" : description.replaceAll("\\s+", "").toLowerCase();
        return structureId + "|" + text;
    }

    private String workElementCategory(String code) {
        return switch (code == null ? "" : code.trim().toUpperCase()) {
            case "MAN" -> "人";
            case "MACHINE" -> "机";
            case "MATERIAL" -> "料";
            case "METHOD" -> "法";
            case "ENVIRONMENT" -> "环";
            default -> null;
        };
    }

    /* ------------------------------------------------------- 分析行 */

    @Transactional
    public Long createRow(Long projectId, String type, FmeaRowSaveRequest request) {
        FmeaHeader header = requireHeaderForWrite(projectId, normalizeType(type));
        FmeaStructure structure = structureMapper.selectById(request.structureId());
        if (structure == null || !structure.getFmeaId().equals(header.getId())) {
            throw new BizException("结构节点不属于当前 FMEA");
        }
        FmeaRow row = new FmeaRow();
        row.setFmeaId(header.getId());
        applyRow(row, request, header);
        row.setSeq(nextRowSeq(header.getId()));
        rowMapper.insert(row);
        markDownstreamStale(header, "分析行被新增");
        return row.getId();
    }

    /**
     * AI 候选经用户勾选、编辑并显式填写 S/O/D 后批量保存。
     *
     * <p>逐条复用 {@link #applyRow} 的字段校验和 AP 查表；任一结构不属于当前 FMEA
     * 或任一评分越界都会整批回滚。来源固定为 AI_ASSISTED，服务端不采信前端传入的来源。</p>
     */
    @Transactional
    public Map<String, Object> createRowsBulk(Long projectId, String type, FmeaRowBulkRequest request) {
        FmeaHeader header = requireHeaderForWrite(projectId, normalizeType(type));
        Set<Long> structureIds = request.rows().stream()
                .map(FmeaRowSaveRequest::structureId)
                .collect(java.util.stream.Collectors.toSet());
        List<FmeaStructure> structures = structureMapper.selectBatchIds(structureIds);
        if (structures.size() != structureIds.size()
                || structures.stream().anyMatch(node -> !header.getId().equals(node.getFmeaId()))) {
            throw new BizException("存在不属于当前 FMEA 的结构节点");
        }
        int seq = nextRowSeq(header.getId());
        int created = 0;
        for (FmeaRowSaveRequest item : request.rows()) {
            FmeaRow row = new FmeaRow();
            row.setFmeaId(header.getId());
            row.setSource("AI_ASSISTED");
            applyRow(row, item, header);
            row.setSeq(seq++);
            rowMapper.insert(row);
            created++;
        }
        markDownstreamStale(header, "AI 候选被人工确认");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("created", created);
        result.put("source", "AI_ASSISTED");
        return result;
    }

    /**
     * 只采纳 AI 功能/特性：写回聚焦节点的空功能字段并追加特性，不创建失效行。
     */
    @Transactional
    public Map<String, Object> applyAiProfile(Long projectId, String type,
                                              FmeaAiProfileRequest request) {
        FmeaHeader header = requireHeaderForWrite(projectId, normalizeType(type));
        FmeaStructure node = structureMapper.selectById(request.structureId());
        if (node == null || !header.getId().equals(node.getFmeaId())) {
            throw new BizException("结构节点不属于当前 FMEA");
        }
        boolean functionApplied = false;
        if (StringUtils.hasText(request.functionDesc())
                && !StringUtils.hasText(node.getFunctionDesc())) {
            node.setFunctionDesc(request.functionDesc().trim());
            structureMapper.update(null, Wrappers.<FmeaStructure>lambdaUpdate()
                    .eq(FmeaStructure::getId, node.getId())
                    .set(FmeaStructure::getFunctionDesc, node.getFunctionDesc()));
            functionApplied = true;
        }
        if (StringUtils.hasText(request.functionCategory())
                && !StringUtils.hasText(node.getFunctionCategory())) {
            node.setFunctionCategory(request.functionCategory().trim());
            structureMapper.update(null, Wrappers.<FmeaStructure>lambdaUpdate()
                    .eq(FmeaStructure::getId, node.getId())
                    .set(FmeaStructure::getFunctionCategory, node.getFunctionCategory()));
            functionApplied = true;
        }
        if (StringUtils.hasText(request.requirement())
                && !StringUtils.hasText(node.getRequirement())) {
            node.setRequirement(request.requirement().trim());
            structureMapper.update(null, Wrappers.<FmeaStructure>lambdaUpdate()
                    .eq(FmeaStructure::getId, node.getId())
                    .set(FmeaStructure::getRequirement, node.getRequirement()));
            functionApplied = true;
        }

        List<FmeaAiCharacteristic> drafts = request.characteristics() == null
                ? List.of() : request.characteristics();
        List<FmeaCharacteristic> existing = characteristicMapper.selectList(
                Wrappers.<FmeaCharacteristic>lambdaQuery()
                        .eq(FmeaCharacteristic::getStructureId, node.getId()));
        Set<String> keys = existing.stream()
                .map(item -> characteristicKey(item.getStructureId(), item.getDescription()))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<Long, Integer> seq = new HashMap<>();
        existing.forEach(item -> seq.merge(item.getStructureId(),
                item.getSeq() == null ? 0 : item.getSeq(), Math::max));
        int created = 0;
        int skipped = 0;
        List<Long> characteristicIds = new ArrayList<>();
        for (FmeaAiCharacteristic draft : drafts) {
            String description = draft.charName() == null ? "" : draft.charName().trim();
            if (!StringUtils.hasText(description)
                    || !keys.add(characteristicKey(node.getId(), description))) {
                skipped++;
                continue;
            }
            FmeaCharacteristic item = new FmeaCharacteristic();
            item.setFmeaId(header.getId());
            item.setStructureId(node.getId());
            item.setCode(blankToNull(draft.code()));
            item.setDescription(description);
            item.setCategory(blankToNull(draft.category()));
            item.setTechnicalRequirement(blankToNull(draft.technicalRequirement()));
            item.setSpecialSymbol(blankToNull(draft.specialSymbol()));
            item.setSeq(seq.merge(node.getId(), 1, Integer::sum));
            characteristicMapper.insert(item);
            characteristicIds.add(item.getId());
            created++;
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("functionApplied", functionApplied);
        result.put("characteristicsCreated", created);
        result.put("characteristicsSkipped", skipped);
        result.put("characteristicIds", characteristicIds);
        result.put("source", "AI_ASSISTED");
        return result;
    }

    /**
     * 用户确认单类型 AI 候选后，按节点类型写成独立分析行。
     *
     * <p>与整链写入不同：一行只代表一种节点（FM / FE / FC / PC / DC），
     * 从上游行复制链路上下文后只覆盖本类型字段，保证画布上能挂到正确的父节点。</p>
     */
    @Transactional
    public Map<String, Object> applyAiNodes(Long projectId, String type,
                                            FmeaAiNodeApplyRequest request) {
        FmeaHeader header = requireHeaderForWrite(projectId, normalizeType(type));
        FmeaStructure structure = structureMapper.selectById(request.structureId());
        if (structure == null || !header.getId().equals(structure.getFmeaId())) {
            throw new BizException("结构节点不属于当前 FMEA");
        }
        String kind = request.kind() == null ? "" : request.kind().trim();
        if (!ANALYSIS_NODE_KINDS.contains(kind)) {
            throw new BizException("不支持的分析节点类型");
        }
        FmeaRow source = null;
        if (request.sourceRowId() != null) {
            source = rowMapper.selectById(request.sourceRowId());
            if (source == null || !header.getId().equals(source.getFmeaId())
                    || !structure.getId().equals(source.getStructureId())) {
                throw new BizException("上游分析节点不属于当前结构节点");
            }
        }
        List<FmeaRow> rows = rowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery()
                .eq(FmeaRow::getFmeaId, header.getId())
                .eq(FmeaRow::getStructureId, structure.getId()));
        Set<String> existing = new LinkedHashSet<>();
        for (FmeaRow row : rows) {
            if (!aiNodeMatchesParent(kind, row, source)) {
                continue;
            }
            String value = aiNodeValue(kind, row);
            if (StringUtils.hasText(value)) {
                existing.add(normalizeAiText(value));
            }
        }
        int seq = nextRowSeq(header.getId());
        int created = 0;
        int skipped = 0;
        for (FmeaAiNodeApplyRequest.Item item : request.items()) {
            String description = item.description() == null ? "" : item.description().trim();
            if (!StringUtils.hasText(description)
                    || !existing.add(normalizeAiText(description))) {
                skipped++;
                continue;
            }
            FmeaRow row = new FmeaRow();
            row.setFmeaId(header.getId());
            row.setStructureId(structure.getId());
            row.setSeq(seq++);
            row.setSource("AI_ASSISTED");
            if (source != null) {
                copyAnalysisContext(source, row);
            }
            applyAiNodeKind(row, kind, item, description);
            row.setAp(validScore(row.getSeverity()) && validScore(row.getOccurrence())
                    && validScore(row.getDetection())
                    ? apMatrixService.lookup(row.getSeverity(), row.getOccurrence(), row.getDetection())
                    : null);
            rowMapper.insert(row);
            created++;
        }
        if (created > 0) {
            markDownstreamStale(header, "AI 分类型分析节点被人工确认");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("created", created);
        result.put("skipped", skipped);
        result.put("source", "AI_ASSISTED");
        return result;
    }

    /**
     * 画布原地生成：FE / PC / DC 优先回填空字段，没有空行时复制上游上下文新增一行。
     *
     * <p>与 {@link #applyAiNodes} 的区别：抽屉里的“独立分析节点”每次新增一行；
     * 画布菜单要求不覆盖人工数据，也不能在已有 FE 的行上再塞第二个 FE。</p>
     */
    @Transactional
    public FmeaAiInlineWriteResult applyAiInlineNodes(Long projectId, String type,
                                                      FmeaAiNodeApplyRequest request) {
        FmeaHeader header = requireHeaderForWrite(projectId, normalizeType(type));
        FmeaStructure structure = structureMapper.selectById(request.structureId());
        if (structure == null || !header.getId().equals(structure.getFmeaId())) {
            throw new BizException("结构节点不属于当前 FMEA");
        }
        String kind = request.kind() == null ? "" : request.kind().trim();
        if (!ANALYSIS_NODE_KINDS.contains(kind)) {
            throw new BizException("不支持的分析节点类型");
        }
        FmeaRow sourceRow = null;
        if (request.sourceRowId() != null) {
            sourceRow = rowMapper.selectById(request.sourceRowId());
            if (sourceRow == null || !header.getId().equals(sourceRow.getFmeaId())
                    || !structure.getId().equals(sourceRow.getStructureId())) {
                throw new BizException("上游分析节点不属于当前结构节点");
            }
        }
        final FmeaRow source = sourceRow;
        List<FmeaRow> rows = rowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery()
                .eq(FmeaRow::getFmeaId, header.getId())
                .eq(FmeaRow::getStructureId, structure.getId()));
        Set<String> existing = new LinkedHashSet<>();
        for (FmeaRow row : rows) {
            if (!aiNodeMatchesParent(kind, row, source)) {
                continue;
            }
            String value = aiNodeValue(kind, row);
            if (StringUtils.hasText(value)) {
                existing.add(normalizeAiText(value));
            }
        }
        Set<Long> used = new HashSet<>();
        int seq = nextRowSeq(header.getId());
        List<Long> rowIds = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        List<String> messages = new ArrayList<>();
        int created = 0;
        int filled = 0;
        int skipped = 0;
        for (FmeaAiNodeApplyRequest.Item item : request.items()) {
            String description = item.description() == null ? "" : item.description().trim();
            if (!StringUtils.hasText(description)
                    || !existing.add(normalizeAiText(description))) {
                skipped++;
                continue;
            }
            FmeaRow target = isFillableNodeKind(kind)
                    ? rows.stream()
                    .filter(row -> !used.contains(row.getId()))
                    .filter(row -> aiNodeMatchesParent(kind, row, source))
                    .filter(row -> !StringUtils.hasText(aiNodeValue(kind, row)))
                    .findFirst().orElse(null)
                    : null;
            if (target != null) {
                used.add(target.getId());
                applyAiNodeKind(target, kind, item, description);
                target.setAp(apOrNull(target.getSeverity(), target.getOccurrence(),
                        target.getDetection()));
                rowMapper.updateById(target);
                rowIds.add(target.getId());
                labels.add(description);
                filled++;
                continue;
            }
            FmeaRow row = new FmeaRow();
            row.setFmeaId(header.getId());
            row.setStructureId(structure.getId());
            row.setSeq(seq++);
            row.setSource("AI_ASSISTED");
            if (source != null) {
                copyAnalysisContext(source, row);
            }
            applyAiNodeKind(row, kind, item, description);
            row.setAp(apOrNull(row.getSeverity(), row.getOccurrence(), row.getDetection()));
            rowMapper.insert(row);
            rowIds.add(row.getId());
            labels.add(description);
            created++;
        }
        if (created + filled > 0) {
            markDownstreamStale(header, "AI 原地生成分析节点");
        }
        if (skipped > 0) {
            messages.add("已忽略 " + skipped + " 条重复或为空的候选");
        }
        return new FmeaAiInlineWriteResult(created, filled, skipped, null, null, null,
                rowIds, labels, messages);
    }

    private boolean isFillableNodeKind(String kind) {
        return "failureEffect".equals(kind) || "preventionControl".equals(kind)
                || "detectionControl".equals(kind);
    }

    private String apOrNull(Integer severity, Integer occurrence, Integer detection) {
        return validScore(severity) && validScore(occurrence) && validScore(detection)
                ? apMatrixService.lookup(severity, occurrence, detection) : null;
    }

    private void applyAiNodeKind(FmeaRow row, String kind, FmeaAiNodeApplyRequest.Item item,
                                 String description) {
        switch (kind) {
            case "failureMode" -> row.setFmDesc(description);
            case "failureEffect" -> {
                row.setFeDesc(description);
                if (item.severity() != null) {
                    row.setSeverity(item.severity());
                }
                if (StringUtils.hasText(item.impactScope())) {
                    row.setImpactScope(normalizeAiImpactScope(item.impactScope()));
                }
            }
            case "failureCause" -> {
                row.setFcDesc(description);
                row.setCauseCategory(normalizeAiCauseCategory(item.causeCategory()));
                if (item.occurrence() != null) {
                    row.setOccurrence(item.occurrence());
                }
                if (item.detection() != null) {
                    row.setDetection(item.detection());
                }
            }
            case "preventionControl" -> {
                row.setPcDesc(description);
                if (item.occurrence() != null) {
                    row.setOccurrence(item.occurrence());
                }
            }
            case "detectionControl" -> {
                row.setDcDesc(description);
                if (item.detection() != null) {
                    row.setDetection(item.detection());
                }
            }
            default -> throw new BizException("不支持的分析节点类型");
        }
    }

    private boolean aiNodeMatchesParent(String kind, FmeaRow row, FmeaRow source) {
        return switch (kind) {
            case "failureMode" -> true;
            case "failureEffect", "failureCause" -> source == null
                    || !StringUtils.hasText(source.getFmDesc())
                    || normalizeAiText(source.getFmDesc()).equals(normalizeAiText(row.getFmDesc()));
            case "preventionControl", "detectionControl" -> source == null
                    || (!StringUtils.hasText(source.getFcDesc())
                    ? (!StringUtils.hasText(source.getFmDesc())
                    || normalizeAiText(source.getFmDesc()).equals(normalizeAiText(row.getFmDesc())))
                    : normalizeAiText(source.getFcDesc()).equals(normalizeAiText(row.getFcDesc())));
            default -> true;
        };
    }

    private String aiNodeValue(String kind, FmeaRow row) {
        return switch (kind) {
            case "failureMode" -> row.getFmDesc();
            case "failureEffect" -> row.getFeDesc();
            case "failureCause" -> row.getFcDesc();
            case "preventionControl" -> row.getPcDesc();
            case "detectionControl" -> row.getDcDesc();
            default -> null;
        };
    }

    private String normalizeAiImpactScope(String raw) {
        String text = raw == null ? "" : raw.trim().toUpperCase();
        if (text.contains("USER") || text.contains("用户") || text.contains("整车")) {
            return "最终用户";
        }
        if (text.contains("PLANT") || text.contains("客户") || text.contains("下工序")
                || text.contains("工厂")) {
            return "下工序";
        }
        return "本厂";
    }

    private String normalizeAiCauseCategory(String raw) {
        String text = raw == null ? "" : raw.trim().toUpperCase();
        String label = workElementCategory(text);
        if (label != null) {
            return label;
        }
        if (text.contains("人")) return "人";
        if (text.contains("机")) return "机";
        if (text.contains("料")) return "料";
        if (text.contains("法")) return "法";
        if (text.contains("环")) return "环";
        return blankToNull(raw);
    }

    /**
     * 用户确认结构层 AI 候选后写入 fmea_structure。
     *
     * <p>子节点类型由服务端按父节点层级推导，不采信前端传值：
     * PFMEA 过程项→过程步骤→工作要素；DFMEA 系统→子系统→零件→特性。</p>
     */
    @Transactional
    public Map<String, Object> applyAiStructures(Long projectId, String type,
                                                 FmeaAiStructureApplyRequest request) {
        FmeaHeader header = requireHeaderForWrite(projectId, normalizeType(type));
        FmeaStructure parent = structureMapper.selectById(request.parentId());
        if (parent == null || !header.getId().equals(parent.getFmeaId())) {
            throw new BizException("父结构节点不属于当前 FMEA");
        }
        String childType = nextStructureNodeType(parent, "PFMEA".equals(header.getFmeaType()));
        Set<String> existing = structureMapper.selectList(Wrappers.<FmeaStructure>lambdaQuery()
                        .eq(FmeaStructure::getParentId, parent.getId()))
                .stream()
                .map(FmeaStructure::getName)
                .filter(StringUtils::hasText)
                .map(this::normalizeAiText)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        int seq = nextStructureSeq(header.getId());
        int created = 0;
        int skipped = 0;
        List<Long> nodeIds = new ArrayList<>();
        for (FmeaAiStructureApplyRequest.Item item : request.items()) {
            String name = item.name() == null ? "" : item.name().trim();
            if (!StringUtils.hasText(name) || !existing.add(normalizeAiText(name))) {
                skipped++;
                continue;
            }
            FmeaStructure node = new FmeaStructure();
            node.setFmeaId(header.getId());
            node.setParentId(parent.getId());
            node.setNodeType(childType);
            node.setName(name);
            if ("工作要素".equals(childType)) {
                node.setWorkElementCategory(normalizeAiCauseCategory(item.category()));
            }
            node.setSeq(seq++);
            structureMapper.insert(node);
            nodeIds.add(node.getId());
            created++;
        }
        if (created > 0) {
            markDownstreamStale(header, "AI 结构候选被人工确认");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("created", created);
        result.put("skipped", skipped);
        result.put("nodeType", childType);
        result.put("nodeIds", nodeIds);
        result.put("source", "AI_ASSISTED");
        return result;
    }

    private String nextStructureNodeType(FmeaStructure parent, boolean pfmea) {
        String nodeType = parent.getNodeType() == null ? "" : parent.getNodeType().trim();
        if (pfmea) {
            return switch (nodeType) {
                case "过程项" -> "过程步骤";
                case "过程步骤" -> "工作要素";
                default -> throw new BizException("「" + nodeType + "」下不能再分解结构节点");
            };
        }
        return switch (nodeType) {
            case "系统" -> "子系统";
            case "子系统" -> "零件";
            case "零件" -> "特性";
            default -> throw new BizException("「" + nodeType + "」下不能再分解结构节点");
        };
    }

    /**
     * PFMEA 改动后，把该项目已批准的控制计划标为「来源已变更」。
     *
     * <p>控制计划的行是从 PFMEA 映射出来的：PFMEA 的风险分析改了，
     * 控制计划里针对旧风险的探测/反应计划就不再对得上。标记而不是自动退回草稿，
     * 因为退回会冲掉 approval 记录。</p>
     */
    private void markDownstreamStale(FmeaHeader header, String what) {
        if (header == null) {
            return;
        }
        staleSourceService.markControlPlans(header.getProjectId(),
                "PFMEA " + what + "后发生变化，请复核控制计划依据");
    }

    @Transactional
    public String updateRow(Long id, FmeaRowSaveRequest request) {
        FmeaRow row = requireRow(id);
        FmeaHeader header = headerMapper.selectById(row.getFmeaId());
        FmeaStructure structure = structureMapper.selectById(request.structureId());
        if (structure == null || !structure.getFmeaId().equals(row.getFmeaId())) {
            throw new BizException("结构节点不属于当前 FMEA");
        }
        if (request.structureId() != null && !request.structureId().equals(row.getStructureId())
                && referenceService.hasLinksForRow(row.getId())) {
            throw new BizException("该分析行被失效引用锚定，不能移动到另一结构；请先解除引用");
        }
        Long oldStructureId = row.getStructureId();
        String oldFmDesc = row.getFmDesc();
        applyRow(row, request, header);
        // 整行快照显式落库：删除处置决定、清空措施后评分等 null 字段必须真正清掉
        rowMapper.update(null, Wrappers.<FmeaRow>lambdaUpdate()
                .eq(FmeaRow::getId, row.getId())
                .set(FmeaRow::getStructureId, row.getStructureId())
                .set(FmeaRow::getFeDesc, row.getFeDesc())
                .set(FmeaRow::getImpactScope, row.getImpactScope())
                .set(FmeaRow::getFmDesc, row.getFmDesc())
                .set(FmeaRow::getFcDesc, row.getFcDesc())
                .set(FmeaRow::getCauseCategory, row.getCauseCategory())
                .set(FmeaRow::getPcDesc, row.getPcDesc())
                .set(FmeaRow::getDcDesc, row.getDcDesc())
                .set(FmeaRow::getSeverity, row.getSeverity())
                .set(FmeaRow::getOccurrence, row.getOccurrence())
                .set(FmeaRow::getDetection, row.getDetection())
                .set(FmeaRow::getAp, row.getAp())
                .set(FmeaRow::getDecision, row.getDecision())
                .set(FmeaRow::getDecisionNote, row.getDecisionNote())
                .set(FmeaRow::getCharNo, row.getCharNo())
                .set(FmeaRow::getSpecialSymbol, row.getSpecialSymbol())
                .set(FmeaRow::getActionDesc, row.getActionDesc())
                .set(FmeaRow::getActionOwner, row.getActionOwner())
                .set(FmeaRow::getActionDue, row.getActionDue())
                .set(FmeaRow::getActionStatus, row.getActionStatus())
                .set(FmeaRow::getActionTaken, row.getActionTaken())
                .set(FmeaRow::getActionDoneAt, row.getActionDoneAt())
                .set(FmeaRow::getPostSeverity, row.getPostSeverity())
                .set(FmeaRow::getPostOccurrence, row.getPostOccurrence())
                .set(FmeaRow::getPostDetection, row.getPostDetection())
                .set(FmeaRow::getPostAp, row.getPostAp())
                .set(FmeaRow::getRemark, row.getRemark()));
        if (oldStructureId != null && oldStructureId.equals(row.getStructureId())
                && oldFmDesc != null && !oldFmDesc.equals(row.getFmDesc())) {
            referenceService.propagateFmText(row.getStructureId(), oldFmDesc, row.getFmDesc());
        }
        referenceService.refreshSnapshotsForRow(row);
        markDownstreamStale(header, "分析行被修改");
        return row.getAp();
    }

    @Transactional
    public void deleteRow(Long id) {
        FmeaRow existing = requireRow(id);
        FmeaHeader header = headerMapper.selectById(existing.getFmeaId());
        relationService.deleteForRows(List.of(id));
        referenceService.reanchorBeforeRowDelete(id, existing.getFmeaId());
        rowMapper.deleteById(id);
        markDownstreamStale(header, "分析行被删除");
        actionMapper.delete(Wrappers.<FmeaAction>lambdaQuery().eq(FmeaAction::getRowId, id));
    }

    @Transactional
    public Long addAction(Long rowId, String actionType, String description, String owner,
                          java.time.LocalDate dueDate, String operator) {
        requireRow(rowId);
        if (!Set.of("预防", "探测").contains(actionType)) {
            throw new BizException("措施类型只能是 预防 / 探测");
        }
        FmeaAction action = new FmeaAction();
        action.setRowId(rowId);
        action.setActionType(actionType);
        action.setDescription(description);
        action.setOwner(owner);
        action.setDueDate(dueDate);
        action.setStatus("未开始");
        actionMapper.insert(action);
        return action.getId();
    }

    @Transactional
    public void deleteAction(Long id) {
        FmeaAction action = actionMapper.selectById(id);
        if (action == null) {
            throw new BizException(404, "措施不存在");
        }
        requireRow(action.getRowId());
        actionMapper.deleteById(id);
    }

    /** 发布：AP=H 的行必须已给出处置决定。 */
    @Transactional
    public void publish(Long projectId, String type, String operator) {
        publish(projectId, type, null, operator);
    }

    @Transactional
    public void publish(Long projectId, String type, Long pfdId, String operator) {
        FmeaHeader header = requireHeaderForWrite(projectId, normalizeType(type));
        FmeaCompleteness completeness = completenessService.checkForPublish(header, pfdId);
        if (!completeness.publishable()) {
            throw new BizException("FMEA 发布前检查未通过：" + String.join("；", completeness.blocking()));
        }
        header.setStatus("已发布");
        header.setApprovedBy(operator);
        header.setApprovedAt(LocalDateTime.now());
        headerMapper.updateById(header);
    }

    @Transactional
    public void withdraw(Long projectId, String type) {
        FmeaHeader header = requireHeaderForLifecycleWrite(projectId, normalizeType(type));
        header.setStatus("草稿");
        header.setApprovedBy(null);
        header.setApprovedAt(null);
        headerMapper.updateById(header);
    }

    /* ------------------------------------------------------- 内部 */

    private void applyStructure(FmeaStructure structure, StructureSaveRequest request, FmeaHeader header) {
        Set<String> allowed = "PFMEA".equals(header.getFmeaType()) ? PFMEA_NODES : DFMEA_NODES;
        if (!allowed.contains(request.nodeType())) {
            throw new BizException("节点类型只能是：" + String.join(" / ", allowed));
        }
        if (request.parentId() != null) {
            FmeaStructure parent = structureMapper.selectById(request.parentId());
            if (parent == null || !parent.getFmeaId().equals(header.getId())) {
                throw new BizException("上级节点不属于当前 FMEA");
            }
            if ("过程项".equals(request.nodeType()) || "系统".equals(request.nodeType())) {
                throw new BizException("「" + request.nodeType() + "」只能作为根节点");
            }
            // 沿 parentId 向上回溯：不允许挂到自己或自己的子孙下，避免结构树成环。
            // visited 同时兜住历史数据里已经存在的环，防止死循环。
            Set<Long> visited = new HashSet<>();
            Long cursor = request.parentId();
            while (cursor != null) {
                if (structure.getId() != null && cursor.equals(structure.getId())) {
                    throw new BizException("不能将节点移动到自己的下级节点中");
                }
                if (!visited.add(cursor)) {
                    throw new BizException("FMEA 结构存在循环引用，请先修复上级节点");
                }
                FmeaStructure ancestor = structureMapper.selectById(cursor);
                cursor = ancestor == null ? null : ancestor.getParentId();
            }
        } else if (!"过程项".equals(request.nodeType()) && !"系统".equals(request.nodeType())) {
            throw new BizException("根节点必须是「过程项」或「系统」");
        }
        structure.setParentId(request.parentId());
        structure.setNodeType(request.nodeType());
        structure.setName(request.name().trim());
        structure.setFunctionDesc(request.functionDesc());
        structure.setFunctionCategory(request.functionCategory());
        structure.setRequirement(request.requirement());
        structure.setWorkElementCategory(request.workElementCategory());
        structure.setPosX(request.posX());
        structure.setPosY(request.posY());
    }

    private void applyRow(FmeaRow row, FmeaRowSaveRequest request, FmeaHeader header) {
        row.setStructureId(request.structureId());
        row.setFeDesc(request.feDesc());
        row.setImpactScope(request.impactScope());
        row.setFmDesc(request.fmDesc());
        row.setFcDesc(request.fcDesc());
        row.setCauseCategory(request.causeCategory());
        row.setPcDesc(request.pcDesc());
        row.setDcDesc(request.dcDesc());
        row.setSeverity(request.severity());
        row.setOccurrence(request.occurrence());
        row.setDetection(request.detection());
        row.setAp(apMatrixService.lookup(request.severity(), request.occurrence(), request.detection()));
        if (StringUtils.hasText(request.decision()) && !DECISIONS.contains(request.decision())) {
            throw new BizException("处置决定只能是 降低 / 接受 / 转移");
        }
        row.setDecision(request.decision());
        row.setDecisionNote(request.decisionNote());
        row.setCharNo(request.charNo());
        row.setSpecialSymbol(request.specialSymbol());

        // 第 6 步：优化。措施后三项填全才重查 AP，否则清空，避免出现没有依据的评级
        row.setActionDesc(request.actionDesc());
        row.setActionOwner(request.actionOwner());
        row.setActionDue(request.actionDue());
        row.setActionStatus(StringUtils.hasText(request.actionStatus())
                ? request.actionStatus() : "未开始");
        row.setActionTaken(request.actionTaken());
        row.setActionDoneAt(request.actionDoneAt());
        row.setPostSeverity(request.postSeverity());
        row.setPostOccurrence(request.postOccurrence());
        row.setPostDetection(request.postDetection());
        row.setPostAp(request.postSeverity() != null && request.postOccurrence() != null
                && request.postDetection() != null
                ? apMatrixService.lookup(request.postSeverity(), request.postOccurrence(),
                request.postDetection())
                : null);
        row.setRemark(request.remark());
    }

    private FmeaHeader requireHeader(Long projectId, String type) {
        projectAccessService.requireMember(projectId);
        FmeaHeader header = headerMapper.selectOne(Wrappers.<FmeaHeader>lambdaQuery()
                .eq(FmeaHeader::getProjectId, projectId)
                .eq(FmeaHeader::getFmeaType, type));
        if (header == null) {
            throw new BizException(404, "该项目还没有 " + type + "，请先创建");
        }
        return header;
    }

    private FmeaHeader requireHeaderForWrite(Long projectId, String type) {
        FmeaHeader header = requireHeader(projectId, type);
        return requireHeaderByIdForWrite(header.getId());
    }

    private FmeaHeader requireHeaderByIdForWrite(Long id) {
        FmeaHeader header = requireHeaderByIdForLifecycleWrite(id);
        if ("已发布".equals(header.getStatus())) {
            throw new BizException(409, "FMEA 已发布，请先撤回发布再修改");
        }
        return header;
    }

    private FmeaHeader requireHeaderForLifecycleWrite(Long projectId, String type) {
        FmeaHeader header = requireHeader(projectId, type);
        return requireHeaderByIdForLifecycleWrite(header.getId());
    }

    private FmeaHeader requireHeaderByIdForLifecycleWrite(Long id) {
        FmeaHeader header = headerMapper.selectById(id);
        if (header == null) {
            throw new BizException(404, "FMEA 不存在");
        }
        projectLifecycleService.beginBusinessWrite(header.getProjectId());
        header = headerMapper.selectById(id);
        if (header == null) {
            throw new BizException(404, "FMEA 不存在");
        }
        return header;
    }

    private FmeaStructure requireStructureForWrite(Long id) {
        FmeaStructure structure = structureMapper.selectById(id);
        if (structure == null) {
            throw new BizException(404, "结构节点不存在");
        }
        requireHeaderByIdForWrite(structure.getFmeaId());
        structure = structureMapper.selectById(id);
        if (structure == null) {
            throw new BizException(404, "结构节点不存在");
        }
        return structure;
    }

    private FmeaRow requireRow(Long id) {
        FmeaRow row = rowMapper.selectById(id);
        if (row == null) {
            throw new BizException(404, "分析行不存在");
        }
        requireHeaderByIdForWrite(row.getFmeaId());
        row = rowMapper.selectById(id);
        if (row == null) {
            throw new BizException(404, "分析行不存在");
        }
        return row;
    }

    private String normalizeType(String type) {
        String normalized = type == null ? "" : type.trim().toUpperCase();
        if (!TYPES.contains(normalized)) {
            throw new BizException("FMEA 类型只能是 DFMEA / PFMEA");
        }
        return normalized;
    }

    private Integer nextStructureSeq(Long fmeaId) {
        return structureMapper.selectList(Wrappers.<FmeaStructure>lambdaQuery()
                        .eq(FmeaStructure::getFmeaId, fmeaId))
                .stream().map(FmeaStructure::getSeq).filter(java.util.Objects::nonNull)
                .max(Integer::compareTo).orElse(0) + 1;
    }

    private boolean validScore(Integer value) {
        return value != null && value >= 1 && value <= 10;
    }

    private Integer nextRowSeq(Long fmeaId) {
        return rowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery().eq(FmeaRow::getFmeaId, fmeaId))
                .stream().map(FmeaRow::getSeq).filter(java.util.Objects::nonNull)
                .max(Integer::compareTo).orElse(0) + 1;
    }

    private List<StructureNodeView> buildTree(List<FmeaStructure> structures,
                                              Map<Long, List<CharacteristicView>> characteristics) {
        Map<Long, StructureNodeView> index = new LinkedHashMap<>();
        structures.forEach(item -> {
            StructureNodeView view = StructureNodeView.of(item);
            view.setCharacteristics(characteristics.getOrDefault(item.getId(), List.of()));
            index.put(item.getId(), view);
        });
        List<StructureNodeView> roots = new ArrayList<>();
        for (FmeaStructure structure : structures) {
            StructureNodeView view = index.get(structure.getId());
            StructureNodeView parent = structure.getParentId() == null
                    ? null : index.get(structure.getParentId());
            if (parent == null) {
                roots.add(view);
            } else {
                parent.getChildren().add(view);
            }
        }
        return roots;
    }
}
