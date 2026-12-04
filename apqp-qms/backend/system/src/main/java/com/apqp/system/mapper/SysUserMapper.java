package com.apqp.system.mapper;

import com.apqp.system.entity.SysUser;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {

    /** 用户名唯一索引不区分 deleted：已删除用户的用户名仍被占用。 */
    @Select("SELECT COUNT(*) FROM sys_user WHERE username = #{username} AND id <> #{excludeId}")
    long countUsernameIncludingDeleted(@Param("username") String username,
                                       @Param("excludeId") Long excludeId);

    /** 该用户仍在任项目经理的存活项目数；用于删除用户前拦截「幽灵项目经理」。 */
    @Select("SELECT COUNT(DISTINCT m.project_id) FROM apqp_project_member m "
            + "JOIN apqp_project p ON p.id = m.project_id "
            + "WHERE m.user_id = #{userId} AND m.member_role = '项目经理' "
            + "AND m.deleted = 0 AND p.deleted = 0")
    long countManagedProjects(@Param("userId") Long userId);

    /** 启用且仍绑定启用管理员角色的用户数。 */
    @Select("SELECT COUNT(*) FROM sys_user u "
            + "JOIN sys_user_role ur ON ur.user_id = u.id "
            + "JOIN sys_role r ON r.id = ur.role_id "
            + "WHERE r.role_code = 'admin' AND r.status = 1 AND r.deleted = 0 "
            + "AND u.status = 1 AND u.deleted = 0")
    long countEnabledAdmins();
}
