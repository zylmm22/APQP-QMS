package com.apqp.tools.msa.mapper;

import com.apqp.tools.msa.entity.MsaGauge;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface MsaGaugeMapper extends BaseMapper<MsaGauge> {

    /** 量具编号唯一索引不区分 deleted：已删除量具仍占用编号。 */
    @Select("SELECT COUNT(*) FROM msa_gauge WHERE code = #{code} AND id <> #{excludeId}")
    long countCodeIncludingDeleted(@Param("code") String code, @Param("excludeId") Long excludeId);
}
