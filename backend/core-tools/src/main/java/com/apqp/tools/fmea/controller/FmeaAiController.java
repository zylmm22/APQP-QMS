package com.apqp.tools.fmea.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.apqp.common.core.R;
import com.apqp.tools.fmea.dto.FmeaAiCauseRequest;
import com.apqp.tools.fmea.dto.FmeaAiCharacteristicDraft;
import com.apqp.tools.fmea.dto.FmeaAiConfirmRequest;
import com.apqp.tools.fmea.dto.FmeaAiDraft;
import com.apqp.tools.fmea.dto.FmeaAiFailureRequest;
import com.apqp.tools.fmea.dto.FmeaAiFunctionDraft;
import com.apqp.tools.fmea.dto.FmeaAiFunctionSelectionRequest;
import com.apqp.tools.fmea.dto.FmeaAiInlineRequest;
import com.apqp.tools.fmea.dto.FmeaAiInlineResult;
import com.apqp.tools.fmea.dto.FmeaAiProfileRequest;
import com.apqp.tools.fmea.dto.FmeaAiScoreRequest;
import com.apqp.tools.fmea.service.FmeaAiService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** FMEA 专用 AI 草稿接口；生成接口不写库，确认接口才进入事务写入。 */
@RestController
@RequestMapping("/api/ai/fmea")
@RequiredArgsConstructor
public class FmeaAiController {

    private final FmeaAiService fmeaAiService;

    @PostMapping("/analyze")
    @SaCheckPermission("fmea.edit")
    public R<FmeaAiDraft> analyze(@RequestParam Long projectId,
                                  @RequestParam(defaultValue = "PFMEA") String type,
                                  @RequestParam Long structureId) {
        return R.ok(fmeaAiService.analyze(projectId, type, structureId));
    }

    @PostMapping("/causes")
    @SaCheckPermission("fmea.edit")
    public R<FmeaAiDraft> inferCauses(@RequestParam Long projectId,
                                     @RequestParam(defaultValue = "PFMEA") String type,
                                     @Valid @RequestBody FmeaAiCauseRequest request) {
        return R.ok(fmeaAiService.inferCauses(projectId, type, request));
    }

    @PostMapping("/ap")
    @SaCheckPermission("fmea.edit")
    public R<String> resolveAp(@Valid @RequestBody FmeaAiScoreRequest request) {
        return R.ok(fmeaAiService.resolveAp(request));
    }

    /* ------------------ 分层推导：功能 → 特性 → 失效链 ------------------ */

    @PostMapping("/layers/functions")
    @SaCheckPermission("fmea.edit")
    public R<FmeaAiFunctionDraft> inferFunctions(@RequestParam Long projectId,
                                                 @RequestParam(defaultValue = "PFMEA") String type,
                                                 @RequestParam Long structureId) {
        return R.ok(fmeaAiService.inferFunctions(projectId, type, structureId));
    }

    @PostMapping("/layers/characteristics")
    @SaCheckPermission("fmea.edit")
    public R<FmeaAiCharacteristicDraft> inferCharacteristics(
            @RequestParam Long projectId,
            @RequestParam(defaultValue = "PFMEA") String type,
            @RequestParam Long structureId,
            @Valid @RequestBody FmeaAiFunctionSelectionRequest request) {
        return R.ok(fmeaAiService.inferCharacteristics(projectId, type, structureId, request));
    }

    @PostMapping("/layers/failures")
    @SaCheckPermission("fmea.edit")
    public R<FmeaAiDraft> inferFailures(@RequestParam Long projectId,
                                        @RequestParam(defaultValue = "PFMEA") String type,
                                        @RequestParam Long structureId,
                                        @Valid @RequestBody FmeaAiFailureRequest request) {
        return R.ok(fmeaAiService.inferFailures(projectId, type, structureId, request));
    }

    /** 只采纳功能/特性：不创建失效行。 */
    @PostMapping("/layers/profile")
    @SaCheckPermission("fmea.edit")
    public R<Map<String, Object>> applyProfile(@RequestParam Long projectId,
                                               @RequestParam(defaultValue = "PFMEA") String type,
                                               @Valid @RequestBody FmeaAiProfileRequest request) {
        return R.ok(fmeaAiService.applyProfile(projectId, type, request));
    }

    @PostMapping("/confirm")
    @SaCheckPermission("fmea.edit")
    public R<Map<String, Object>> confirm(@RequestParam Long projectId,
                                          @RequestParam(defaultValue = "PFMEA") String type,
                                          @Valid @RequestBody FmeaAiConfirmRequest request) {
        return R.ok(fmeaAiService.confirm(projectId, type, request));
    }

    /**
     * 画布轻量菜单：一次调用完成“生成 + 事务写入”。
     *
     * <p>AI 调用在写入事务之外；写入失败不会留下半成品，AI 失败也不会写库。</p>
     */
    @PostMapping("/inline")
    @SaCheckPermission("fmea.edit")
    public R<FmeaAiInlineResult> inline(@RequestParam Long projectId,
                                        @RequestParam(defaultValue = "PFMEA") String type,
                                        @Valid @RequestBody FmeaAiInlineRequest request) {
        return R.ok(fmeaAiService.inline(projectId, type, request));
    }
}
