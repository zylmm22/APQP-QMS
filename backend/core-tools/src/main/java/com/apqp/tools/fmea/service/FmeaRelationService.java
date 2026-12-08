package com.apqp.tools.fmea.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.fmea.dto.FmeaRelationLinkRequest;
import com.apqp.tools.fmea.dto.FmeaRelationLinkView;
import com.apqp.tools.fmea.entity.FmeaHeader;
import com.apqp.tools.fmea.entity.FmeaRelationLink;
import com.apqp.tools.fmea.entity.FmeaRow;
import com.apqp.tools.fmea.entity.FmeaStructure;
import com.apqp.tools.fmea.mapper.FmeaHeaderMapper;
import com.apqp.tools.fmea.mapper.FmeaRelationLinkMapper;
import com.apqp.tools.fmea.mapper.FmeaRowMapper;
import com.apqp.tools.fmea.mapper.FmeaStructureMapper;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.project.service.ProjectLifecycleService;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 关系树显式关联：功能网与失效网的存取。
 *
 * <p>关系表只保存身份，功能 / 失效文本在读取时从结构树和分析行实时解析，
 * 因此改一次功能或失效描述，关系树与两张网络图会同步更新。</p>
 */
@Service
@RequiredArgsConstructor
public class FmeaRelationService {

    public static final String KIND_FUNCTION = "FUNCTION";
    public static final String KIND_FAILURE = "FAILURE";

    public static final String TYPE_STRUCTURE = "STRUCTURE";
    public static final String TYPE_ROW = "ROW";

    public static final String DIRECTION_UP = "UP";
    public static final String DIRECTION_DOWN = "DOWN";

    private static final Set<String> KINDS = Set.of(KIND_FUNCTION, KIND_FAILURE);
    private static final Set<String> DIRECTIONS = Set.of(DIRECTION_UP, DIRECTION_DOWN);
    private static final Set<String> TYPES = Set.of("DFMEA", "PFMEA");

    private final FmeaRelationLinkMapper linkMapper;
    private final FmeaHeaderMapper headerMapper;
    private final FmeaStructureMapper structureMapper;
    private final FmeaRowMapper rowMapper;
    private final ProjectAccessService projectAccessService;
    private final ProjectLifecycleService projectLifecycleService;

    /* ------------------------------------------------------------ 读模型 */

    public List<FmeaRelationLinkView> resolveCanvas(Long fmeaId) {
        return linkMapper.selectList(Wrappers.<FmeaRelationLink>lambdaQuery()
                        .eq(FmeaRelationLink::getFmeaId, fmeaId)
                        .orderByAsc(FmeaRelationLink::getSeq)
                        .orderByAsc(FmeaRelationLink::getId))
                .stream()
                .map(FmeaRelationLinkView::of)
                .toList();
    }

    public List<FmeaRelationLinkView> list(Long projectId, String type) {
        FmeaHeader header = requireHeader(projectId, normalizeType(type));
        return resolveCanvas(header.getId());
    }

    /* ------------------------------------------------------------ 写模型 */

    @Transactional
    public FmeaRelationLinkView create(Long projectId, String type, FmeaRelationLinkRequest request) {
        FmeaHeader header = requireHeaderForWrite(projectId, normalizeType(type));
        if (request == null || request.sourceId() == null || request.targetId() == null) {
            throw new BizException("关联的源对象和目标对象不能为空");
        }
        String kind = normalizeKind(request.linkKind());
        String direction = normalizeDirection(request.direction());
        if (Objects.equals(request.sourceId(), request.targetId())) {
            throw new BizException("不能把对象关联到自身");
        }
        String entityType = KIND_FUNCTION.equals(kind) ? TYPE_STRUCTURE : TYPE_ROW;
        requireEntity(header.getId(), entityType, request.sourceId(), kind);
        requireEntity(header.getId(), entityType, request.targetId(), kind);

        // 同一对对象只保留一条关系；从另一侧重复勾选时直接返回已有记录。
        FmeaRelationLink existing = linkMapper.selectList(Wrappers.<FmeaRelationLink>lambdaQuery()
                        .eq(FmeaRelationLink::getFmeaId, header.getId())
                        .eq(FmeaRelationLink::getLinkKind, kind)
                        .and(w -> w
                                .eq(FmeaRelationLink::getSourceId, request.sourceId())
                                .eq(FmeaRelationLink::getTargetId, request.targetId())
                                .or()
                                .eq(FmeaRelationLink::getSourceId, request.targetId())
                                .eq(FmeaRelationLink::getTargetId, request.sourceId())))
                .stream()
                .findFirst()
                .orElse(null);
        if (existing != null) {
            return FmeaRelationLinkView.of(existing);
        }

        FmeaRelationLink link = new FmeaRelationLink();
        link.setFmeaId(header.getId());
        link.setLinkKind(kind);
        link.setSourceType(entityType);
        link.setSourceId(request.sourceId());
        link.setTargetType(entityType);
        link.setTargetId(request.targetId());
        link.setDirection(direction);
        link.setSeq(nextSeq(header.getId()));
        linkMapper.insert(link);
        return FmeaRelationLinkView.of(link);
    }

    @Transactional
    public void delete(Long id) {
        FmeaRelationLink link = linkMapper.selectById(id);
        if (link == null) {
            return;
        }
        requireHeaderByIdForWrite(link.getFmeaId());
        linkMapper.deleteById(id);
    }

    /* ------------------------------------------------------------ 级联清理 */

    public void deleteForRows(Collection<Long> rowIds) {
        if (rowIds == null || rowIds.isEmpty()) {
            return;
        }
        linkMapper.delete(Wrappers.<FmeaRelationLink>lambdaQuery()
                .and(w -> w
                        .eq(FmeaRelationLink::getSourceType, TYPE_ROW)
                        .in(FmeaRelationLink::getSourceId, rowIds)
                        .or()
                        .eq(FmeaRelationLink::getTargetType, TYPE_ROW)
                        .in(FmeaRelationLink::getTargetId, rowIds)));
    }

    public void deleteForStructures(Collection<Long> structureIds) {
        if (structureIds == null || structureIds.isEmpty()) {
            return;
        }
        linkMapper.delete(Wrappers.<FmeaRelationLink>lambdaQuery()
                .and(w -> w
                        .eq(FmeaRelationLink::getSourceType, TYPE_STRUCTURE)
                        .in(FmeaRelationLink::getSourceId, structureIds)
                        .or()
                        .eq(FmeaRelationLink::getTargetType, TYPE_STRUCTURE)
                        .in(FmeaRelationLink::getTargetId, structureIds)));
    }

    /* ------------------------------------------------------------ 校验 */

    private void requireEntity(Long fmeaId, String entityType, Long id, String kind) {
        if (TYPE_STRUCTURE.equals(entityType)) {
            FmeaStructure structure = structureMapper.selectById(id);
            if (structure == null || !fmeaId.equals(structure.getFmeaId())) {
                throw new BizException(404, "结构节点不存在或不属于当前 FMEA");
            }
            if (KIND_FUNCTION.equals(kind) && !StringUtils.hasText(structure.getFunctionDesc())) {
                throw new BizException("结构节点尚未填写功能，无法建立功能关联");
            }
            return;
        }
        FmeaRow row = rowMapper.selectById(id);
        if (row == null || !fmeaId.equals(row.getFmeaId())) {
            throw new BizException(404, "分析行不存在或不属于当前 FMEA");
        }
    }

    private String normalizeKind(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase();
        if (!KINDS.contains(normalized)) {
            throw new BizException("关联类型只能是 FUNCTION / FAILURE");
        }
        return normalized;
    }

    private String normalizeDirection(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase();
        if (!DIRECTIONS.contains(normalized)) {
            throw new BizException("关联方向只能是 UP / DOWN");
        }
        return normalized;
    }

    private String normalizeType(String type) {
        String normalized = type == null ? "" : type.trim().toUpperCase();
        if (!TYPES.contains(normalized)) {
            throw new BizException("FMEA 类型只能是 DFMEA / PFMEA");
        }
        return normalized;
    }

    private int nextSeq(Long fmeaId) {
        return linkMapper.selectList(Wrappers.<FmeaRelationLink>lambdaQuery()
                        .eq(FmeaRelationLink::getFmeaId, fmeaId))
                .stream()
                .map(FmeaRelationLink::getSeq)
                .filter(Objects::nonNull)
                .max(Integer::compareTo)
                .orElse(0) + 1;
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
}
