package com.apqp.tools.project.mapper;

import com.apqp.tools.project.entity.ApqpProjectMember;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ApqpProjectMemberMapper extends BaseMapper<ApqpProjectMember> {

    /** 唯一索引包含已删除行：重新添加成员前必须先看逻辑删除的旧记录。 */
    @Select("SELECT * FROM apqp_project_member WHERE project_id = #{projectId} "
            + "AND user_id = #{userId} LIMIT 1")
    ApqpProjectMember findIncludingDeleted(@Param("projectId") Long projectId,
                                           @Param("userId") Long userId);

    /** 恢复逻辑删除的成员行（@TableLogic 的 update 会带上 deleted=0 条件，改不动旧行）。 */
    @Update("UPDATE apqp_project_member SET deleted = 0, member_role = #{memberRole}, "
            + "updated_at = CURRENT_TIMESTAMP WHERE id = #{id}")
    int restore(@Param("id") Long id, @Param("memberRole") String memberRole);
}
