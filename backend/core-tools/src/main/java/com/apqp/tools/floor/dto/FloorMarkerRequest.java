package com.apqp.tools.floor.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 图元保存：坐标与尺寸均为百分比（0–100）。
 *
 * <p>shape：rect 矩形（用 posX / posY / width / height）、line 连线（posX / posY 为起点，
 * x2 / y2 为终点）、polyline 折线（points 为顶点列表）、text 文本（只用 posX / posY）。
 * shape 缺省按矩形处理，兼容旧调用。
 * lineStyle：solid / dashed / dotted。kind：部门 / 设备 / 区域。</p>
 */
public record FloorMarkerRequest(
        String shape,
        @NotBlank(message = "图元分类不能为空") String kind,
        @NotBlank(message = "名称不能为空") String name,
        String code,
        @NotNull(message = "缺少横坐标") Double posX,
        @NotNull(message = "缺少纵坐标") Double posY,
        Double width,
        Double height,
        Double x2,
        Double y2,
        /** 折线顶点：[[x,y],...]，仅 polyline 使用 */
        List<List<Double>> points,
        /** 内置图标键，仅 rect 使用，可空 */
        String iconKey,
        String lineStyle,
        Boolean arrow,
        Long deptId,
        String equipmentCode,
        String owner,
        String info
) {
}
