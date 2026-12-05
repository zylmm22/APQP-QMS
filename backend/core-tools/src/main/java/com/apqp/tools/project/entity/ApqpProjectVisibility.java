package com.apqp.tools.project.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("apqp_project_visibility")
public class ApqpProjectVisibility extends BaseEntity {
    private Long userId;
    private Long projectId;
    private Integer hidden;
}
