package com.apqp.tools.basedata.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 公司级主数据、知识库、字典和标签的统一存储。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("fmea_base_data_item")
public class BaseDataItem extends BaseEntity {
    private String dataType;
    private Long parentId;
    private String code;
    private String name;
    private String description;
    private String category;
    private String subCategory;
    private String tags;
    private String color;
    private Integer sortOrder;
    private Integer systemLocked;
    private String createdBy;
    private Integer enabled;
}
