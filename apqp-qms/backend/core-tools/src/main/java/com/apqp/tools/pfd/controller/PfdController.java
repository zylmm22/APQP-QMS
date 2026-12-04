package com.apqp.tools.pfd.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.core.R;
import com.apqp.tools.pfd.dto.FlowSaveRequest;
import com.apqp.tools.pfd.dto.LinkSaveRequest;
import com.apqp.tools.pfd.dto.PfdCanvas;
import com.apqp.tools.pfd.dto.StepPositionRequest;
import com.apqp.tools.pfd.dto.StepSaveRequest;
import com.apqp.tools.pfd.entity.BizProcessFlow;
import com.apqp.tools.pfd.entity.BizProcessStep;
import com.apqp.tools.pfd.entity.BizStepLink;
import com.apqp.tools.pfd.service.PfdService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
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
@RequestMapping("/api/pfd")
@RequiredArgsConstructor
public class PfdController {

    private final PfdService pfdService;

    @GetMapping("/flows")
    public R<List<BizProcessFlow>> flows(@RequestParam(required = false) Long projectId,
                                         @RequestParam(required = false) String mode) {
        return R.ok(pfdService.listFlows(projectId, mode));
    }

    @GetMapping("/flows/{id}/canvas")
    public R<PfdCanvas> canvas(@PathVariable Long id) {
        return R.ok(pfdService.canvas(id));
    }

    @PostMapping("/flows")
    @SaCheckPermission("pfd.edit")
    public R<Long> createFlow(@Valid @RequestBody FlowSaveRequest request) {
        return R.ok(pfdService.createFlow(request));
    }

    @PutMapping("/flows/{id}")
    @SaCheckPermission("pfd.edit")
    public R<Void> updateFlow(@PathVariable Long id, @Valid @RequestBody FlowSaveRequest request) {
        pfdService.updateFlow(id, request);
        return R.ok();
    }

    @PostMapping("/flows/{id}/publish")
    @SaCheckPermission("pfd.edit")
    public R<Void> publishFlow(@PathVariable Long id) {
        pfdService.publishFlow(id, currentOperator());
        return R.ok();
    }

    @PostMapping("/flows/{id}/withdraw")
    @SaCheckPermission("pfd.edit")
    public R<Void> withdrawFlow(@PathVariable Long id) {
        pfdService.withdrawFlow(id);
        return R.ok();
    }

    /* ---------------- 截图底图（描点建工序用） ---------------- */

    @GetMapping("/flows/{id}/image")
    public R<BizProcessFlow> image(@PathVariable Long id) {
        return R.ok(pfdService.image(id));
    }

    @PutMapping("/flows/{id}/image")
    @SaCheckPermission("pfd.edit")
    public R<Void> saveImage(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        String imageData = body.get("imageData") == null ? null : body.get("imageData").toString();
        Integer width = body.get("width") == null ? null
                : Integer.valueOf(body.get("width").toString());
        Integer height = body.get("height") == null ? null
                : Integer.valueOf(body.get("height").toString());
        pfdService.saveImage(id, imageData, width, height);
        return R.ok();
    }

    @DeleteMapping("/flows/{id}/image")
    @SaCheckPermission("pfd.edit")
    public R<Void> clearImage(@PathVariable Long id) {
        pfdService.clearImage(id);
        return R.ok();
    }

    /** AI 识别结果确认后批量建工序与连线。 */
    @PostMapping("/flows/{flowId}/steps/bulk")
    @SaCheckPermission("pfd.edit")
    public R<Map<String, Object>> createStepsBulk(
            @PathVariable Long flowId,
            @RequestBody com.apqp.tools.pfd.dto.PfdBulkRequest request) {
        return R.ok(pfdService.createStepsBulk(flowId, request));
    }

    @PostMapping("/flows/{flowId}/steps")
    @SaCheckPermission("pfd.edit")
    public R<BizProcessStep> createStep(@PathVariable Long flowId,
                                        @Valid @RequestBody StepSaveRequest request) {
        return R.ok(pfdService.createStep(flowId, request));
    }

    @PutMapping("/steps/{id}")
    @SaCheckPermission("pfd.edit")
    public R<Void> updateStep(@PathVariable Long id, @Valid @RequestBody StepSaveRequest request) {
        pfdService.updateStep(id, request);
        return R.ok();
    }

    @PatchMapping("/steps/{id}/position")
    @SaCheckPermission("pfd.edit")
    public R<Void> moveStep(@PathVariable Long id, @Valid @RequestBody StepPositionRequest request) {
        pfdService.moveStep(id, request.posX(), request.posY());
        return R.ok();
    }

    @DeleteMapping("/steps/{id}")
    @SaCheckPermission("pfd.edit")
    public R<Void> deleteStep(@PathVariable Long id) {
        pfdService.deleteStep(id);
        return R.ok();
    }

    @PostMapping("/flows/{flowId}/links")
    @SaCheckPermission("pfd.edit")
    public R<BizStepLink> createLink(@PathVariable Long flowId,
                                     @Valid @RequestBody LinkSaveRequest request) {
        return R.ok(pfdService.createLink(flowId, request));
    }

    @DeleteMapping("/links/{id}")
    @SaCheckPermission("pfd.edit")
    public R<Void> deleteLink(@PathVariable Long id) {
        pfdService.deleteLink(id);
        return R.ok();
    }

    /** 发布人取会话里缓存的用户名，取不到再退回登录 ID。 */
    private String currentOperator() {
        Object username = cn.dev33.satoken.stp.StpUtil.getSession().get("username");
        return username == null ? StpUtil.getLoginIdAsString() : username.toString();
    }
}
