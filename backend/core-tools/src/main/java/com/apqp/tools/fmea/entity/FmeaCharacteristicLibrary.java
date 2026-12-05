package com.apqp.tools.fmea.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 可复用的特性库条目。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("fmea_characteristic_library")
public class FmeaCharacteristicLibrary extends BaseEntity {
    private String scopeType;
    private String code;
    private String description;
    private String category;
    private String technicalRequirement;
    private String specialSymbol;
    private Long sourceProjectId;
    private String createdBy;
    private Integer enabled;
}
