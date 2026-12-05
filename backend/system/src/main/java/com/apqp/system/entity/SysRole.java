package com.apqp.system.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_role")
public class SysRole extends BaseEntity {

    private String roleCode;

    private String roleName;

    /** 数据范围：ALL 全部项目 / MEMBER 仅参与项目。 */
    private String dataScope;

    private Integer sortNo;

    /** 1 启用 / 0 停用。 */
    private Integer status;
}
