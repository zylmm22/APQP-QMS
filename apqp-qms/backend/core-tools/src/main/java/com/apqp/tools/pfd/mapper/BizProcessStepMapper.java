package com.apqp.tools.pfd.mapper;

import com.apqp.tools.pfd.entity.BizProcessStep;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface BizProcessStepMapper extends BaseMapper<BizProcessStep> {

    /** 工序号唯一索引包含已删除行：查重必须把 deleted=1 一起算上。 */
    @Select("SELECT COUNT(*) FROM biz_process_step WHERE flow_id = #{flowId} "
            + "AND step_no = #{stepNo} AND id <> #{excludeId}")
    long countStepNoIncludingDeleted(@Param("flowId") Long flowId,
                                     @Param("stepNo") String stepNo,
                                     @Param("excludeId") Long excludeId);

    /** 生成下一个顶层工序号时必须把已删除工序也算进最大号，否则会撞唯一索引。 */
    @Select("SELECT step_no FROM biz_process_step WHERE flow_id = #{flowId} "
            + "AND parent_step_id IS NULL")
    List<String> topLevelStepNosIncludingDeleted(@Param("flowId") Long flowId);

    @Select("SELECT step_no FROM biz_process_step WHERE flow_id = #{flowId} "
            + "AND parent_step_id = #{parentStepId}")
    List<String> childStepNosIncludingDeleted(@Param("flowId") Long flowId,
                                              @Param("parentStepId") Long parentStepId);
}
