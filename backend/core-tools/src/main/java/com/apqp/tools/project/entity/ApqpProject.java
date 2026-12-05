package com.apqp.tools.project.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableField;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

/**
 * APQP 项目（Phase 2 最小集，Phase 3 扩展阶段与交付物）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("apqp_project")
public class ApqpProject extends BaseEntity {

    private String code;

    private String name;

    private String customer;

    private String partNo;

    private String productName;

    private String owner;

    private String status;

    private LocalDate startDate;

    @JsonIgnore
    private Integer businessStarted;

    @TableField(exist = false)
    private boolean hidden;
}
