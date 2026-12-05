package com.apqp.tools.floor.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.project.service.ProjectLifecycleService;
import com.apqp.tools.floor.dto.FloorMarkerRequest;
import com.apqp.tools.floor.dto.FloorPlanView;
import com.apqp.tools.floor.entity.BizFloorMarker;
import com.apqp.tools.floor.entity.BizFloorPlan;
import com.apqp.tools.floor.mapper.BizFloorMarkerMapper;
import com.apqp.tools.floor.mapper.BizFloorPlanMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 平面布置图。
 *
 * <p>画布从空白开始，由用户手工绘制图元：实线矩形表示实墙房间、虚线矩形表示无隔墙区域、
 * 连线表示产品流转、文本用于标注。坐标全部用百分比，换显示器或缩放画布都不用重画。
 * 一个项目可以有多张布置图（如不同厂房 / 不同楼层）。</p>
 */
@Service
@RequiredArgsConstructor
public class FloorPlanService {

    private static final Set<String> KINDS = Set.of("部门", "设备", "区域");
    private static final Set<String> SHAPES = Set.of("rect", "line", "polyline", "text");
    private static final Set<String> LINE_STYLES = Set.of("solid", "dashed", "dotted");
    /** 内置图标：电脑 / 机台 / 货架 / 检验台 / 门 / 叉车 / 人员 */
    private static final Set<String> ICON_KEYS = Set.of(
            "computer", "machine", "rack", "bench", "door", "forklift", "person");

    private final BizFloorPlanMapper planMapper;
    private final BizFloorMarkerMapper markerMapper;
    private final ProjectLifecycleService projectLifecycleService;
    private final ProjectAccessService projectAccessService;

    public List<BizFloorPlan> plans(Long projectId) {
        projectAccessService.requireMember(projectId);
        List<BizFloorPlan> plans = planMapper.selectList(Wrappers.<BizFloorPlan>lambdaQuery()
                .eq(BizFloorPlan::getProjectId, projectId)
                .orderByAsc(BizFloorPlan::getId));
        // 列表只需要元信息，底图体积大，不带出去
        plans.forEach(plan -> plan.setImageData(null));
        return plans;
    }

    public FloorPlanView detail(Long planId) {
        BizFloorPlan plan = requirePlan(planId);
        List<BizFloorMarker> markers = markerMapper.selectList(Wrappers.<BizFloorMarker>lambdaQuery()
                .eq(BizFloorMarker::getPlanId, planId)
                .orderByAsc(BizFloorMarker::getKind)
                .orderByAsc(BizFloorMarker::getId));
        return new FloorPlanView(plan, markers);
    }

    @Transactional
    public Long createPlan(Long projectId, String name) {
        if (!StringUtils.hasText(name)) {
            throw new BizException("布置图名称不能为空");
        }
        projectLifecycleService.beginBusinessWrite(projectId);
        BizFloorPlan plan = new BizFloorPlan();
        plan.setProjectId(projectId);
        plan.setName(name.trim());
        planMapper.insert(plan);
        return plan.getId();
    }


    @Transactional
    public void renamePlan(Long planId, String name) {
        BizFloorPlan plan = requirePlanForWrite(planId);
        if (!StringUtils.hasText(name)) {
            throw new BizException("布置图名称不能为空");
        }
        plan.setName(name.trim());
        planMapper.updateById(plan);
    }

    @Transactional
    public void deletePlan(Long planId) {
        requirePlanForWrite(planId);
        markerMapper.delete(Wrappers.<BizFloorMarker>lambdaQuery().eq(BizFloorMarker::getPlanId, planId));
        planMapper.deleteById(planId);
    }

    @Transactional
    public Long createMarker(Long planId, FloorMarkerRequest request) {
        requirePlanForWrite(planId);
        BizFloorMarker marker = new BizFloorMarker();
        marker.setPlanId(planId);
        apply(marker, request);
        markerMapper.insert(marker);
        return marker.getId();
    }

    /** 「复制多个」：一次请求写入 N 个同形图元，避免 N 次往返。 */
    @Transactional
    public List<Long> createMarkers(Long planId, List<FloorMarkerRequest> requests) {
        requirePlanForWrite(planId);
        if (requests == null || requests.isEmpty()) {
            throw new BizException("没有要创建的图元");
        }
        if (requests.size() > 50) {
            throw new BizException("一次最多复制 50 个图元");
        }
        List<Long> ids = new ArrayList<>();
        for (FloorMarkerRequest request : requests) {
            BizFloorMarker marker = new BizFloorMarker();
            marker.setPlanId(planId);
            apply(marker, request);
            markerMapper.insert(marker);
            ids.add(marker.getId());
        }
        return ids;
    }

    @Transactional
    public void updateMarker(Long markerId, FloorMarkerRequest request) {
        BizFloorMarker marker = requireMarker(markerId);
        requirePlanForWrite(marker.getPlanId());
        marker = requireMarker(markerId);
        apply(marker, request);
        markerMapper.updateById(marker);
    }

    @Transactional
    public void deleteMarker(Long markerId) {
        BizFloorMarker marker = requireMarker(markerId);
        requirePlanForWrite(marker.getPlanId());
        markerMapper.deleteById(requireMarker(markerId).getId());
    }

    private void apply(BizFloorMarker marker, FloorMarkerRequest request) {
        String shape = request.shape() == null || request.shape().isBlank()
                ? "rect" : request.shape().trim().toLowerCase();
        if (!SHAPES.contains(shape)) {
            throw new BizException("图元形状只能是 rect / line / polyline / text");
        }
        if (!KINDS.contains(request.kind())) {
            throw new BizException("图元分类只能是 部门 / 设备 / 区域");
        }
        String lineStyle = request.lineStyle() == null || request.lineStyle().isBlank()
                ? "solid" : request.lineStyle().trim().toLowerCase();
        if (!LINE_STYLES.contains(lineStyle)) {
            throw new BizException("线型只能是 solid / dashed / dotted");
        }
        if ("rect".equals(shape) && (request.width() == null || request.height() == null
                || request.width() <= 0 || request.height() <= 0)) {
            throw new BizException("矩形的宽高必须大于 0");
        }
        if ("line".equals(shape) && (request.x2() == null || request.y2() == null)) {
            throw new BizException("连线缺少终点坐标");
        }
        String pointsJson = null;
        if ("polyline".equals(shape)) {
            List<List<Double>> points = request.points();
            if (points == null || points.size() < 2) {
                throw new BizException("折线至少需要 2 个顶点");
            }
            if (points.size() > 60) {
                throw new BizException("折线顶点过多（上限 60）");
            }
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < points.size(); i++) {
                List<Double> point = points.get(i);
                if (point == null || point.size() < 2 || point.get(0) == null || point.get(1) == null) {
                    throw new BizException("折线顶点坐标不完整");
                }
                if (i > 0) {
                    sb.append(',');
                }
                sb.append('[').append(clamp(point.get(0))).append(',').append(clamp(point.get(1))).append(']');
            }
            pointsJson = sb.append(']').toString();
        }
        String iconKey = request.iconKey() == null || request.iconKey().isBlank()
                ? null : request.iconKey().trim();
        if (iconKey != null && !ICON_KEYS.contains(iconKey)) {
            throw new BizException("不支持的图标：" + iconKey);
        }
        marker.setShape(shape);
        marker.setPointsJson(pointsJson);
        marker.setIconKey("rect".equals(shape) ? iconKey : null);
        marker.setLineStyle(lineStyle);
        marker.setKind(request.kind());
        marker.setName(request.name().trim());
        marker.setCode(request.code());
        marker.setPosX(clamp(request.posX()));
        marker.setPosY(clamp(request.posY()));
        marker.setWidth(Math.min(request.width() == null ? 0 : request.width(), 100));
        marker.setHeight(Math.min(request.height() == null ? 0 : request.height(), 100));
        marker.setX2(request.x2() == null ? null : clamp(request.x2()));
        marker.setY2(request.y2() == null ? null : clamp(request.y2()));
        marker.setArrow(Boolean.TRUE.equals(request.arrow()) ? 1 : 0);
        marker.setDeptId(request.deptId());
        marker.setEquipmentCode(request.equipmentCode());
        marker.setOwner(request.owner());
        marker.setInfo(request.info());
        if (!"rect".equals(shape)) {
            // 连线/文本不绑定部门与设备，避免抽屉里出现无意义的字段
            marker.setDeptId(null);
            marker.setEquipmentCode(null);
        }
    }

    private double clamp(double value) {
        return Math.max(0, Math.min(100, value));
    }


    private BizFloorPlan requirePlanForWrite(Long planId) {
        BizFloorPlan plan = requirePlan(planId);
        projectLifecycleService.beginBusinessWrite(plan.getProjectId());
        return requirePlan(planId);
    }

    private BizFloorPlan requirePlan(Long planId) {
        BizFloorPlan plan = planMapper.selectById(planId);
        if (plan == null) {
            throw new BizException(404, "平面布置图不存在");
        }
        projectAccessService.requireMember(plan.getProjectId());
        return plan;
    }

    private BizFloorMarker requireMarker(Long markerId) {
        BizFloorMarker marker = markerMapper.selectById(markerId);
        if (marker == null) {
            throw new BizException(404, "热区不存在");
        }
        return marker;
    }
}
