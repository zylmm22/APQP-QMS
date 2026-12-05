package com.apqp.tools.fmea.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 结构/功能节点下的特性或技术要求。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("fmea_characteristic")
public class FmeaCharacteristic extends BaseEntity {
    private Long fmeaId;
    private Long structureId;
    private Long libraryId;
    private String code;
    private String description;
    private String category;
    private String technicalRequirement;
    private String specialSymbol;
    private Integer seq;
}
