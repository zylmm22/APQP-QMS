package com.apqp.tools.msa.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.apqp.common.core.R;
import com.apqp.tools.msa.entity.MsaGauge;
import com.apqp.tools.msa.service.MsaGaugeService;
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

/** 公司级量具设备台账。 */
@RestController
@RequestMapping("/api/msa/gauges")
@RequiredArgsConstructor
public class MsaGaugeController {

    private final MsaGaugeService gaugeService;

    @GetMapping
    public R<List<MsaGauge>> list(@RequestParam(required = false) String keyword,
                                  @RequestParam(required = false) String status) {
        return R.ok(gaugeService.list(keyword, status));
    }

    @GetMapping("/alerts")
    public R<List<Map<String, Object>>> alerts() {
        return R.ok(gaugeService.calibrationAlerts());
    }

    @PostMapping
    @SaCheckPermission("msa.gauge.edit")
    public R<Long> create(@RequestBody MsaGauge gauge) {
        gauge.setId(null);
        return R.ok(gaugeService.save(gauge));
    }

    @PutMapping("/{id}")
    @SaCheckPermission("msa.gauge.edit")
    public R<Void> update(@PathVariable Long id, @RequestBody MsaGauge gauge) {
        gauge.setId(id);
        gaugeService.save(gauge);
        return R.ok();
    }

    @DeleteMapping("/{id}")
    @SaCheckPermission("msa.gauge.edit")
    public R<Void> delete(@PathVariable Long id) {
        gaugeService.delete(id);
        return R.ok();
    }
}
