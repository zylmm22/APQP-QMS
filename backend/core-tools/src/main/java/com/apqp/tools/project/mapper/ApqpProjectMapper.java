package com.apqp.tools.project.mapper;

import com.apqp.tools.project.entity.ApqpProject;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ApqpProjectMapper extends BaseMapper<ApqpProject> {
    @Select("SELECT * FROM apqp_project WHERE id = #{id} AND deleted = 0 FOR UPDATE")
    ApqpProject lockAlive(@Param("id") Long id);

    @Select("SELECT COUNT(*) FROM apqp_project WHERE code = #{code}")
    long countCodeIncludingDeleted(@Param("code") String code);
}
