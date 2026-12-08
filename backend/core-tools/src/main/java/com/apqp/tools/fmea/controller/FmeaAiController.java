package com.apqp.tools.fmea.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.apqp.common.core.R;
import com.apqp.tools.fmea.dto.FmeaAiCauseApplyRequest;
import com.apqp.tools.fmea.dto.FmeaAiCauseDraft;
import com.apqp.tools.fmea.dto.FmeaAiCharacteristicDraft;
import com.apqp.tools.fmea.dto.FmeaAiFunctionDraft;
import com.apqp.tools.fmea.dto.FmeaAiFunctionSelectionRequest;
import com.apqp.tools.fmea.dto.FmeaAiInlineRequest;
import com.apqp.tools.fmea.dto.FmeaAiInlineResult;
import com.apqp.tools.fmea.dto.FmeaAiNodeApplyRequest;
import com.apqp.tools.fmea.dto.FmeaAiNodeDraft;
import com.apqp.tools.fmea.dto.FmeaAiNodeRequest;
import com.apqp.tools.fmea.dto.FmeaAiProfileRequest;
import com.apqp.tools.fmea.dto.FmeaAiScoreRequest;
import com.apqp.tools.fmea.dto.FmeaAiStructureApplyRequest;
import com.apqp.tools.fmea.dto.FmeaAiStructureDraft;
import com.apqp.tools.fmea.dto.FmeaAiStructureRequest;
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

    @PostMapping("/ap")
    @SaCheckPermission("fmea.edit")
    public R<String> resolveAp(@Valid @RequestBody FmeaAiScoreRequest request) {
        return R.ok(fmeaAiService.resolveAp(request));
    }

    /* ------------------ 单类型推导：每次只识别一种节点，返回 4 条 ------------------ */

    @PostMapping("/nodes")
    @SaCheckPermission("fmea.edit")
    public R<FmeaAiNodeDraft> inferNodes(@RequestParam Long projectId,
                                         @RequestParam(defaultValue = "PFMEA") String type,
                                         @Valid @RequestBody FmeaAiNodeRequest request) {
        return R.ok(fmeaAiService.inferNodes(projectId, type, request));
    }

    @PostMapping("/nodes/apply")
    @SaCheckPermission("fmea.edit")
    public R<Map<String, Object>> applyNodes(@RequestParam Long projectId,
                                             @RequestParam(defaultValue = "PFMEA") String type,
                                             @Valid @RequestBody FmeaAiNodeApplyRequest request) {
        return R.ok(fmeaAiService.applyNodes(projectId, type, request));
    }

    /** 工序失效模式的 4M 原因推荐（只预览，不写库）。 */
    @PostMapping("/causes")
    @SaCheckPermission("fmea.edit")
    public R<FmeaAiCauseDraft> inferCauses(@RequestParam Long projectId,
                                           @RequestParam(defaultValue = "PFMEA") String type,
                                           @Valid @RequestBody FmeaAiCauseApplySource body) {
        return R.ok(fmeaAiService.inferCauseCandidates(projectId, type,
                body.structureId(), body.sourceRowId()));
    }

    /** 采纳 AI 原因：写入要素失效 + 建立 FC 引用，同一事务。 */
    @PostMapping("/causes/apply")
    @SaCheckPermission("fmea.edit")
    public R<Map<String, Object>> applyCauses(@RequestParam Long projectId,
                                              @RequestParam(defaultValue = "PFMEA") String type,
                                              @Valid @RequestBody FmeaAiCauseApplyRequest request) {
        return R.ok(fmeaAiService.applyCauseReferences(projectId, type, request));
    }

    public record FmeaAiCauseApplySource(
            @jakarta.validation.constraints.NotNull Long structureId,
            @jakarta.validation.constraints.NotNull Long sourceRowId
    ) {
    }

    /* ------------------ 结构层：工序 / 要素 / 下级 ------------------ */

    @PostMapping("/structures")
    @SaCheckPermission("fmea.edit")
    public R<FmeaAiStructureDraft> inferStructures(@RequestParam Long projectId,
                                                   @RequestParam(defaultValue = "PFMEA") String type,
                                                   @Valid @RequestBody FmeaAiStructureRequest request) {
        return R.ok(fmeaAiService.inferStructures(projectId, type, request));
    }

    @PostMapping("/structures/apply")
    @SaCheckPermission("fmea.edit")
    public R<Map<String, Object>> applyStructures(
            @RequestParam Long projectId,
            @RequestParam(defaultValue = "PFMEA") String type,
            @Valid @RequestBody FmeaAiStructureApplyRequest request) {
        return R.ok(fmeaAiService.applyStructures(projectId, type, request));
    }

    /* ------------------ 功能 / 特性 ------------------ */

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

    /** 只采纳功能/特性：不创建失效行。 */
    @PostMapping("/layers/profile")
    @SaCheckPermission("fmea.edit")
    public R<Map<String, Object>> applyProfile(@RequestParam Long projectId,
                                               @RequestParam(defaultValue = "PFMEA") String type,
                                               @Valid @RequestBody FmeaAiProfileRequest request) {
        return R.ok(fmeaAiService.applyProfile(projectId, type, request));
    }

    /**
     * 画布轻量菜单：一次调用完成“生成 + 事务写入”。
     *
     * <p>复用单类型节点 / 结构层 / 功能特性三套生成能力；写入语义由
     * {@code applyAiInlineNodes} 保证空字段回填、否则复制新增行。</p>
     */
    @PostMapping("/inline")
    @SaCheckPermission("fmea.edit")
    public R<FmeaAiInlineResult> inline(@RequestParam Long projectId,
                                        @RequestParam(defaultValue = "PFMEA") String type,
                                        @Valid @RequestBody FmeaAiInlineRequest request) {
        return R.ok(fmeaAiService.inline(projectId, type, request));
    }
}
