package com.apqp.tools.fmea.dto;

import com.apqp.tools.fmea.entity.FmeaStructure;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class StructureNodeView {

    private Long id;
    private Long parentId;
    private String nodeType;
    private String name;
    private String functionDesc;
    private String functionCategory;
    /** 功能要求 */
    private String requirement;
    /** 工作要素分类 */
    private String workElementCategory;
    /** PFMEA 从 PFD 映射来的来源工序 */
    private Long stepId;
    /** PFMEA 映射来源流程图 */
    private Long sourcePfdId;
    /** PFMEA 映射来源 PFD 工序节点 */
    private Long sourcePfdNodeId;
    /** DFMEA 从产品结构树引用的来源节点 */
    private Long productNodeId;
    /** 结构图描点位置 */
    private Double posX;
    private Double posY;
    private Integer seq;
    private List<CharacteristicView> characteristics = new ArrayList<>();
    private List<StructureNodeView> children = new ArrayList<>();

    public static StructureNodeView of(FmeaStructure structure) {
        StructureNodeView view = new StructureNodeView();
        view.id = structure.getId();
        view.parentId = structure.getParentId();
        view.nodeType = structure.getNodeType();
        view.name = structure.getName();
        view.functionDesc = structure.getFunctionDesc();
        view.functionCategory = structure.getFunctionCategory();
        view.requirement = structure.getRequirement();
        view.workElementCategory = structure.getWorkElementCategory();
        view.stepId = structure.getStepId();
        view.sourcePfdId = structure.getSourcePfdId();
        view.sourcePfdNodeId = structure.getSourcePfdNodeId();
        view.productNodeId = structure.getProductNodeId();
        view.posX = structure.getPosX();
        view.posY = structure.getPosY();
        view.seq = structure.getSeq();
        return view;
    }
}
