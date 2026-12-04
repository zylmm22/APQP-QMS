package com.apqp.tools.floor.entity;

import com.apqp.common.core.BaseEntity;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 平面图上的一个图元。
 *
 * <p>坐标一律用百分比（0–100），画布缩放或换显示器时图元仍对齐。
 * 三种图元：矩形（房间 / 设备，可选实线或虚线）、连线（产品流转）、文本。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("biz_floor_marker")
public class BizFloorMarker extends BaseEntity {

    private Long planId;

    private String code;

    /** 业务分类：部门 / 设备 / 区域。 */
    private String kind;

    /** 图元形状：rect 矩形 / line 连线 / polyline 折线 / text 文本。 */
    private String shape;

    /** 折线顶点（百分比坐标）：[[x,y],[x,y],...]；仅 polyline 使用。 */
    private String pointsJson;

    /** 内置图标键（computer / machine / rack / bench / door / forklift / person），可空。 */
    private String iconKey;

    /** 线型：solid 实线 / dashed 虚线 / dotted 点线。 */
    private String lineStyle;

    private String name;

    private Double posX;

    private Double posY;

    private Double width;

    private Double height;

    /** 连线终点坐标（百分比）。 */
    private Double x2;

    private Double y2;

    /** 连线是否带箭头。 */
    private Integer arrow;

    private Long deptId;

    private String equipmentCode;

    private String owner;

    /** 抽屉里的详情：职责、设备参数、环境要求等。 */
    private String info;
}
