package com.apqp.tools.cp.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 控制计划行。
 *
 * <p>抽样必须结构化：样本容量 + 频次数值 + 频次单位 + 频次触发条件，避免「按需要」这类无法稽核的写法。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("cp_row")
public class CpRow extends BaseEntity {

    private Long cpId;

    private Integer seq;

    private Long stepId;

    private String stepNo;

    private String stepName;

    private String processChar;

    private String specialSymbol;

    private String productChar;

    private String specTol;

    private String controlMethod;

    private String sampleSize;

    private Integer freqValue;

    private String freqUnit;

    private String freqTrigger;

    private String controlMethodType;

    private String reactionPlan;

    private Long fmeaRowId;

    /** 1 表示该行被人工改过，自动映射时不再覆盖 */
    private Integer manualOverride;

    /** 1 表示该特性应用统计过程控制；只有开启的行才会同步进 SPC 监控项 */
    private Integer spcApplied;

    /** 控制图类型：XBAR-R / XBAR-S / X-MR / P / NP / C / U */
    private String spcChartType;

    /** SPC 补充说明（抽样要求、判定规则等） */
    private String spcNote;

    /** 数值目标值（标称值），同步到 SPC 监控项的 target */
    private BigDecimal spcTarget;

    /** 数值规格下限，同步到 SPC 监控项的 LSL */
    private BigDecimal spcLsl;

    /** 数值规格上限，同步到 SPC 监控项的 USL */
    private BigDecimal spcUsl;
}
