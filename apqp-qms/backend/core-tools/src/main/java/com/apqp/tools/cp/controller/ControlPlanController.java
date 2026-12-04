package com.apqp.tools.cp.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.core.R;
import com.apqp.tools.cp.dto.ControlPlanView;
import com.apqp.tools.cp.dto.CpGenerateResult;
import com.apqp.tools.cp.dto.CpRowSaveRequest;
import com.apqp.tools.cp.entity.ControlPlan;
import com.apqp.tools.cp.service.ControlPlanService;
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
@RequestMapping("/api/cp")
@RequiredArgsConstructor
public class ControlPlanController {

    private final ControlPlanService cpService;

    @GetMapping("/plans")
    public R<List<ControlPlan>> plans(@RequestParam Long projectId) {
        return R.ok(cpService.plans(projectId));
    }

    @GetMapping
    public R<ControlPlanView> plan(@RequestParam Long projectId,
                                   @RequestParam(defaultValue = "PRE_LAUNCH") String stage) {
        return R.ok(cpService.plan(projectId, stage));
    }

    @PostMapping("/plans")
    @SaCheckPermission("cp.edit")
    public R<Long> createPlan(@RequestParam Long projectId,
                              @RequestParam String stage,
                              @RequestBody(required = false) Map<String, String> body) {
        Map<String, String> payload = body == null ? Map.of() : body;
        return R.ok(cpService.createPlan(projectId, stage,
                payload.get("partNo"), payload.get("partName"), payload.get("customer"), operator()));
    }

    @PostMapping("/{planId}/rows")
    @SaCheckPermission("cp.edit")
    public R<Long> addRow(@PathVariable Long planId, @Valid @RequestBody CpRowSaveRequest request) {
        return R.ok(cpService.addRow(planId, request));
    }

    @PutMapping("/rows/{id}")
    @SaCheckPermission("cp.edit")
    public R<Void> updateRow(@PathVariable Long id, @Valid @RequestBody CpRowSaveRequest request) {
        cpService.updateRow(id, request);
        return R.ok();
    }

    @DeleteMapping("/rows/{id}")
    @SaCheckPermission("cp.edit")
    public R<Void> deleteRow(@PathVariable Long id) {
        cpService.deleteRow(id);
        return R.ok();
    }

    /** 一键自动映射：PFMEA 行 + PFD 工序 → CP 行，幂等，人工覆盖行不覆盖。 */
    @PostMapping("/{planId}/generate")
    @SaCheckPermission("cp.edit")
    public R<CpGenerateResult> generate(@PathVariable Long planId) {
        return R.ok(cpService.generate(planId));
    }

    @PostMapping("/{planId}/approve")
    @SaCheckPermission("cp.approve")
    public R<Void> approve(@PathVariable Long planId) {
        cpService.approve(planId, operator());
        return R.ok();
    }

    /** 撤回批准进入修订；批准人与批准时间会清空，版本号升一位。 */
    @PostMapping("/{planId}/withdraw")
    @SaCheckPermission("cp.approve")
    public R<Void> withdraw(@PathVariable Long planId) {
        cpService.withdraw(planId);
        return R.ok();
    }

    private String operator() {
        Object username = StpUtil.getSession().get("username");
        return username == null ? StpUtil.getLoginIdAsString() : username.toString();
    }
}
