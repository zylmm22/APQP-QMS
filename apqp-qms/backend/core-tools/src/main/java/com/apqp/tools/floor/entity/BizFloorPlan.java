package com.apqp.tools.floor.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 平面布置图：一张厂房底图，配若干坐标热区。 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("biz_floor_plan")
public class BizFloorPlan extends BaseEntity {

    private Long projectId;

    private String name;

    /** 底图 data URL（PNG / JPG / SVG），直接随记录存储，不依赖文件服务器。 */
    private String imageData;

    /** png / jpeg / svg。 */
    private String imageType;

    private Integer imageWidth;

    private Integer imageHeight;

    private String remark;
}
