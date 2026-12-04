package com.apqp.system.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_dept")
public class SysDept extends BaseEntity {

    private String deptCode;

    private String deptName;

    private String leader;

    private String phone;

    /** 分管副总（用户 id），部门改为平级后按人关联，而不是挂层级。 */
    private Long vpUserId;

    /** 分管副总姓名快照，便于列表展示与导出。 */
    private String vpName;

    private Integer sortNo;

    /** 1 启用 / 0 停用。 */
    private Integer status;
}
