package com.apqp.tools.ppap.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ppap_element")
public class PpapElement extends BaseEntity {

    private Long projectId;

    private Integer elementNo;

    private String name;

    private Integer isRequired;

    /** 提交等级 ≥ minLevel 时该要素必交 */
    private Integer minLevel;

    private String status;

    private String evidence;

    private String note;
}
