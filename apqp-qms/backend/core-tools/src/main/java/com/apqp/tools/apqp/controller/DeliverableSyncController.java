package com.apqp.tools.apqp.controller;

import com.apqp.common.core.R;
import com.apqp.tools.apqp.sync.DeliverableSyncService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 交付物 ↔ 工具模块联动。
 *
 * <p>预览先告诉用户「会写哪些单元格、哪些已有内容不会被覆盖」，
 * 避免点一下按钮就把手工数据冲掉。</p>
 */
@RestController
@RequestMapping("/api/apqp/deliverables")
@RequiredArgsConstructor
public class DeliverableSyncController {

    private final DeliverableSyncService syncService;

    /** 同步预览：可写单元格数、来源、是否过期。 */
    @GetMapping("/{id}/sync-preview")
    public R<Map<String, Object>> preview(@PathVariable Long id) {
        return R.ok(syncService.preview(id));
    }

    /**
     * 执行同步。
     *
     * @param mode fill（只填空，默认）/ overwrite（覆盖）
     */
    @PostMapping("/{id}/sync")
    public R<Map<String, Object>> sync(@PathVariable Long id,
                                       @RequestParam(defaultValue = "fill") String mode) {
        return R.ok(syncService.sync(id, mode));
    }

    /** P3-09 专用：把计划行下发到公司级 MSA 计划。 */
    @PostMapping("/{id}/push-msa-plan")
    public R<Map<String, Object>> pushMsaPlan(@PathVariable Long id) {
        return R.ok(syncService.pushMsaPlan(id));
    }
}
