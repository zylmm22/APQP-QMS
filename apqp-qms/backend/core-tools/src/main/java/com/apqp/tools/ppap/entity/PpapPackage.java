package com.apqp.tools.ppap.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ppap_package")
public class PpapPackage extends BaseEntity {

    private Long projectId;

    private Integer level;

    private Integer fileCount;

    private String manifest;

    private String pkgHash;

    private String zipName;

    private String createdBy;
}
