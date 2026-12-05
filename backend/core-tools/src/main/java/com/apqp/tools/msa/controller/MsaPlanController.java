package com.apqp.tools.msa.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.apqp.common.core.R;
import com.apqp.tools.msa.entity.MsaPlan;
import com.apqp.tools.msa.service.MsaPlanService;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 公司级 MSA 计划：量具台账下发、项目研究回写。 */
@RestController
@RequestMapping("/api/msa/plans")
@RequiredArgsConstructor
public class MsaPlanController {

    private final MsaPlanService planService;

    public record AddPlanRequest(Long gaugeId, String charName, BigDecimal tolerance,
                                 LocalDate plannedDate, String owner, String remark) {
    }

    @GetMapping
    public R<List<MsaPlan>> list(@RequestParam(required = false) String status,
                                 @RequestParam(required = false) Long projectId) {
        return R.ok(planService.list(status, projectId));
    }

    /** 量具台账「加入 MSA 计划」。 */
    @PostMapping("/from-gauge")
    @SaCheckPermission("msa.edit")
    public R<Long> addFromGauge(@RequestBody AddPlanRequest request) {
        return R.ok(planService.addFromGauge(request.gaugeId(), request.charName(),
                request.tolerance(), request.plannedDate(), request.owner(), request.remark()));
    }

    @PutMapping("/{id}/status")
    @SaCheckPermission("msa.edit")
    public R<Void> updateStatus(@PathVariable Long id, @RequestParam String status) {
        planService.updateStatus(id, status);
        return R.ok();
    }

    @DeleteMapping("/{id}")
    @SaCheckPermission("msa.edit")
    public R<Void> delete(@PathVariable Long id) {
        planService.delete(id);
        return R.ok();
    }
}
