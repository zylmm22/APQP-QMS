package com.apqp.tools.floor.dto;

import com.apqp.tools.floor.entity.BizFloorMarker;
import com.apqp.tools.floor.entity.BizFloorPlan;

import java.util.List;

/** 平面图 + 全部热区。 */
public record FloorPlanView(BizFloorPlan plan, List<BizFloorMarker> markers) {
}
