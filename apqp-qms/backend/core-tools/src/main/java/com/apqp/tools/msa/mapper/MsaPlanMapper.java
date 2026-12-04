package com.apqp.tools.msa.mapper;

import com.apqp.tools.msa.entity.MsaPlan;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface MsaPlanMapper extends BaseMapper<MsaPlan> {

    /**
     * 取某前缀下最大的计划编号，<b>包含已删除的行</b>。
     *
     * <p>code 上有唯一索引，而删除是逻辑删除：已删除的编号仍然占着索引位置。
     * 只用普通查询取最大号会撞上被删掉的编号，插入时报唯一键冲突。</p>
     */
    @Select("SELECT MAX(code) FROM msa_plan WHERE code LIKE CONCAT(#{prefix}, '%')")
    String maxCodeIncludingDeleted(@Param("prefix") String prefix);
}
