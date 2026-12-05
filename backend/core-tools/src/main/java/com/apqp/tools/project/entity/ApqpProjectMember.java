package com.apqp.tools.project.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 项目成员。
 *
 * <p>「成员」是数据隔离的最小单位：只有成员才能看到该项目的工序、FMEA、
 * 交付物等业务数据（角色的 {@code data_scope=ALL} 除外）。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("apqp_project_member")
public class ApqpProjectMember extends BaseEntity {

    private Long projectId;

    private Long userId;

    /** 项目经理 / 成员 / 只读 */
    private String memberRole;
}
