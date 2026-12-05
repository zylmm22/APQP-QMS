package com.apqp.tools.fmea.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** FMEA 结构树节点（七步法第 1-2 步：结构分析与功能分析）。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("fmea_structure")
public class FmeaStructure extends BaseEntity {

    private Long fmeaId;

    private Long parentId;

    /** 过程项 / 过程步骤 / 工作要素（PFMEA）；系统 / 子系统 / 零件（DFMEA） */
    private String nodeType;

    private String name;

    private String functionDesc;

    /** 功能分类（如 主要功能 / 辅助功能）。 */
    private String functionCategory;

    /** 功能要求（手册里功能与要求分两列） */
    private String requirement;

    /** 工作要素分类（4M：人 / 机 / 料 / 法 / 环）。 */
    private String workElementCategory;

    /** PFMEA 从 PFD 映射时的来源工序；手工建的节点为空 */
    private Long stepId;

    /** PFMEA 映射来源的流程图；用于识别跨版本同步，避免不同 PFD 累积拼接 */
    private Long sourcePfdId;

    /** PFMEA 映射来源的 PFD 工序节点 */
    private Long sourcePfdNodeId;

    /** DFMEA 从产品结构树引用时的来源节点；手工建的节点为空 */
    private Long productNodeId;

    /** 结构图上的描点位置（百分比 0–100），为空表示不在结构图上显示 */
    private Double posX;

    private Double posY;

    private Integer seq;
}
