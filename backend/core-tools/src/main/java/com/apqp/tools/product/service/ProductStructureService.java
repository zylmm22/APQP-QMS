package com.apqp.tools.product.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.project.service.ProjectLifecycleService;
import com.apqp.tools.product.dto.ProductNodeSaveRequest;
import com.apqp.tools.product.dto.ProductNodeView;
import com.apqp.tools.product.dto.ProductStructureBulkRequest;
import com.apqp.tools.product.entity.BizProductNode;
import com.apqp.tools.product.entity.BizProductStructureImage;
import com.apqp.tools.product.mapper.BizProductNodeMapper;
import com.apqp.tools.product.mapper.BizProductStructureImageMapper;
import com.apqp.tools.fmea.entity.FmeaStructure;
import com.apqp.tools.fmea.mapper.FmeaStructureMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ProductStructureService {

    public static final Set<String> NODE_TYPES = Set.of("系统", "子系统", "零件", "特性");
    private static final List<String> IMAGE_PREFIXES = List.of(
            "data:image/png", "data:image/jpeg", "data:image/jpg", "data:image/webp");

    private final BizProductNodeMapper nodeMapper;
    private final BizProductStructureImageMapper imageMapper;
    private final FmeaStructureMapper fmeaStructureMapper;
    private final ProjectLifecycleService projectLifecycleService;
    private final ProjectAccessService projectAccessService;

    public BizProductStructureImage image(Long projectId) {
        projectAccessService.requireMember(projectId);
        return imageMapper.selectOne(Wrappers.<BizProductStructureImage>lambdaQuery()
                .eq(BizProductStructureImage::getProjectId, projectId)
                .last("LIMIT 1"));
    }

    @Transactional
    public void saveImage(Long projectId, String imageData, Integer width, Integer height) {
        projectAccessService.requireWritableMember(projectId);
        String normalized = imageData == null ? "" : imageData.toLowerCase(java.util.Locale.ROOT);
        if (IMAGE_PREFIXES.stream().noneMatch(normalized::startsWith)) {
            throw new BizException("产品结构图只支持 PNG / JPEG / WebP");
        }
        if (imageData.length() > 8_000_000) {
            throw new BizException("图片过大（上限约 6MB），请先压缩截图");
        }
        projectLifecycleService.beginBusinessWrite(projectId);
        BizProductStructureImage image = image(projectId);
        if (image == null) {
            image = new BizProductStructureImage();
            image.setProjectId(projectId);
        }
        image.setImageData(imageData);
        image.setImageWidth(width);
        image.setImageHeight(height);
        if (image.getId() == null) {
            imageMapper.insert(image);
        } else {
            imageMapper.updateById(image);
        }
    }

    @Transactional
    public void clearImage(Long projectId) {
        projectAccessService.requireWritableMember(projectId);
        projectLifecycleService.beginBusinessWrite(projectId);
        imageMapper.deleteByProjectId(projectId);
    }

    /** 返回整棵产品结构树（系统 → 子系统 → 零件 / 特性）。 */
    public List<ProductNodeView> tree(Long projectId) {
        if (projectId == null) {
            throw new BizException("请先选择项目");
        }
        projectAccessService.requireMember(projectId);
        List<BizProductNode> nodes = nodeMapper.selectList(Wrappers.<BizProductNode>lambdaQuery()
                .eq(BizProductNode::getProjectId, projectId)
                .orderByAsc(BizProductNode::getSeq)
                .orderByAsc(BizProductNode::getId));

        Map<Long, ProductNodeView> index = new LinkedHashMap<>();
        nodes.forEach(node -> index.put(node.getId(), ProductNodeView.of(node)));

        List<ProductNodeView> roots = new ArrayList<>();
        for (BizProductNode node : nodes) {
            ProductNodeView view = index.get(node.getId());
            ProductNodeView parent = node.getParentId() == null ? null : index.get(node.getParentId());
            if (parent == null) {
                roots.add(view);
            } else {
                parent.getChildren().add(view);
            }
        }
        return roots;
    }

    public BizProductNode get(Long id) {
        BizProductNode node = nodeMapper.selectById(id);
        if (node == null) {
            throw new BizException(404, "结构节点不存在");
        }
        projectAccessService.requireMember(node.getProjectId());
        return node;
    }

    @Transactional
    public Long create(ProductNodeSaveRequest request) {
        projectLifecycleService.beginBusinessWrite(request.projectId());
        BizProductNode node = new BizProductNode();
        node.setProjectId(request.projectId());
        apply(node, request);
        validateParent(node, null);
        node.setSeq(request.seq() == null ? nextSeq(request.projectId(), request.parentId()) : request.seq());
        nodeMapper.insert(node);
        return node.getId();
    }

    /**
     * AI 识别确认后一次建完整棵树。只允许空树导入，避免重复识别把同一个产品拼成多套根节点。
     */
    @Transactional
    public Map<String, Object> createBulk(ProductStructureBulkRequest request, boolean replaceExisting) {
        List<ProductStructureBulkRequest.Node> nodes = request.nodes();
        Long projectId = request.projectId();
        projectAccessService.requireWritableMember(projectId);
        List<BizProductNode> existing = nodeMapper.selectList(Wrappers.<BizProductNode>lambdaQuery()
                .eq(BizProductNode::getProjectId, projectId));
        if (!existing.isEmpty()) {
            if (!replaceExisting) {
                throw new BizException("产品结构树已有节点；请确认替换后再导入 AI 结果");
            }
            List<Long> sourceIds = existing.stream().map(BizProductNode::getId).toList();
            Long referenced = fmeaStructureMapper.selectCount(Wrappers.<FmeaStructure>lambdaQuery()
                    .in(FmeaStructure::getProductNodeId, sourceIds));
            if (referenced != null && referenced > 0) {
                throw new BizException("现有产品结构已被 DFMEA 引用，不能直接替换；请先处理 DFMEA 引用");
            }
            nodeMapper.delete(Wrappers.<BizProductNode>lambdaQuery()
                    .eq(BizProductNode::getProjectId, projectId));
        }
        projectLifecycleService.beginBusinessWrite(projectId);
        List<String> messages = new ArrayList<>();
        Long[] ids = new Long[nodes.size()];
        int created = 0;
        int roots = 0;
        for (int round = 0; round < nodes.size() + 1; round++) {
            boolean progressed = false;
            for (int index = 0; index < nodes.size(); index++) {
                if (ids[index] != null) continue;
                ProductStructureBulkRequest.Node node = nodes.get(index);
                String name = node.name() == null ? "" : node.name().trim();
                if (name.isBlank()) continue;
                Integer parentIndex = node.parentIndex();
                if (parentIndex != null) {
                    if (parentIndex < 0 || parentIndex >= nodes.size() || parentIndex == index) {
                        messages.add("「" + name + "」的上级下标无效，已跳过");
                        ids[index] = -1L;
                        continue;
                    }
                    if (ids[parentIndex] == null) continue;
                    if (ids[parentIndex] == -1L) {
                        messages.add("「" + name + "」的上级无效，已跳过");
                        ids[index] = -1L;
                        continue;
                    }
                }
                String nodeType = node.nodeType() == null ? "" : node.nodeType().trim();
                if (!NODE_TYPES.contains(nodeType)) nodeType = parentIndex == null ? "系统" : "零件";
                if (parentIndex == null && !"系统".equals(nodeType)) {
                    nodeType = "系统";
                    messages.add("根节点「" + name + "」已修正为「系统」");
                }
                if (parentIndex == null) roots++;
                if (parentIndex != null && "系统".equals(nodeType)) {
                    nodeType = "子系统";
                    messages.add("「" + name + "」不是根节点，已修正为「子系统」");
                }
                BizProductNode entity = new BizProductNode();
                entity.setProjectId(projectId);
                entity.setParentId(parentIndex == null ? null : ids[parentIndex]);
                entity.setNodeType(nodeType);
                entity.setName(name);
                entity.setCode(node.code());
                entity.setSpec(node.spec());
                entity.setMaterial(node.material());
                entity.setQty(node.qty());
                entity.setIsSpecial(node.isSpecial() == null ? 0 : node.isSpecial());
                entity.setSpecialSymbol(node.specialSymbol());
                entity.setRemark(node.remark());
                entity.setSeq(nextSeq(projectId, entity.getParentId()));
                nodeMapper.insert(entity);
                ids[index] = entity.getId();
                created++;
                progressed = true;
            }
            if (!progressed) break;
        }
        if (roots != 1) {
            throw new BizException("产品结构树必须且只能有一个根节点");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("created", created);
        result.put("skipped", (int) java.util.Arrays.stream(ids)
                .filter(id -> id == null || id == -1L).count());
        result.put("messages", messages);
        return result;
    }

    @Transactional
    public void update(Long id, ProductNodeSaveRequest request) {
        BizProductNode node = requireNodeForWrite(id);
        Long previousParent = node.getParentId();
        apply(node, request);
        validateParent(node, id);
        if (!java.util.Objects.equals(previousParent, node.getParentId())) {
            node.setSeq(nextSeq(node.getProjectId(), node.getParentId()));
        }
        // 显式 set：清空规格/材料/备注、把节点改回根节点都要真正落库
        nodeMapper.update(null, Wrappers.<BizProductNode>lambdaUpdate()
                .eq(BizProductNode::getId, node.getId())
                .set(BizProductNode::getParentId, node.getParentId())
                .set(BizProductNode::getNodeType, node.getNodeType())
                .set(BizProductNode::getCode, node.getCode())
                .set(BizProductNode::getName, node.getName())
                .set(BizProductNode::getSpec, node.getSpec())
                .set(BizProductNode::getMaterial, node.getMaterial())
                .set(BizProductNode::getQty, node.getQty())
                .set(BizProductNode::getIsSpecial, node.getIsSpecial())
                .set(BizProductNode::getSpecialSymbol, node.getSpecialSymbol())
                .set(BizProductNode::getRemark, node.getRemark())
                .set(BizProductNode::getSeq, node.getSeq()));
    }

    @Transactional
    public void delete(Long id) {
        BizProductNode node = requireNodeForWrite(id);
        Long children = nodeMapper.selectCount(Wrappers.<BizProductNode>lambdaQuery()
                .eq(BizProductNode::getParentId, id));
        if (children != null && children > 0) {
            throw new BizException("该节点下仍有 " + children + " 个子节点，请先删除子节点");
        }
        nodeMapper.deleteById(id);
    }

    private BizProductNode requireNodeForWrite(Long id) {
        BizProductNode node = get(id);
        projectLifecycleService.beginBusinessWrite(node.getProjectId());
        return get(id);
    }

    private void apply(BizProductNode node, ProductNodeSaveRequest request) {
        String type = request.nodeType().trim();
        if (!NODE_TYPES.contains(type)) {
            throw new BizException("节点类型只能是 系统 / 子系统 / 零件 / 特性");
        }
        node.setNodeType(type);
        node.setParentId(request.parentId());
        node.setCode(request.code());
        node.setName(request.name().trim());
        node.setSpec(request.spec());
        node.setMaterial(request.material());
        node.setQty(request.qty());
        node.setIsSpecial(request.isSpecial() == null ? 0 : request.isSpecial());
        node.setSpecialSymbol(request.specialSymbol());
        node.setRemark(request.remark());
        if (request.seq() != null) {
            node.setSeq(request.seq());
        }
    }

    /** 根节点必须是「系统」；父节点必须同项目；不能挂到自己的子孙下。 */
    private void validateParent(BizProductNode node, Long selfId) {
        if (node.getParentId() == null) {
            if (!"系统".equals(node.getNodeType())) {
                throw new BizException("根节点只能是「系统」，其余节点请选择上级节点");
            }
            return;
        }
        if ("系统".equals(node.getNodeType())) {
            throw new BizException("「系统」只能作为根节点");
        }
        BizProductNode parent = get(node.getParentId());
        if (!parent.getProjectId().equals(node.getProjectId())) {
            throw new BizException("上级节点属于其他项目");
        }
        // 从父节点本身开始回溯：先比直接父节点，才能拦住「把自己设成上级」。
        // 若从 parent.getParentId() 开始，parent == self 的情况会漏掉，
        // 节点随后从树里消失且因「有 1 个子节点（自己）」无法删除。
        Long cursor = parent.getId();
        while (cursor != null) {
            if (cursor.equals(selfId)) {
                throw new BizException("不能将节点移动到自己的下级节点中");
            }
            BizProductNode ancestor = nodeMapper.selectById(cursor);
            if (ancestor == null) {
                break;
            }
            cursor = ancestor.getParentId();
        }
    }

    private Integer nextSeq(Long projectId, Long parentId) {
        return nodeMapper.selectList(Wrappers.<BizProductNode>lambdaQuery()
                        .eq(BizProductNode::getProjectId, projectId)
                        .eq(parentId != null, BizProductNode::getParentId, parentId)
                        .isNull(parentId == null, BizProductNode::getParentId))
                .stream()
                .map(BizProductNode::getSeq)
                .filter(seq -> seq != null)
                .max(Integer::compareTo)
                .orElse(0) + 1;
    }
}
