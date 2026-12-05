package com.apqp.tools.product.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 项目级产品结构图；AI 识别与人工维护产品结构树共用这一份源图。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("biz_product_structure_image")
public class BizProductStructureImage extends BaseEntity {

    private Long projectId;

    private String imageData;

    private Integer imageWidth;

    private Integer imageHeight;
}
