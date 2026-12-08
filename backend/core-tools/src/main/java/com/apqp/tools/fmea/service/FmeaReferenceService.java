package com.apqp.tools.fmea.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.cp.service.StaleSourceService;
import com.apqp.tools.fmea.dto.FmeaAiCauseApplyRequest;
import com.apqp.tools.fmea.dto.FmeaReferenceCandidateView;
import com.apqp.tools.fmea.dto.FmeaReferenceCreateRequest;
import com.apqp.tools.fmea.dto.FmeaRowLinkView;
import com.apqp.tools.fmea.entity.FmeaHeader;
import com.apqp.tools.fmea.entity.FmeaRow;
import com.apqp.tools.fmea.entity.FmeaRowLink;
import com.apqp.tools.fmea.entity.FmeaStructure;
import com.apqp.tools.fmea.mapper.FmeaHeaderMapper;
import com.apqp.tools.fmea.mapper.FmeaRowLinkMapper;
import com.apqp.tools.fmea.mapper.FmeaRowMapper;
import com.apqp.tools.fmea.mapper.FmeaStructureMapper;
import com.apqp.tools.pfd.entity.BizProcessStep;
import com.apqp.tools.pfd.mapper.BizProcessStepMapper;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.project.service.ProjectLifecycleService;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * PFMEA 失效网引用：解析、候选、建档与级联维护。
 *
 * <p>引用不复制 PC/DC/O/D/S，读取时从源分组（同结构 + 同 fmDesc）实时解析；
 * 这样要素层修改一次，所有引用它的 FM 都会同步显示最新措施与评分。</p>
 */
@Service
@RequiredArgsConstructor
public class FmeaReferenceService {

    public static final String LINK_CAUSE = "CAUSE";
    public static final String LINK_EFFECT = "EFFECT";

    public static final String TARGET_ELEMENT_FAILURE = "ELEMENT_FAILURE";
    public static final String TARGET_STEP_FAILURE = "STEP_FAILURE";
    public static final String TARGET_EXTERNAL_FE = "EXTERNAL_FE";

    public static final String SCOPE_SAME_STEP_ELEMENT = "SAME_STEP_ELEMENT";
    public static final String SCOPE_PREVIOUS_STEP = "PREVIOUS_STEP";
    public static final String SCOPE_DOWNSTREAM_STEP = "DOWNSTREAM_STEP";
    public static final String SCOPE_EXTERNAL_FE = "EXTERNAL_FE";

    private static final Set<String> LINK_TYPES = Set.of(LINK_CAUSE, LINK_EFFECT);
    private static final Set<String> TARGET_KINDS = Set.of(
            TARGET_ELEMENT_FAILURE, TARGET_STEP_FAILURE, TARGET_EXTERNAL_FE);
    private static final Set<String> SCOPES = Set.of(
            SCOPE_SAME_STEP_ELEMENT, SCOPE_PREVIOUS_STEP,
            SCOPE_DOWNSTREAM_STEP, SCOPE_EXTERNAL_FE);
    private static final Set<String> TYPES = Set.of("DFMEA", "PFMEA");

    private final FmeaHeaderMapper headerMapper;
    private final FmeaStructureMapper structureMapper;
    private final FmeaRowMapper rowMapper;
    private final FmeaRowLinkMapper linkMapper;
    private final BizProcessStepMapper stepMapper;
    private final ApMatrixService apMatrixService;
    private final ProjectAccessService projectAccessService;
    private final ProjectLifecycleService projectLifecycleService;
    private final StaleSourceService staleSourceService;

    /* ------------------------------------------------------------ 读模型 */

    public List<FmeaRowLinkView> resolveCanvas(FmeaHeader header,
                                               List<FmeaStructure> structures,
                                               List<FmeaRow> rows) {
        List<FmeaRowLink> links = linkMapper.selectList(Wrappers.<FmeaRowLink>lambdaQuery()
                .eq(FmeaRowLink::getFmeaId, header.getId())
                .orderByAsc(FmeaRowLink::getSeq)
                .orderByAsc(FmeaRowLink::getId));
        return resolveViews(buildContext(header, structures, rows, links));
    }

    public List<FmeaReferenceCandidateView> candidates(Long projectId, String type,
                                                       Long sourceRowId, String scope) {
        FmeaHeader header = requireHeader(projectId, normalizeType(type));
        Context context = loadContext(header);
        FmeaRow source = rowMapper.selectById(sourceRowId);
        if (source == null || !header.getId().equals(source.getFmeaId())) {
            throw new BizException(404, "失效模式分析行不存在");
        }
        String normalizedScope = scope == null ? "" : scope.trim().toUpperCase();
        if (!SCOPES.contains(normalizedScope)) {
            throw new BizException("不支持的候选范围：" + scope);
        }
        FmeaRow sourceAnchor = groupAnchor(context, source.getStructureId(), source.getFmDesc());
        Set<String> linked = linkedKeys(context, sourceAnchor == null ? source.getId() : sourceAnchor.getId());
        FmeaStructure sourceStructure = context.structureById().get(source.getStructureId());
        List<FmeaStructure> steps = sourceStructure == null ? List.of()
                : orderedSteps(context, sourceStructure.getParentId());
        int sourceIndex = indexOfStep(steps, sourceStructure == null ? null : sourceStructure.getId());

        List<FmeaReferenceCandidateView> result = new ArrayList<>();
        switch (normalizedScope) {
            case SCOPE_SAME_STEP_ELEMENT -> {
                if (sourceStructure == null || !"过程步骤".equals(sourceStructure.getNodeType())) {
                    return result;
                }
                result.addAll(elementCandidates(context, sourceStructure, linked));
            }
            case SCOPE_PREVIOUS_STEP -> {
                if (sourceIndex > 0) {
                    result.addAll(stepCandidates(context, steps.get(sourceIndex - 1), normalizedScope, linked));
                }
            }
            case SCOPE_DOWNSTREAM_STEP -> {
                if (sourceIndex >= 0) {
                    for (int i = sourceIndex + 1; i < steps.size(); i++) {
                        result.addAll(stepCandidates(context, steps.get(i), normalizedScope, linked));
                    }
                }
            }
            case SCOPE_EXTERNAL_FE -> result.addAll(externalFeCandidates(context, linked));
            default -> {
            }
        }
        return result;
    }

    /* ------------------------------------------------------------ 建立 / 删除 */

    @Transactional
    public List<FmeaRowLinkView> createLinks(Long projectId, String type,
                                             FmeaReferenceCreateRequest request) {
        FmeaHeader header = requireHeaderForWrite(projectId, normalizeType(type));
        Context context = loadContext(header);
        String linkType = request.linkType() == null ? "" : request.linkType().trim().toUpperCase();
        if (!LINK_TYPES.contains(linkType)) {
            throw new BizException("引用类型只能是 CAUSE / EFFECT");
        }
        FmeaRow source = context.rowById().get(request.sourceRowId());
        if (source == null) {
            throw new BizException(404, "失效模式分析行不存在");
        }
        FmeaStructure sourceStructure = context.structureById().get(source.getStructureId());
        if (sourceStructure == null || !"过程步骤".equals(sourceStructure.getNodeType())) {
            throw new BizException("只有工序层的失效模式可以建立引用");
        }
        FmeaRow sourceAnchor = groupAnchor(context, sourceStructure.getId(), source.getFmDesc());
        if (sourceAnchor == null) {
            throw new BizException("请先填写失效模式再添加引用");
        }
        List<FmeaStructure> steps = orderedSteps(context, sourceStructure.getParentId());
        int sourceIndex = indexOfStep(steps, sourceStructure.getId());

        int nextSeq = nextLinkSeq(header.getId());
        int created = 0;
        for (FmeaReferenceCreateRequest.Item item : request.items()) {
            String targetKind = item.targetKind() == null ? "" : item.targetKind().trim().toUpperCase();
            if (!TARGET_KINDS.contains(targetKind)) {
                throw new BizException("不支持的引用目标：" + item.targetKind());
            }
            FmeaRow targetAnchor = null;
            FmeaStructure targetStructure = null;
            String targetDesc = trimToNull(item.targetDescription());
            Integer targetSeverity = item.targetSeverity();

            if (!TARGET_EXTERNAL_FE.equals(targetKind)) {
                if (item.targetStructureId() == null) {
                    throw new BizException("引用目标结构不能为空");
                }
                targetStructure = context.structureById().get(item.targetStructureId());
                if (targetStructure == null || !header.getId().equals(targetStructure.getFmeaId())) {
                    throw new BizException("引用目标结构不属于当前 FMEA");
                }
                targetAnchor = resolveTargetAnchor(context, targetStructure,
                        item.targetRowId(), targetDesc);
                if (targetAnchor == null) {
                    throw new BizException("未找到对应的失效分组，请刷新后重试");
                }
                targetDesc = trimToNull(targetAnchor.getFmDesc());
                validateDirection(linkType, targetKind, sourceStructure, targetStructure,
                        sourceIndex, steps);
            } else {
                if (!LINK_EFFECT.equals(linkType)) {
                    throw new BizException("外部 FE 只能作为失效后果引用");
                }
                if (targetDesc == null) {
                    throw new BizException("外部失效后果不能为空");
                }
                validateSeverity(targetSeverity);
            }

            if (duplicateExists(context, sourceAnchor.getId(), linkType, targetKind, targetAnchor, targetDesc)) {
                continue;
            }
            FmeaRowLink link = new FmeaRowLink();
            link.setFmeaId(header.getId());
            link.setLinkType(linkType);
            link.setSourceStructureId(sourceStructure.getId());
            link.setSourceRowId(sourceAnchor.getId());
            link.setSourceFmDesc(sourceAnchor.getFmDesc());
            link.setTargetKind(targetKind);
            link.setTargetStructureId(targetStructure == null ? null : targetStructure.getId());
            link.setTargetRowId(targetAnchor == null ? null : targetAnchor.getId());
            link.setTargetDesc(targetDesc);
            link.setTargetSeverity(TARGET_EXTERNAL_FE.equals(targetKind) ? targetSeverity : null);
            link.setSeq(nextSeq++);
            linkMapper.insert(link);
            created++;
        }
        if (created == 0) {
            throw new BizException("所选原因都已引用过");
        }
        markDownstreamStale(header, "失效原因/后果引用被新增");
        return resolveCanvas(header, context.structures(), context.rows());
    }

    /**
     * 采纳 AI 原因：先写入对应 4M 要素失效行，再建立 CAUSE 引用。
     * 两步在同一事务内，任一步失败整体回滚。
     */
    @Transactional
    public Map<String, Object> applyAiCauses(Long projectId, String type,
                                             FmeaAiCauseApplyRequest request) {
        FmeaHeader header = requireHeaderForWrite(projectId, normalizeType(type));
        Context context = loadContext(header);
        FmeaRow source = context.rowById().get(request.sourceRowId());
        if (source == null) {
            throw new BizException(404, "失效模式分析行不存在");
        }
        FmeaStructure step = context.structureById().get(source.getStructureId());
        if (step == null || !"过程步骤".equals(step.getNodeType())) {
            throw new BizException("只有工序层的失效模式可以采纳 AI 原因");
        }
        FmeaRow sourceAnchor = groupAnchor(context, step.getId(), source.getFmDesc());
        if (sourceAnchor == null) {
            throw new BizException("请先填写失效模式再推荐原因");
        }
        List<Long> rowIds = new ArrayList<>();
        List<Long> linkIds = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        Set<Long> linkedTargets = new HashSet<>();
        for (FmeaRowLink link : context.links()) {
            if (LINK_CAUSE.equals(link.getLinkType())
                    && Objects.equals(link.getSourceRowId(), sourceAnchor.getId())
                    && link.getTargetRowId() != null) {
                linkedTargets.add(link.getTargetRowId());
            }
        }
        int seq = nextLinkSeq(header.getId());
        for (FmeaAiCauseApplyRequest.Item item : request.items()) {
            FmeaStructure element = resolveOrCreateElement(header, step, item, context);
            FmeaRow failure = findOrCreateElementFailure(header, element, item);
            rowIds.add(failure.getId());
            labels.add(item.description().trim());
            if (!linkedTargets.add(failure.getId())) {
                continue;
            }
            FmeaRowLink link = new FmeaRowLink();
            link.setFmeaId(header.getId());
            link.setLinkType(LINK_CAUSE);
            link.setSourceStructureId(step.getId());
            link.setSourceRowId(sourceAnchor.getId());
            link.setSourceFmDesc(sourceAnchor.getFmDesc());
            link.setTargetKind(TARGET_ELEMENT_FAILURE);
            link.setTargetStructureId(element.getId());
            link.setTargetRowId(failure.getId());
            link.setTargetDesc(failure.getFmDesc());
            link.setSeq(seq++);
            linkMapper.insert(link);
            linkIds.add(link.getId());
        }
        markDownstreamStale(header, "AI 失效原因被采纳");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("created", linkIds.size());
        result.put("rowIds", rowIds);
        result.put("linkIds", linkIds);
        result.put("labels", labels);
        return result;
    }

    private FmeaStructure resolveOrCreateElement(FmeaHeader header, FmeaStructure step,
                                                 FmeaAiCauseApplyRequest.Item item, Context context) {
        if (item.targetElementStructureId() != null) {
            FmeaStructure element = context.structureById().get(item.targetElementStructureId());
            if (element == null || !"工作要素".equals(element.getNodeType())
                    || !Objects.equals(element.getParentId(), step.getId())) {
                throw new BizException("AI 原因的目标要素不属于当前工序");
            }
            return element;
        }
        String category = normalizeCategory(item.createElementCategory());
        if (category == null) {
            throw new BizException("请为 AI 原因选择目标 4M 要素");
        }
        String name = trimToNull(item.createElementName());
        FmeaStructure element = new FmeaStructure();
        element.setFmeaId(header.getId());
        element.setParentId(step.getId());
        element.setNodeType("工作要素");
        element.setName(name == null ? category + "要素" : name);
        element.setWorkElementCategory(category);
        element.setSeq(nextStructureSeq(header.getId()));
        structureMapper.insert(element);
        return element;
    }

    private FmeaRow findOrCreateElementFailure(FmeaHeader header, FmeaStructure element,
                                               FmeaAiCauseApplyRequest.Item item) {
        List<FmeaRow> existing = rowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery()
                .eq(FmeaRow::getFmeaId, header.getId())
                .eq(FmeaRow::getStructureId, element.getId())
                .eq(FmeaRow::getFmDesc, item.description().trim())
                .orderByAsc(FmeaRow::getSeq)
                .orderByAsc(FmeaRow::getId));
        if (!existing.isEmpty()) {
            return existing.get(0);
        }
        FmeaRow row = new FmeaRow();
        row.setFmeaId(header.getId());
        row.setStructureId(element.getId());
        row.setSeq(nextRowSeq(header.getId()));
        row.setFmDesc(item.description().trim());
        row.setPcDesc(trimToNull(item.pcDesc()));
        row.setDcDesc(trimToNull(item.dcDesc()));
        row.setCauseCategory(normalizeCategory(item.causeCategory()) == null
                ? element.getWorkElementCategory() : normalizeCategory(item.causeCategory()));
        row.setOccurrence(item.occurrence());
        row.setDetection(item.detection());
        row.setSeverity(null);
        row.setSource("AI_ASSISTED");
        rowMapper.insert(row);
        // 旧表 DEFAULT 5 会给要素失效伪造 S/O/D；显式写回 NULL。
        rowMapper.update(null, Wrappers.<FmeaRow>lambdaUpdate()
                .eq(FmeaRow::getId, row.getId())
                .set(FmeaRow::getSeverity, null)
                .set(FmeaRow::getOccurrence, row.getOccurrence())
                .set(FmeaRow::getDetection, row.getDetection())
                .set(FmeaRow::getAp, null));
        return row;
    }

    private String normalizeCategory(String value) {
        String code = value == null ? "" : value.trim().toUpperCase();
        return switch (code) {
            case "MAN", "人" -> "人";
            case "MACHINE", "机" -> "机";
            case "MATERIAL", "料" -> "料";
            case "METHOD", "法" -> "法";
            case "ENVIRONMENT", "环" -> "环";
            default -> null;
        };
    }

    private int nextStructureSeq(Long fmeaId) {
        return structureMapper.selectList(Wrappers.<FmeaStructure>lambdaQuery()
                        .eq(FmeaStructure::getFmeaId, fmeaId))
                .stream().map(FmeaStructure::getSeq).filter(Objects::nonNull)
                .max(Integer::compareTo).orElse(0) + 1;
    }

    private int nextRowSeq(Long fmeaId) {
        return rowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery()
                        .eq(FmeaRow::getFmeaId, fmeaId))
                .stream().map(FmeaRow::getSeq).filter(Objects::nonNull)
                .max(Integer::compareTo).orElse(0) + 1;
    }

    @Transactional
    public void deleteLink(Long id) {
        FmeaRowLink link = linkMapper.selectById(id);
        if (link == null) {
            throw new BizException(404, "失效引用不存在");
        }
        FmeaHeader header = requireHeaderByIdForWrite(link.getFmeaId());
        linkMapper.deleteById(id);
        markDownstreamStale(header, "失效引用被解除");
    }

    public boolean hasLinksForStructure(Long structureId) {
        if (structureId == null) {
            return false;
        }
        Long count = linkMapper.selectCount(Wrappers.<FmeaRowLink>lambdaQuery()
                .eq(FmeaRowLink::getSourceStructureId, structureId)
                .or()
                .eq(FmeaRowLink::getTargetStructureId, structureId));
        return count != null && count > 0;
    }

    public boolean hasLinksForRow(Long rowId) {
        if (rowId == null) {
            return false;
        }
        Long count = linkMapper.selectCount(Wrappers.<FmeaRowLink>lambdaQuery()
                .eq(FmeaRowLink::getSourceRowId, rowId)
                .or()
                .eq(FmeaRowLink::getTargetRowId, rowId));
        return count != null && count > 0;
    }

    /* ------------------------------------------------------------ 级联维护 */

    /**
     * 删除分析行前调用：如果它是分组锚点，把引用重新锚定到同组下一行；
     * 同组没有剩余行时解除相关引用。
     */
    @Transactional
    public void reanchorBeforeRowDelete(Long rowId, Long fmeaId) {
        if (rowId == null) {
            return;
        }
        FmeaRow row = rowMapper.selectById(rowId);
        if (row == null) {
            return;
        }
        FmeaRow nextAnchor = null;
        if (StringUtils.hasText(row.getFmDesc())) {
            List<FmeaRow> siblings = rowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery()
                            .eq(FmeaRow::getFmeaId, fmeaId)
                            .eq(FmeaRow::getStructureId, row.getStructureId())
                            .eq(FmeaRow::getFmDesc, row.getFmDesc())
                            .ne(FmeaRow::getId, rowId))
                    .stream()
                    .sorted(rowOrder())
                    .toList();
            if (!siblings.isEmpty()) {
                nextAnchor = siblings.get(0);
            }
        }
        if (nextAnchor != null) {
            Long targetId = nextAnchor.getId();
            String desc = nextAnchor.getFmDesc();
            linkMapper.update(null, Wrappers.<FmeaRowLink>lambdaUpdate()
                    .eq(FmeaRowLink::getFmeaId, fmeaId)
                    .eq(FmeaRowLink::getSourceRowId, rowId)
                    .set(FmeaRowLink::getSourceRowId, targetId)
                    .set(FmeaRowLink::getSourceFmDesc, desc));
            linkMapper.update(null, Wrappers.<FmeaRowLink>lambdaUpdate()
                    .eq(FmeaRowLink::getFmeaId, fmeaId)
                    .eq(FmeaRowLink::getTargetRowId, rowId)
                    .set(FmeaRowLink::getTargetRowId, targetId)
                    .set(FmeaRowLink::getTargetDesc, desc));
            return;
        }
        linkMapper.delete(Wrappers.<FmeaRowLink>lambdaQuery()
                .eq(FmeaRowLink::getFmeaId, fmeaId)
                .eq(FmeaRowLink::getSourceRowId, rowId)
                .or()
                .eq(FmeaRowLink::getTargetRowId, rowId));
    }

    @Transactional
    public void deleteLinksForRows(Collection<Long> rowIds) {
        if (rowIds == null || rowIds.isEmpty()) {
            return;
        }
        linkMapper.delete(Wrappers.<FmeaRowLink>lambdaQuery()
                .in(FmeaRowLink::getSourceRowId, rowIds)
                .or()
                .in(FmeaRowLink::getTargetRowId, rowIds));
    }

    @Transactional
    public void deleteLinksForStructures(Collection<Long> structureIds) {
        if (structureIds == null || structureIds.isEmpty()) {
            return;
        }
        linkMapper.delete(Wrappers.<FmeaRowLink>lambdaQuery()
                .in(FmeaRowLink::getSourceStructureId, structureIds)
                .or()
                .in(FmeaRowLink::getTargetStructureId, structureIds));
    }

    /** 行文本修改后刷新链接快照。 */
    @Transactional
    public void refreshSnapshotsForRow(FmeaRow row) {
        if (row == null || row.getId() == null) {
            return;
        }
        if (StringUtils.hasText(row.getFmDesc())) {
            linkMapper.update(null, Wrappers.<FmeaRowLink>lambdaUpdate()
                    .eq(FmeaRowLink::getSourceRowId, row.getId())
                    .set(FmeaRowLink::getSourceFmDesc, row.getFmDesc()));
            linkMapper.update(null, Wrappers.<FmeaRowLink>lambdaUpdate()
                    .eq(FmeaRowLink::getTargetRowId, row.getId())
                    .set(FmeaRowLink::getTargetDesc, row.getFmDesc()));
        }
    }

    /**
     * 柔性失效文本编辑：把同结构下的旧 FM 文本一并改为新文本，并同步引用快照。
     * 画布按文本分组，只改一行会把一个 FM 拆成两段。
     */
    @Transactional
    public void propagateFmText(Long structureId, String oldFmDesc, String newFmDesc) {
        if (structureId == null || !StringUtils.hasText(oldFmDesc) || !StringUtils.hasText(newFmDesc)
                || normalize(oldFmDesc).equals(normalize(newFmDesc))) {
            return;
        }
        rowMapper.update(null, Wrappers.<FmeaRow>lambdaUpdate()
                .eq(FmeaRow::getStructureId, structureId)
                .eq(FmeaRow::getFmDesc, oldFmDesc)
                .set(FmeaRow::getFmDesc, newFmDesc));
        linkMapper.update(null, Wrappers.<FmeaRowLink>lambdaUpdate()
                .eq(FmeaRowLink::getSourceStructureId, structureId)
                .eq(FmeaRowLink::getSourceFmDesc, oldFmDesc)
                .set(FmeaRowLink::getSourceFmDesc, newFmDesc));
        linkMapper.update(null, Wrappers.<FmeaRowLink>lambdaUpdate()
                .eq(FmeaRowLink::getTargetStructureId, structureId)
                .eq(FmeaRowLink::getTargetDesc, oldFmDesc)
                .set(FmeaRowLink::getTargetDesc, newFmDesc));
    }

    /* ------------------------------------------------------------ 解析内部 */

    private record Context(
            FmeaHeader header,
            List<FmeaStructure> structures,
            Map<Long, FmeaStructure> structureById,
            List<FmeaRow> rows,
            Map<Long, FmeaRow> rowById,
            List<FmeaRowLink> links,
            Map<String, List<FmeaRow>> fmGroups
    ) {
    }

    private record CauseValues(
            List<String> pcDescs,
            List<String> dcDescs,
            Integer occurrence,
            Integer detection
    ) {
    }

    private record EffectValues(String feDesc, Integer severity) {
    }

    private Context buildContext(FmeaHeader header, List<FmeaStructure> structures,
                                 List<FmeaRow> rows, List<FmeaRowLink> links) {
        Map<Long, FmeaStructure> structureById = new LinkedHashMap<>();
        structures.forEach(item -> structureById.put(item.getId(), item));
        Map<Long, FmeaRow> rowById = new LinkedHashMap<>();
        rows.forEach(item -> rowById.put(item.getId(), item));
        return new Context(header, structures, structureById, rows, rowById, links, groupRows(rows));
    }

    private Context loadContext(FmeaHeader header) {
        List<FmeaStructure> structures = structureMapper.selectList(
                Wrappers.<FmeaStructure>lambdaQuery()
                        .eq(FmeaStructure::getFmeaId, header.getId())
                        .orderByAsc(FmeaStructure::getSeq)
                        .orderByAsc(FmeaStructure::getId));
        List<FmeaRow> rows = rowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery()
                .eq(FmeaRow::getFmeaId, header.getId())
                .orderByAsc(FmeaRow::getSeq)
                .orderByAsc(FmeaRow::getId));
        List<FmeaRowLink> links = linkMapper.selectList(Wrappers.<FmeaRowLink>lambdaQuery()
                .eq(FmeaRowLink::getFmeaId, header.getId())
                .orderByAsc(FmeaRowLink::getSeq)
                .orderByAsc(FmeaRowLink::getId));
        return buildContext(header, structures, rows, links);
    }

    private Map<String, List<FmeaRow>> groupRows(List<FmeaRow> rows) {
        Map<String, List<FmeaRow>> groups = new LinkedHashMap<>();
        rows.stream()
                .filter(row -> StringUtils.hasText(row.getFmDesc()) && row.getStructureId() != null)
                .sorted(rowOrder())
                .forEach(row -> groups.computeIfAbsent(
                        groupKey(row.getStructureId(), row.getFmDesc()), key -> new ArrayList<>()).add(row));
        return groups;
    }

    private Comparator<FmeaRow> rowOrder() {
        return Comparator.comparing(FmeaRow::getSeq, Comparator.nullsLast(Integer::compareTo))
                .thenComparing(FmeaRow::getId, Comparator.nullsLast(Long::compareTo));
    }

    private String groupKey(Long structureId, String fmDesc) {
        return structureId + "|" + normalize(fmDesc);
    }

    private String normalize(String value) {
        return value == null ? "" : value.replaceAll("\\s+", "").toLowerCase();
    }

    private FmeaRow groupAnchor(Context context, Long structureId, String fmDesc) {
        if (structureId == null || !StringUtils.hasText(fmDesc)) {
            return null;
        }
        List<FmeaRow> group = context.fmGroups().get(groupKey(structureId, fmDesc));
        return group == null || group.isEmpty() ? null : group.get(0);
    }

    private FmeaRow resolveTargetAnchor(Context context, FmeaStructure structure,
                                        Long targetRowId, String targetDescription) {
        if (targetRowId != null) {
            FmeaRow row = context.rowById().get(targetRowId);
            if (row != null && Objects.equals(row.getStructureId(), structure.getId())) {
                return groupAnchor(context, structure.getId(), row.getFmDesc());
            }
        }
        if (StringUtils.hasText(targetDescription)) {
            return groupAnchor(context, structure.getId(), targetDescription);
        }
        List<FmeaRow> groups = context.rows().stream()
                .filter(row -> Objects.equals(row.getStructureId(), structure.getId()))
                .filter(row -> StringUtils.hasText(row.getFmDesc()))
                .sorted(rowOrder())
                .toList();
        return groups.isEmpty() ? null : groups.get(0);
    }

    private List<FmeaRowLinkView> resolveViews(Context context) {
        List<FmeaRowLinkView> views = new ArrayList<>();
        for (FmeaRowLink link : context.links()) {
            views.add(resolveView(context, link));
        }
        return views;
    }

    private FmeaRowLinkView resolveView(Context context, FmeaRowLink link) {
        FmeaRow sourceAnchor = findAnchor(context, link.getSourceStructureId(),
                link.getSourceRowId(), link.getSourceFmDesc());
        FmeaStructure sourceStructure = context.structureById().get(link.getSourceStructureId());
        String sourceFm = sourceAnchor != null ? sourceAnchor.getFmDesc() : link.getSourceFmDesc();

        FmeaStructure targetStructure = link.getTargetStructureId() == null ? null
                : context.structureById().get(link.getTargetStructureId());
        FmeaRow targetAnchor = null;
        String targetDesc = link.getTargetDesc();
        boolean resolved;
        CauseValues causeValues = null;
        EffectValues effectValues = null;

        if (TARGET_EXTERNAL_FE.equals(link.getTargetKind())) {
            resolved = StringUtils.hasText(link.getTargetDesc());
            effectValues = new EffectValues(link.getTargetDesc(), link.getTargetSeverity());
        } else {
            targetAnchor = findAnchor(context, link.getTargetStructureId(),
                    link.getTargetRowId(), link.getTargetDesc());
            resolved = sourceAnchor != null && targetAnchor != null;
            if (targetAnchor != null) {
                targetDesc = targetAnchor.getFmDesc();
                if (LINK_CAUSE.equals(link.getLinkType())) {
                    causeValues = causeValues(context, groupOf(context, targetAnchor),
                            new HashSet<>(), new HashSet<>());
                } else {
                    effectValues = effectValues(context, groupOf(context, targetAnchor),
                            new HashSet<>());
                }
            }
        }

        String targetStepName = null;
        if (targetStructure != null) {
            if ("工作要素".equals(targetStructure.getNodeType())) {
                FmeaStructure parent = targetStructure.getParentId() == null ? null
                        : context.structureById().get(targetStructure.getParentId());
                targetStepName = parent == null ? null : parent.getName();
            } else {
                targetStepName = targetStructure.getName();
            }
        }

        Integer refSeverity = effectValues == null ? null
                : effectValues.severity();
        if (refSeverity == null && sourceAnchor != null) {
            List<FmeaRow> sourceGroup = groupOf(context, sourceAnchor);
            refSeverity = sourceGroup.stream().map(FmeaRow::getSeverity)
                    .filter(Objects::nonNull).max(Integer::compareTo).orElse(null);
        }
        String ap = null;
        if (refSeverity != null && causeValues != null
                && causeValues.occurrence() != null && causeValues.detection() != null) {
            ap = apMatrixService.lookup(refSeverity, causeValues.occurrence(), causeValues.detection());
        } else if (refSeverity != null && effectValues != null && sourceAnchor != null) {
            List<FmeaRow> sourceGroup = groupOf(context, sourceAnchor);
            Integer o = sourceGroup.stream().map(FmeaRow::getOccurrence)
                    .filter(Objects::nonNull).max(Integer::compareTo).orElse(null);
            Integer d = sourceGroup.stream().map(FmeaRow::getDetection)
                    .filter(Objects::nonNull).max(Integer::compareTo).orElse(null);
            if (o != null && d != null) {
                ap = apMatrixService.lookup(refSeverity, o, d);
            }
        }

        return new FmeaRowLinkView(
                link.getId(),
                link.getLinkType(),
                sourceAnchor == null ? link.getSourceRowId() : sourceAnchor.getId(),
                link.getSourceStructureId(),
                sourceFm,
                sourceStructure == null ? null : sourceStructure.getName(),
                targetAnchor == null ? link.getTargetRowId() : targetAnchor.getId(),
                link.getTargetStructureId(),
                targetStructure == null ? null : targetStructure.getName(),
                targetStepName,
                link.getTargetKind(),
                targetDesc,
                targetStructure == null ? null : targetStructure.getWorkElementCategory(),
                effectValues == null ? null : effectValues.severity(),
                causeValues == null ? null : causeValues.occurrence(),
                causeValues == null ? null : causeValues.detection(),
                causeValues == null ? List.of() : causeValues.pcDescs(),
                causeValues == null ? List.of() : causeValues.dcDescs(),
                ap,
                resolved
        );
    }

    private FmeaRow findAnchor(Context context, Long structureId, Long rowId, String fmDesc) {
        if (rowId != null) {
            FmeaRow row = context.rowById().get(rowId);
            if (row != null && StringUtils.hasText(row.getFmDesc())) {
                return groupAnchor(context, row.getStructureId(), row.getFmDesc());
            }
        }
        return structureId == null || !StringUtils.hasText(fmDesc)
                ? null : groupAnchor(context, structureId, fmDesc);
    }

    private List<FmeaRow> groupOf(Context context, FmeaRow anchor) {
        List<FmeaRow> group = context.fmGroups().get(groupKey(anchor.getStructureId(), anchor.getFmDesc()));
        return group == null ? List.of(anchor) : group;
    }

    private CauseValues causeValues(Context context, List<FmeaRow> group,
                                    Set<Long> visitedLinks, Set<String> visitedGroups) {
        LinkedHashSet<String> pcDescs = new LinkedHashSet<>();
        LinkedHashSet<String> dcDescs = new LinkedHashSet<>();
        Integer occurrence = null;
        Integer detection = null;
        FmeaRow anchor = group.isEmpty() ? null : group.get(0);
        for (FmeaRow row : group) {
            if (StringUtils.hasText(row.getPcDesc())) {
                pcDescs.add(row.getPcDesc().trim());
            }
            if (StringUtils.hasText(row.getDcDesc())) {
                dcDescs.add(row.getDcDesc().trim());
            }
            occurrence = max(occurrence, row.getOccurrence());
            detection = max(detection, row.getDetection());
        }
        if (anchor != null) {
            String key = groupKey(anchor.getStructureId(), anchor.getFmDesc());
            if (visitedGroups.add(key)) {
                for (FmeaRowLink link : context.links()) {
                    if (!LINK_CAUSE.equals(link.getLinkType())
                            || !Objects.equals(link.getSourceRowId(), anchor.getId())
                            || !visitedLinks.add(link.getId())) {
                        continue;
                    }
                    FmeaRow target = findAnchor(context, link.getTargetStructureId(),
                            link.getTargetRowId(), link.getTargetDesc());
                    if (target == null) {
                        continue;
                    }
                    CauseValues nested = causeValues(context, groupOf(context, target),
                            visitedLinks, visitedGroups);
                    pcDescs.addAll(nested.pcDescs());
                    dcDescs.addAll(nested.dcDescs());
                    occurrence = max(occurrence, nested.occurrence());
                    detection = max(detection, nested.detection());
                }
            }
        }
        return new CauseValues(List.copyOf(pcDescs), List.copyOf(dcDescs), occurrence, detection);
    }

    private EffectValues effectValues(Context context, List<FmeaRow> group, Set<Long> visitedLinks) {
        String feDesc = null;
        Integer severity = null;
        FmeaRow anchor = group.isEmpty() ? null : group.get(0);
        for (FmeaRow row : group) {
            if (!StringUtils.hasText(feDesc) && StringUtils.hasText(row.getFeDesc())) {
                feDesc = row.getFeDesc().trim();
            }
            severity = max(severity, row.getSeverity());
        }
        if (anchor != null) {
            for (FmeaRowLink link : context.links()) {
                if (!LINK_EFFECT.equals(link.getLinkType())
                        || !Objects.equals(link.getSourceRowId(), anchor.getId())
                        || !visitedLinks.add(link.getId())) {
                    continue;
                }
                if (TARGET_EXTERNAL_FE.equals(link.getTargetKind())) {
                    if (!StringUtils.hasText(feDesc)) {
                        feDesc = link.getTargetDesc();
                    }
                    severity = max(severity, link.getTargetSeverity());
                    continue;
                }
                FmeaRow target = findAnchor(context, link.getTargetStructureId(),
                        link.getTargetRowId(), link.getTargetDesc());
                if (target == null) {
                    continue;
                }
                EffectValues nested = effectValues(context, groupOf(context, target), visitedLinks);
                if (!StringUtils.hasText(feDesc)) {
                    feDesc = nested.feDesc();
                }
                severity = max(severity, nested.severity());
            }
        }
        return new EffectValues(feDesc, severity);
    }

    private Integer max(Integer current, Integer value) {
        if (value == null) {
            return current;
        }
        return current == null ? value : Math.max(current, value);
    }

    /* ------------------------------------------------------------ 候选内部 */

    private List<FmeaReferenceCandidateView> elementCandidates(Context context,
                                                               FmeaStructure step,
                                                               Set<String> linked) {
        List<FmeaReferenceCandidateView> result = new ArrayList<>();
        context.structures().stream()
                .filter(node -> Objects.equals(node.getParentId(), step.getId()))
                .filter(node -> "工作要素".equals(node.getNodeType()))
                .sorted(Comparator.comparing(FmeaStructure::getSeq, Comparator.nullsLast(Integer::compareTo))
                        .thenComparing(FmeaStructure::getId))
                .forEach(element -> {
                    List<FmeaRow> elementRows = context.rows().stream()
                            .filter(row -> Objects.equals(row.getStructureId(), element.getId()))
                            .filter(row -> StringUtils.hasText(row.getFmDesc()))
                            .sorted(rowOrder())
                            .toList();
                    context.fmGroups().forEach((key, group) -> {
                        FmeaRow anchor = group.get(0);
                        if (!Objects.equals(anchor.getStructureId(), element.getId())) {
                            return;
                        }
                        CauseValues values = causeValues(context, group, new HashSet<>(), new HashSet<>());
                        result.add(new FmeaReferenceCandidateView(
                                SCOPE_SAME_STEP_ELEMENT,
                                TARGET_ELEMENT_FAILURE,
                                anchor.getId(),
                                element.getId(),
                                element.getName(),
                                step.getName(),
                                element.getWorkElementCategory(),
                                anchor.getFmDesc(),
                                null,
                                null,
                                values.occurrence(),
                                values.detection(),
                                values.pcDescs(),
                                values.dcDescs(),
                                linked.contains(linkKey(TARGET_ELEMENT_FAILURE, anchor.getId(), null))));
                    });
                });
        return result;
    }

    private List<FmeaReferenceCandidateView> stepCandidates(Context context, FmeaStructure step,
                                                            String scope, Set<String> linked) {
        List<FmeaReferenceCandidateView> result = new ArrayList<>();
        context.fmGroups().forEach((key, group) -> {
            FmeaRow anchor = group.get(0);
            if (!Objects.equals(anchor.getStructureId(), step.getId())) {
                return;
            }
            CauseValues cause = causeValues(context, group, new HashSet<>(), new HashSet<>());
            EffectValues effect = effectValues(context, group, new HashSet<>());
            result.add(new FmeaReferenceCandidateView(
                    scope,
                    TARGET_STEP_FAILURE,
                    anchor.getId(),
                    step.getId(),
                    step.getName(),
                    step.getName(),
                    null,
                    anchor.getFmDesc(),
                    effect.feDesc(),
                    effect.severity(),
                    cause.occurrence(),
                    cause.detection(),
                    cause.pcDescs(),
                    cause.dcDescs(),
                    linked.contains(linkKey(TARGET_STEP_FAILURE, anchor.getId(), null))));
        });
        return result;
    }

    private List<FmeaReferenceCandidateView> externalFeCandidates(Context context, Set<String> linked) {
        Map<String, EffectValues> byDesc = new LinkedHashMap<>();
        for (FmeaRow row : context.rows().stream().sorted(rowOrder()).toList()) {
            if (!StringUtils.hasText(row.getFeDesc())) {
                continue;
            }
            String desc = row.getFeDesc().trim();
            EffectValues previous = byDesc.get(normalize(desc));
            Integer severity = previous == null ? row.getSeverity() : max(previous.severity(), row.getSeverity());
            byDesc.put(normalize(desc), new EffectValues(desc, severity));
        }
        List<FmeaReferenceCandidateView> result = new ArrayList<>();
        byDesc.forEach((key, value) -> result.add(new FmeaReferenceCandidateView(
                SCOPE_EXTERNAL_FE,
                TARGET_EXTERNAL_FE,
                null,
                null,
                null,
                null,
                null,
                value.feDesc(),
                value.feDesc(),
                value.severity(),
                null,
                null,
                List.of(),
                List.of(),
                linked.contains(linkKey(TARGET_EXTERNAL_FE, null, value.feDesc())))));
        return result;
    }

    private Set<String> linkedKeys(Context context, Long sourceRowId) {
        Set<String> keys = new HashSet<>();
        context.links().stream()
                .filter(link -> Objects.equals(link.getSourceRowId(), sourceRowId))
                .forEach(link -> keys.add(linkKey(link.getTargetKind(), link.getTargetRowId(), link.getTargetDesc())));
        return keys;
    }

    private String linkKey(String kind, Long rowId, String description) {
        return kind + "|" + (rowId == null ? "" : rowId) + "|" + normalize(description);
    }

    /* ------------------------------------------------------------ 校验内部 */

    private void validateDirection(String linkType, String targetKind, FmeaStructure sourceStructure,
                                   FmeaStructure targetStructure, int sourceIndex,
                                   List<FmeaStructure> steps) {
        if (TARGET_ELEMENT_FAILURE.equals(targetKind)) {
            if (!LINK_CAUSE.equals(linkType)) {
                throw new BizException("要素失效只能作为失效原因引用");
            }
            if (!"工作要素".equals(targetStructure.getNodeType())
                    || !Objects.equals(targetStructure.getParentId(), sourceStructure.getId())) {
                throw new BizException("要素失效必须属于当前工序");
            }
            return;
        }
        if (!"过程步骤".equals(targetStructure.getNodeType())) {
            throw new BizException("工序失效引用必须指向过程步骤");
        }
        int targetIndex = indexOfStep(steps, targetStructure.getId());
        if (targetIndex < 0 || sourceIndex < 0) {
            throw new BizException("无法确定工序顺序，请先关联 PFD 工序");
        }
        if (LINK_CAUSE.equals(linkType) && targetIndex >= sourceIndex) {
            throw new BizException("失效原因只能引用上工序的失效模式");
        }
        if (LINK_EFFECT.equals(linkType) && targetIndex <= sourceIndex) {
            throw new BizException("失效后果只能引用后续工序的失效模式");
        }
    }

    private boolean duplicateExists(Context context, Long sourceRowId, String linkType,
                                    String targetKind, FmeaRow targetAnchor, String targetDesc) {
        return context.links().stream().anyMatch(link ->
                Objects.equals(link.getSourceRowId(), sourceRowId)
                        && linkType.equals(link.getLinkType())
                        && targetKind.equals(link.getTargetKind())
                        && (TARGET_EXTERNAL_FE.equals(targetKind)
                        ? normalize(targetDesc).equals(normalize(link.getTargetDesc()))
                        : Objects.equals(targetAnchor == null ? null : targetAnchor.getId(), link.getTargetRowId())));
    }

    private void validateSeverity(Integer value) {
        if (value != null && (value < 1 || value > 10)) {
            throw new BizException("严重度必须在 1-10");
        }
    }

    private int indexOfStep(List<FmeaStructure> steps, Long stepId) {
        if (stepId == null) {
            return -1;
        }
        for (int i = 0; i < steps.size(); i++) {
            if (Objects.equals(steps.get(i).getId(), stepId)) {
                return i;
            }
        }
        return -1;
    }

    private List<FmeaStructure> orderedSteps(Context context, Long parentId) {
        List<FmeaStructure> steps = context.structures().stream()
                .filter(node -> "过程步骤".equals(node.getNodeType()))
                .filter(node -> Objects.equals(node.getParentId(), parentId))
                .toList();
        Map<Long, BizProcessStep> pfd = new HashMap<>();
        List<Long> stepIds = steps.stream().map(FmeaStructure::getStepId)
                .filter(Objects::nonNull).distinct().toList();
        if (!stepIds.isEmpty()) {
            stepMapper.selectBatchIds(stepIds).forEach(item -> pfd.put(item.getId(), item));
        }
        return steps.stream()
                .sorted((left, right) -> compareStep(left, right, pfd))
                .toList();
    }

    private int compareStep(FmeaStructure left, FmeaStructure right, Map<Long, BizProcessStep> pfd) {
        BizProcessStep leftStep = left.getStepId() == null ? null : pfd.get(left.getStepId());
        BizProcessStep rightStep = right.getStepId() == null ? null : pfd.get(right.getStepId());
        if (leftStep != null && rightStep != null
                && StringUtils.hasText(leftStep.getStepNo()) && StringUtils.hasText(rightStep.getStepNo())) {
            int compared = leftStep.getStepNo().compareTo(rightStep.getStepNo());
            if (compared != 0) {
                return compared;
            }
        }
        int leftSeq = left.getSeq() == null ? 0 : left.getSeq();
        int rightSeq = right.getSeq() == null ? 0 : right.getSeq();
        if (leftSeq != rightSeq) {
            return Integer.compare(leftSeq, rightSeq);
        }
        return Long.compare(left.getId(), right.getId());
    }

    private int nextLinkSeq(Long fmeaId) {
        return linkMapper.selectList(Wrappers.<FmeaRowLink>lambdaQuery()
                        .eq(FmeaRowLink::getFmeaId, fmeaId))
                .stream().map(FmeaRowLink::getSeq).filter(Objects::nonNull)
                .max(Integer::compareTo).orElse(0) + 1;
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    /* ------------------------------------------------------------ 权限 */

    private String normalizeType(String type) {
        String normalized = type == null ? "" : type.trim().toUpperCase();
        if (!TYPES.contains(normalized)) {
            throw new BizException("FMEA 类型只能是 DFMEA / PFMEA");
        }
        return normalized;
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

    private FmeaHeader requireHeaderByIdForWrite(Long fmeaId) {
        FmeaHeader header = headerMapper.selectById(fmeaId);
        if (header == null) {
            throw new BizException(404, "FMEA 不存在");
        }
        projectAccessService.requireMember(header.getProjectId());
        projectLifecycleService.beginBusinessWrite(header.getProjectId());
        header = headerMapper.selectById(fmeaId);
        if (header == null) {
            throw new BizException(404, "FMEA 不存在");
        }
        if ("已发布".equals(header.getStatus())) {
            throw new BizException(409, "FMEA 已发布，请先撤回发布再修改");
        }
        return header;
    }

    private void markDownstreamStale(FmeaHeader header, String what) {
        if (header == null) {
            return;
        }
        staleSourceService.markControlPlans(header.getProjectId(),
                "PFMEA " + what + "后发生变化，请复核控制计划依据");
    }
}
