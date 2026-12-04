package com.apqp.system.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_user")
public class SysUser extends BaseEntity {

    private String username;

    /** BCrypt 密文，永不出现在接口响应中。 */
    @JsonIgnore
    private String password;

    private String displayName;

    private Long deptId;

    private String email;

    private String phone;

    /** 1 启用 / 0 停用。 */
    private Integer status;

    private LocalDateTime lastLoginAt;

    /** 1 表示必须先修改初始/重置密码，才能调用业务接口。 */
    private Integer mustChangePassword;

    /** 连续登录失败次数；成功登录后清零。 */
    private Integer loginFailCount;

    /** 锁定截止时间；为空或已过期表示未锁定。 */
    private LocalDateTime loginLockedUntil;
}
