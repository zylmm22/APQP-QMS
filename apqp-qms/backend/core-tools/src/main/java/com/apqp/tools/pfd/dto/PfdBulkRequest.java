package com.apqp.tools.pfd.dto;

import java.util.List;

/**
 * AI 识别确认后批量建工序与连线。
 *
 * <p>坐标已经是 X6 图坐标（像素），不是截图百分比——前端按底图逻辑尺寸换算后再提交。</p>
 */
public record PfdBulkRequest(List<Step> steps, List<List<Integer>> links) {

    public record Step(String name, String stepType, Integer posX, Integer posY) {
    }
}
