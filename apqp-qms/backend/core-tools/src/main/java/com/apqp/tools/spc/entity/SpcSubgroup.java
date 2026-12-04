package com.apqp.tools.spc.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("spc_subgroup")
public class SpcSubgroup extends BaseEntity {

    private Long measurementId;

    private Integer seq;

    private String batchNo;

    private LocalDateTime sampledAt;

    /** JSON 数组，如 [10.02,10.05,...] */
    private String valuesJson;

    private BigDecimal meanValue;

    private BigDecimal rangeValue;

    private BigDecimal stdValue;
}
