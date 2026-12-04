package com.apqp.system.mapper;

import com.apqp.system.entity.SysDept;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SysDeptMapper extends BaseMapper<SysDept> {

    @Select("SELECT COUNT(*) FROM msa_gauge WHERE dept_id = #{deptId} AND deleted = 0")
    long countGauges(@Param("deptId") Long deptId);

    @Select("SELECT COUNT(*) FROM biz_floor_marker WHERE dept_id = #{deptId} AND deleted = 0")
    long countFloorMarkers(@Param("deptId") Long deptId);
}
