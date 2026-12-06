package com.apqp.tools.fmea.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.apqp.common.core.R;
import com.apqp.tools.fmea.dto.FmeaAiCauseRequest;
import com.apqp.tools.fmea.dto.FmeaAiConfirmRequest;
import com.apqp.tools.fmea.dto.FmeaAiDraft;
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

    @PostMapping("/confirm")
    @SaCheckPermission("fmea.edit")
    public R<Map<String, Object>> confirm(@RequestParam Long projectId,
                                          @RequestParam(defaultValue = "PFMEA") String type,
                                          @Valid @RequestBody FmeaAiConfirmRequest request) {
        return R.ok(fmeaAiService.confirm(projectId, type, request));
    }
}
