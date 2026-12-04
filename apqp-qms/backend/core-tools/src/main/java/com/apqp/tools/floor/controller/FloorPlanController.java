package com.apqp.tools.floor.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.apqp.common.core.R;
import com.apqp.tools.floor.dto.FloorMarkerRequest;
import com.apqp.tools.floor.dto.FloorPlanView;
import com.apqp.tools.floor.entity.BizFloorPlan;
import com.apqp.tools.floor.service.FloorPlanService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/floor")
@RequiredArgsConstructor
public class FloorPlanController {

    private final FloorPlanService floorPlanService;

    @GetMapping("/plans")
    public R<List<BizFloorPlan>> plans(@RequestParam Long projectId) {
        return R.ok(floorPlanService.plans(projectId));
    }

    @GetMapping("/plans/{id}")
    public R<FloorPlanView> detail(@PathVariable Long id) {
        return R.ok(floorPlanService.detail(id));
    }

    @PostMapping("/plans")
    @SaCheckPermission("floor.edit")
    public R<Long> create(@RequestParam Long projectId, @RequestBody Map<String, String> body) {
        return R.ok(floorPlanService.createPlan(projectId, body.get("name")));
    }

    @PutMapping("/plans/{id}")
    @SaCheckPermission("floor.edit")
    public R<Void> rename(@PathVariable Long id, @RequestBody Map<String, String> body) {
        floorPlanService.renamePlan(id, body.get("name"));
        return R.ok();
    }

    @DeleteMapping("/plans/{id}")
    @SaCheckPermission("floor.edit")
    public R<Void> delete(@PathVariable Long id) {
        floorPlanService.deletePlan(id);
        return R.ok();
    }

    @PostMapping("/plans/{id}/markers")
    @SaCheckPermission("floor.edit")
    public R<Long> createMarker(@PathVariable Long id, @Valid @RequestBody FloorMarkerRequest request) {
        return R.ok(floorPlanService.createMarker(id, request));
    }

    /** 「复制多个」：一次落库 N 个同形图元。 */
    @PostMapping("/plans/{id}/markers/batch")
    @SaCheckPermission("floor.edit")
    public R<List<Long>> createMarkers(@PathVariable Long id,
                                       @RequestBody List<@Valid FloorMarkerRequest> requests) {
        return R.ok(floorPlanService.createMarkers(id, requests));
    }

    @PutMapping("/markers/{id}")
    @SaCheckPermission("floor.edit")
    public R<Void> updateMarker(@PathVariable Long id, @Valid @RequestBody FloorMarkerRequest request) {
        floorPlanService.updateMarker(id, request);
        return R.ok();
    }

    @DeleteMapping("/markers/{id}")
    @SaCheckPermission("floor.edit")
    public R<Void> deleteMarker(@PathVariable Long id) {
        floorPlanService.deleteMarker(id);
        return R.ok();
    }
}
