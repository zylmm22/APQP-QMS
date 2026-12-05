package com.apqp.tools.spc.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("spc_measurement")
public class SpcMeasurement extends BaseEntity {

    private Long projectId;

    private Long cpRowId;

    private String code;

    private String name;

    /** XBAR-R / XBAR-S */
    private String chartType;

    private String unit;

    private BigDecimal target;

    private BigDecimal lsl;

    private BigDecimal usl;

    private Integer subgroupSize;

    private BigDecimal cpkTarget;

    /** 1 表示使用分选前数据（Cpk 计算的正确口径） */
    private Integer beforeSort;

    /** 计数型目标不合格率（P / NP 图用，0.005 = 0.5%）。 */
    private BigDecimal attributeTarget;

    /** 设备分辨率（如 0.01），用于推导默认显示位数与模拟数据取整。 */
    private BigDecimal resolution;

    /** 人工指定的显示位数；为空时按分辨率 / 数据本身推导。 */
    private Integer decimalPlaces;

    /**
     * 判异规则掩码：bit0 = 规则 1 … bit7 = 规则 8；255 为八条全开。
     * 关闭某条规则后，该监控项的判异、标红与导出报告都不再计入它。
     */
    private Integer ruleMask;

    /**
     * 来源控制计划在其批准后被改动过时写入的原因。为 null 表示来源未变更。
     *
     * @see com.apqp.tools.cp.entity.ControlPlan#getStaleReason()
     */
    private String staleReason;
}
