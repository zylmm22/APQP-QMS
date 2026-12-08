package com.apqp.tools.fmea.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.core.R;
import com.apqp.common.core.PageResult;
import com.apqp.tools.fmea.dto.AnalysisNodeSaveRequest;
import com.apqp.tools.fmea.dto.CharacteristicLibraryRequest;
import com.apqp.tools.fmea.dto.CharacteristicSaveRequest;
import com.apqp.tools.fmea.dto.FmeaCanvas;
import com.apqp.tools.fmea.dto.FmeaPlanRequest;
import com.apqp.tools.fmea.dto.FmeaReferenceCandidateView;
import com.apqp.tools.fmea.dto.FmeaReferenceCreateRequest;
import com.apqp.tools.fmea.dto.FmeaRelationLinkRequest;
import com.apqp.tools.fmea.dto.FmeaRelationLinkView;
import com.apqp.tools.fmea.dto.FmeaRowLinkView;
import com.apqp.tools.fmea.dto.FmeaRowSaveRequest;
import com.apqp.tools.fmea.dto.StructureSaveRequest;
import com.apqp.tools.fmea.service.FmeaReferenceService;
import com.apqp.tools.fmea.service.FmeaRelationService;
import com.apqp.tools.fmea.service.FmeaService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;
import java.util.List;

@RestController
@RequestMapping("/api/fmea")
@RequiredArgsConstructor
public class FmeaController {

    private final FmeaService fmeaService;
    private final FmeaReferenceService fmeaReferenceService;
    private final FmeaRelationService fmeaRelationService;
    private final com.apqp.tools.fmea.export.FmeaExportService fmeaExportService;

    @GetMapping
    public R<FmeaCanvas> canvas(@RequestParam Long projectId,
                                @RequestParam(defaultValue = "PFMEA") String type) {
        return R.ok(fmeaService.canvas(projectId, type));
    }

    /** 第 1 步「规划和准备」与第 7 步「结果文件」。 */
    @PutMapping("/plan")
    @SaCheckPermission("fmea.edit")
    public R<Void> updatePlan(@RequestParam Long projectId,
                              @RequestParam(defaultValue = "PFMEA") String type,
                              @RequestBody FmeaPlanRequest request) {
        fmeaService.updatePlan(projectId, type, request);
        return R.ok();
    }

    /** DFMEA 结构图（data URL）；没上传时返回 null。 */
    @GetMapping("/structure-image")
    public R<String> structureImage(@RequestParam Long projectId,
                                    @RequestParam(defaultValue = "DFMEA") String type) {
        return R.ok(fmeaService.structureImage(projectId, type));
    }

    @PutMapping("/structure-image")
    @SaCheckPermission("fmea.edit")
    public R<Void> saveStructureImage(@RequestParam Long projectId,
                                      @RequestParam(defaultValue = "DFMEA") String type,
                                      @RequestBody Map<String, String> body) {
        fmeaService.saveStructureImage(projectId, type, body.get("imageData"));
        return R.ok();
    }

    /* ---------------- 失效网引用 ---------------- */

    /** 添加失效原因 / 失效后果弹窗的候选列表。 */
    @GetMapping("/references/candidates")
    public R<List<FmeaReferenceCandidateView>> referenceCandidates(
            @RequestParam Long projectId,
            @RequestParam(defaultValue = "PFMEA") String type,
            @RequestParam Long sourceRowId,
            @RequestParam String scope) {
        return R.ok(fmeaReferenceService.candidates(projectId, type, sourceRowId, scope));
    }

    @PostMapping("/references")
    @SaCheckPermission("fmea.edit")
    public R<List<FmeaRowLinkView>> createReferences(
            @RequestParam Long projectId,
            @RequestParam(defaultValue = "PFMEA") String type,
            @Valid @RequestBody FmeaReferenceCreateRequest request) {
        return R.ok(fmeaReferenceService.createLinks(projectId, type, request));
    }

    @DeleteMapping("/references/{id}")
    @SaCheckPermission("fmea.edit")
    public R<Void> deleteReference(@PathVariable Long id) {
        fmeaReferenceService.deleteLink(id);
        return R.ok();
    }

    /* ---------------- 关系树：功能网 / 失效网关联 ---------------- */

    @GetMapping("/relations")
    public R<List<FmeaRelationLinkView>> relations(@RequestParam Long projectId,
                                                   @RequestParam(defaultValue = "PFMEA") String type) {
        return R.ok(fmeaRelationService.list(projectId, type));
    }

    @PostMapping("/relations")
    @SaCheckPermission("fmea.edit")
    public R<FmeaRelationLinkView> createRelation(
            @RequestParam Long projectId,
            @RequestParam(defaultValue = "PFMEA") String type,
            @RequestBody FmeaRelationLinkRequest request) {
        return R.ok(fmeaRelationService.create(projectId, type, request));
    }

    @DeleteMapping("/relations/{id}")
    @SaCheckPermission("fmea.edit")
    public R<Void> deleteRelation(@PathVariable Long id) {
        fmeaRelationService.delete(id);
        return R.ok();
    }

    /* ---------------- 结构树 ---------------- */

    /** PFMEA ← PFD 一键映射：把过程流程图的工序搬成过程项/过程步骤。 */
    @PostMapping("/structures/from-pfd")
    @SaCheckPermission("fmea.edit")
    public R<Map<String, Object>> structureFromPfd(@RequestParam Long projectId,
                                                   @RequestParam Long flowId,
                                                   @RequestParam(defaultValue = "SYNC") String syncMode) {
        return R.ok(fmeaService.structureFromPfd(projectId, "PFMEA", flowId, syncMode));
    }

    @GetMapping("/structures/from-pfd/preview")
    public R<Map<String, Object>> previewStructureFromPfd(@RequestParam Long projectId,
                                                          @RequestParam Long flowId) {
        return R.ok(fmeaService.previewStructureFromPfd(projectId, "PFMEA", flowId));
    }

    /** DFMEA ← 产品结构树引用，按 productNodeId 幂等补齐。 */
    @PostMapping("/structures/from-product-tree")
    @SaCheckPermission("fmea.edit")
    public R<Map<String, Object>> structureFromProductTree(
            @RequestParam Long projectId) {
        return R.ok(fmeaService.structureFromProductTree(projectId, "DFMEA"));
    }

    /** AI 识别结果确认后批量建结构树（父节点按 parentIndex 自动串好）。 */
    @PostMapping("/structures/bulk")
    @SaCheckPermission("fmea.edit")
    public R<Map<String, Object>> createStructuresBulk(
            @RequestParam Long projectId,
            @RequestParam(defaultValue = "DFMEA") String type,
            @Valid @RequestBody com.apqp.tools.fmea.dto.StructureBulkRequest request) {
        return R.ok(fmeaService.createStructuresBulk(projectId, type, request));
    }

    @PostMapping("/structures")
    @SaCheckPermission("fmea.edit")
    public R<Long> createStructure(@RequestParam Long projectId,
                                   @RequestParam(defaultValue = "PFMEA") String type,
                                   @Valid @RequestBody StructureSaveRequest request) {
        return R.ok(fmeaService.createStructure(projectId, type, request));
    }

    @PutMapping("/structures/{id}")
    @SaCheckPermission("fmea.edit")
    public R<Void> updateStructure(@PathVariable Long id, @Valid @RequestBody StructureSaveRequest request) {
        fmeaService.updateStructure(id, request);
        return R.ok();
    }

    @DeleteMapping("/structures/{id}")
    @SaCheckPermission("fmea.edit")
    public R<Void> deleteStructure(@PathVariable Long id) {
        fmeaService.deleteStructure(id);
        return R.ok();
    }

    /* ---------------- 特性库与特性节点 ---------------- */

    @GetMapping("/characteristic-library")
    public R<PageResult<com.apqp.tools.fmea.entity.FmeaCharacteristicLibrary>> characteristicLibrary(
            @RequestParam(required = false) Long projectId,
            @RequestParam(defaultValue = "PRODUCT") String scopeType,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size,
            @RequestParam(defaultValue = "false") boolean allSources) {
        return R.ok(fmeaService.characteristicLibrary(
                projectId, scopeType, category, keyword, page, size, allSources));
    }

    @PostMapping("/characteristic-library")
    @SaCheckPermission(value = {"fmea.edit", "dict.edit"}, mode = SaMode.OR)
    public R<Long> createCharacteristicLibrary(
            @RequestParam(required = false) Long projectId,
            @Valid @RequestBody CharacteristicLibraryRequest request) {
        return R.ok(fmeaService.createCharacteristicLibrary(projectId, request));
    }

    @PutMapping("/characteristic-library/{id}")
    @SaCheckPermission(value = {"fmea.edit", "dict.edit"}, mode = SaMode.OR)
    public R<Void> updateCharacteristicLibrary(
            @PathVariable Long id,
            @Valid @RequestBody CharacteristicLibraryRequest request) {
        fmeaService.updateCharacteristicLibrary(id, request);
        return R.ok();
    }

    @DeleteMapping("/characteristic-library/{id}")
    @SaCheckPermission(value = {"fmea.edit", "dict.edit"}, mode = SaMode.OR)
    public R<Void> deleteCharacteristicLibrary(@PathVariable Long id) {
        fmeaService.deleteCharacteristicLibrary(id);
        return R.ok();
    }

    @PostMapping("/structures/{structureId}/characteristics")
    @SaCheckPermission("fmea.edit")
    public R<Integer> addCharacteristics(@PathVariable Long structureId,
                                         @Valid @RequestBody List<CharacteristicSaveRequest> requests) {
        return R.ok(fmeaService.addCharacteristics(structureId, requests));
    }

    @PutMapping("/characteristics/{id}")
    @SaCheckPermission("fmea.edit")
    public R<Void> updateCharacteristic(@PathVariable Long id,
                                        @Valid @RequestBody CharacteristicSaveRequest request) {
        fmeaService.updateCharacteristic(id, request);
        return R.ok();
    }

    @DeleteMapping("/characteristics/{id}")
    @SaCheckPermission("fmea.edit")
    public R<Void> deleteCharacteristic(@PathVariable Long id) {
        fmeaService.deleteCharacteristic(id);
        return R.ok();
    }

    /* ---------------- 独立分析节点 ---------------- */

    @PostMapping("/analysis-nodes")
    @SaCheckPermission("fmea.edit")
    public R<Long> createAnalysisNode(@RequestBody AnalysisNodeSaveRequest request) {
        return R.ok(fmeaService.createAnalysisNode(request));
    }

    @PutMapping("/analysis-nodes/{id}")
    @SaCheckPermission("fmea.edit")
    public R<Void> updateAnalysisNode(@PathVariable Long id,
                                       @RequestBody AnalysisNodeSaveRequest request) {
        fmeaService.updateAnalysisNode(id, request);
        return R.ok();
    }

    /* ---------------- 分析行 ---------------- */

    @PostMapping("/rows")
    @SaCheckPermission("fmea.edit")
    public R<Long> createRow(@RequestParam Long projectId,
                             @RequestParam(defaultValue = "PFMEA") String type,
                             @Valid @RequestBody FmeaRowSaveRequest request) {
        return R.ok(fmeaService.createRow(projectId, type, request));
    }

    /** AI 候选确认后批量保存；服务端重算 AP 并标记来源。 */
    @PostMapping("/rows/bulk")
    @SaCheckPermission("fmea.edit")
    public R<Map<String, Object>> createRowsBulk(
            @RequestParam Long projectId,
            @RequestParam(defaultValue = "PFMEA") String type,
            @Valid @RequestBody com.apqp.tools.fmea.dto.FmeaRowBulkRequest request) {
        return R.ok(fmeaService.createRowsBulk(projectId, type, request));
    }

    /** 返回服务端查表得到的 AP，前端只做预览，不作数。 */
    @PutMapping("/rows/{id}")
    @SaCheckPermission("fmea.edit")
    public R<String> updateRow(@PathVariable Long id, @Valid @RequestBody FmeaRowSaveRequest request) {
        return R.ok(fmeaService.updateRow(id, request));
    }

    @DeleteMapping("/rows/{id}")
    @SaCheckPermission("fmea.edit")
    public R<Void> deleteRow(@PathVariable Long id) {
        fmeaService.deleteRow(id);
        return R.ok();
    }

    /* ---------------- 措施 ---------------- */

    @PostMapping("/rows/{rowId}/actions")
    @SaCheckPermission("fmea.edit")
    public R<Long> addAction(@PathVariable Long rowId,
                             @RequestParam String actionType,
                             @RequestParam(required = false) String description,
                             @RequestParam(required = false)
                             @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueDate) {
        return R.ok(fmeaService.addAction(rowId, actionType, description,
                StpUtil.getLoginIdAsString(), dueDate, operator()));
    }

    @DeleteMapping("/actions/{id}")
    @SaCheckPermission("fmea.edit")
    public R<Void> deleteAction(@PathVariable Long id) {
        fmeaService.deleteAction(id);
        return R.ok();
    }

    /* ---------------- 发布 ---------------- */

    @PostMapping("/publish")
    @SaCheckPermission("fmea.approve")
    public R<Void> publish(@RequestParam Long projectId,
                           @RequestParam(defaultValue = "PFMEA") String type,
                           @RequestParam(required = false) Long pfdId) {
        fmeaService.publish(projectId, type, pfdId, operator());
        return R.ok();
    }

    @PostMapping("/withdraw")
    @SaCheckPermission("fmea.approve")
    public R<Void> withdraw(@RequestParam Long projectId,
                            @RequestParam(defaultValue = "PFMEA") String type) {
        fmeaService.withdraw(projectId, type);
        return R.ok();
    }

    /** 七步法发布前只读检查：不修改任何 FMEA 数据。 */
    @GetMapping("/completeness")
    public R<com.apqp.tools.fmea.dto.FmeaCompleteness> completeness(
            @RequestParam Long projectId,
            @RequestParam(defaultValue = "PFMEA") String type,
            @RequestParam(required = false) Long pfdId) {
        return R.ok(fmeaService.completeness(projectId, type, pfdId));
    }

    /** 七步法导出：AIAG 手册 30 列。 */
    @GetMapping("/export")
    public org.springframework.http.ResponseEntity<byte[]> export(
            @RequestParam Long projectId,
            @RequestParam(defaultValue = "PFMEA") String type) {
        String normalized = type.trim().toUpperCase();
        byte[] bytes = fmeaExportService.export(projectId, normalized);
        String filename = java.net.URLEncoder.encode(normalized + "_七步法.xlsx",
                java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
        return org.springframework.http.ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename*=UTF-8''" + filename)
                .contentType(org.springframework.http.MediaType
                        .parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(bytes);
    }

    private String operator() {
        Object username = StpUtil.getSession().get("username");
        return username == null ? StpUtil.getLoginIdAsString() : username.toString();
    }
}
