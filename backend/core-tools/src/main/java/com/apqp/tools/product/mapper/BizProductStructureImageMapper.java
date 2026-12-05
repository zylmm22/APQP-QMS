package com.apqp.tools.product.mapper;

import com.apqp.tools.product.entity.BizProductStructureImage;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface BizProductStructureImageMapper extends BaseMapper<BizProductStructureImage> {

    /** 图片是项目级附属数据，清除时物理删除，避免唯一项目索引被逻辑删除行占用。 */
    @Delete("DELETE FROM biz_product_structure_image WHERE project_id = #{projectId}")
    int deleteByProjectId(@Param("projectId") Long projectId);
}
