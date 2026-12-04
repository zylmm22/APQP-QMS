package com.apqp.system.mapper;

import com.apqp.system.entity.SysRole;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SysRoleMapper extends BaseMapper<SysRole> {

    /** 行锁：串行化管理员角色停用/删除与“最后一名管理员”检查。 */
    @Select("SELECT * FROM sys_role WHERE role_code = #{roleCode} AND deleted = 0 FOR UPDATE")
    SysRole lockByCode(@Param("roleCode") String roleCode);

    /** 角色编码唯一索引不区分 deleted：已删除角色仍占用编码。 */
    @Select("SELECT COUNT(*) FROM sys_role WHERE role_code = #{roleCode} AND id <> #{excludeId}")
    long countCodeIncludingDeleted(@Param("roleCode") String roleCode,
                                   @Param("excludeId") Long excludeId);
}
