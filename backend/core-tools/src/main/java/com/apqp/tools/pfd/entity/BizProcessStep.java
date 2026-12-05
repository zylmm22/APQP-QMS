package com.apqp.tools.pfd.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 工序（PFD 节点）。
 *
 * <p>stepType：加工 / 检验 / 搬运 / 暂存。id 将在 Phase 4 被 PFMEA 行与控制计划行引用。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("biz_process_step")
public class BizProcessStep extends BaseEntity {

    private Long flowId;

    private Long parentStepId;

    private String stepNo;

    private String name;

    private String stepType;

    private Integer seq;

    /** 该工序投入的原材料。 */
    private String materialName;

    /** 生产设备。 */
    private String equipment;

    /** 检验/测量设备。 */
    private String measurementEquipment;

    private String fixture;

    private String inputDesc;

    private String outputDesc;

    /** 该工序形成的产品特性。 */
    private String productChar;

    /** 控制过程变异所需的过程特性。 */
    private String processChar;

    /** CC / SC / Z 等客户或企业内部特殊特性符号。 */
    private String specialSymbol;

    /** 关键/特殊特性摘要，后续与 FMEA、CP 的特性字段对齐。 */
    private String keyChar;

    private String controlMethod;

    private Integer posX;

    private Integer posY;

    private String status;

    private String remark;
}
