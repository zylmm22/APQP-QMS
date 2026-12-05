package com.apqp.tools.msa.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 公司级量具设备台账。
 *
 * <p>项目里的 MSA 计划从这里拉取量具，量具的范围、分辨力、校准状态只维护一份，
 * 避免每个项目各录一遍导致同一台量具在不同项目里参数不一致。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("msa_gauge")
public class MsaGauge extends BaseEntity {

    private String code;

    private String name;

    /** 长度 / 质量 / 电学 / 力学 / 环境 / 光学。 */
    private String gaugeType;

    private BigDecimal rangeMin;

    private BigDecimal rangeMax;

    /** 量程单位（下限/上限共用），如 mm / g / Ω / N / ℃。 */
    private String unit;

    private String resolution;

    private String accuracy;

    private Long deptId;

    private String owner;

    /** 在用 / 停用 / 报废。 */
    private String status;

    private LocalDate calibratedAt;

    private LocalDate nextCalibrate;

    private String remark;
}
