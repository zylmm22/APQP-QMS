package com.apqp.tools.project.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 管理员强制删除项目的审计记录；项目数据删除后本记录仍保留。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("project_force_delete_audit")
public class ProjectForceDeleteAudit extends BaseEntity {

    private Long projectId;

    private String projectCode;

    private String projectName;

    private String operator;

    /** 逐表删除数量的 JSON 快照。 */
    private String deletedCounts;

    private String reason;
}
