package com.apqp.system.dto;

import com.apqp.system.entity.SysDept;
import lombok.Data;

@Data
public class DeptNode {

    private Long id;
    private String deptCode;
    private String deptName;
    private String leader;
    private Long vpUserId;
    private String vpName;
    private Integer sortNo;
    private Integer status;

    public DeptNode(SysDept dept) {
        this.id = dept.getId();
        this.deptCode = dept.getDeptCode();
        this.deptName = dept.getDeptName();
        this.leader = dept.getLeader();
        this.vpUserId = dept.getVpUserId();
        this.vpName = dept.getVpName();
        this.sortNo = dept.getSortNo();
        this.status = dept.getStatus();
    }
}
