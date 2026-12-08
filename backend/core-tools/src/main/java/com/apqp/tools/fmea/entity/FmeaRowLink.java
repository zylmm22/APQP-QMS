package com.apqp.tools.fmea.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * PFMEA 失效网引用：FM → FC（本工序要素失效 / 上工序 FM）或 FM → FE（后续工序 / 外部 FE）。
 *
 * <p>引用只保存身份和文本快照，PC/DC/O/D/S 在读取时从源分组实时解析，
 * 避免同一份措施在多个 FM 下各存一份、修改后不同步。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("fmea_row_link")
public class FmeaRowLink extends BaseEntity {

    private Long fmeaId;

    /** CAUSE / EFFECT */
    private String linkType;

    /** FM 所属结构（过程项 / 过程步骤） */
    private Long sourceStructureId;

    /** FM 分组锚点行 */
    private Long sourceRowId;

    /** FM 文本快照，锚点行失效时兜底 */
    private String sourceFmDesc;

    /** ELEMENT_FAILURE / STEP_FAILURE / EXTERNAL_FE */
    private String targetKind;

    /** 目标要素或工序；EXTERNAL_FE 为空 */
    private Long targetStructureId;

    /** 目标分组锚点行；EXTERNAL_FE 为空 */
    private Long targetRowId;

    /** 目标失效文本 / 外部 FE 文本 */
    private String targetDesc;

    /** 仅 EXTERNAL_FE 使用 */
    private Integer targetSeverity;

    private Integer seq;
}
