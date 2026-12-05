package com.apqp.tools.spc.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.core.R;
import com.apqp.tools.msa.GrrAnovaCalculator;
import com.apqp.tools.msa.GrrCalculator;
import com.apqp.tools.spc.AttributeCalculator;
import com.apqp.tools.spc.SpcCalculator;
import com.apqp.tools.spc.entity.MsaStudy;
import com.apqp.tools.spc.entity.SpcMeasurement;
import com.apqp.tools.spc.entity.SpcSubgroup;
import com.apqp.tools.spc.export.SpcAnalyzeExportService;
import com.apqp.tools.spc.export.SpcExportService;
import com.apqp.tools.spc.service.MsaService;
import com.apqp.tools.spc.service.SpcAnalyzeService;
import com.apqp.tools.spc.service.SpcService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** SPC 与 MSA 接口。 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class QualityToolController {

    private final SpcService spcService;
    private final SpcAnalyzeService spcAnalyzeService;
    private final SpcExportService spcExportService;
    private final SpcAnalyzeExportService spcAnalyzeExportService;
    private final MsaService msaService;
    private final com.apqp.tools.msa.export.MsaExportService msaExportService;

    /* ------------------------------ SPC ------------------------------ */

    public record SubgroupImport(List<String> labels, List<List<BigDecimal>> data) {
    }

    @GetMapping("/spc/measurements")
    public R<List<SpcMeasurement>> measurements(@RequestParam Long projectId) {
        return R.ok(spcService.measurements(projectId));
    }

    @GetMapping("/spc/summary")
    public R<List<Map<String, Object>>> summary(@RequestParam Long projectId) {
        return R.ok(spcService.summary(projectId));
    }

    /** 从已发布的控制计划同步监控项；草稿 CP 不允许同步。 */
    @PostMapping("/spc/sync-control-plan")
    @SaCheckPermission("spc.edit")
    public R<Map<String, Object>> syncControlPlan(@RequestParam Long projectId,
                                                  @RequestParam(defaultValue = "XBAR-R") String chartType) {
        return R.ok(spcService.syncFromControlPlan(projectId, chartType));
    }

    @PostMapping("/spc/measurements")
    @SaCheckPermission("spc.edit")
    public R<Long> createMeasurement(@RequestParam Long projectId, @RequestBody SpcMeasurement payload) {
        return R.ok(spcService.createMeasurement(projectId, payload));
    }

    /** 修改监控项：规格限 / 控制图类型 / 目标 Cpk / 分辨率 / 显示位数。 */
    @PutMapping("/spc/measurements/{id}")
    @SaCheckPermission("spc.edit")
    public R<Void> updateMeasurement(@PathVariable Long id, @RequestBody SpcMeasurement payload) {
        spcService.updateMeasurement(id, payload);
        return R.ok();
    }

    @GetMapping("/spc/{id}/subgroups")
    public R<List<SpcSubgroup>> subgroups(@PathVariable Long id) {
        return R.ok(spcService.subgroups(id));
    }

    /** 控制图与能力指数：服务端 BigDecimal 计算，前端只渲染。 */
    @GetMapping("/spc/{id}/compute")
    public R<SpcCalculator.Result> compute(@PathVariable Long id) {
        return R.ok(spcService.compute(id));
    }

    /** 计数型控制图（P / NP / C / U）：子组值 = [不合格数, 样本量]。 */
    @GetMapping("/spc/{id}/compute-attribute")
    public R<AttributeCalculator.Result> computeAttribute(@PathVariable Long id) {
        return R.ok(spcService.computeAttribute(id));
    }

    @PostMapping("/spc/{id}/subgroups")
    @SaCheckPermission("spc.edit")
    public R<Integer> importSubgroups(@PathVariable Long id, @RequestBody SubgroupImport body) {
        return R.ok(spcService.importSubgroups(id, body.data(), body.labels()));
    }

    /** SPC 报告导出：Word / Excel，A4 纵向归档。 */
    @GetMapping("/spc/{id}/export")
    public ResponseEntity<byte[]> export(@PathVariable Long id,
                                         @RequestParam(defaultValue = "docx") String format) {
        SpcExportService.ExportedFile file = spcExportService.export(id, format);
        String encoded = java.net.URLEncoder.encode(file.filename(),
                java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .contentType(org.springframework.http.MediaType.parseMediaType(file.contentType()))
                .body(file.bytes());
    }

    /**
     * SPC 临时分析：上传 Excel 直接计算，不落库。
     *
     * <p>计量型每行一个子组；计数型每行「不合格数, 样本量」。</p>
     */
    @PostMapping("/spc/analyze")
    public R<SpcAnalyzeService.Result> analyze(
            @RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "XBAR-R") String chartType,
            @RequestParam(defaultValue = "true") boolean hasHeader,
            @RequestParam(required = false) BigDecimal lsl,
            @RequestParam(required = false) BigDecimal usl,
            @RequestParam(required = false) BigDecimal cpkTarget,
            @RequestParam(required = false) Integer sampleSize,
            @RequestParam(required = false) BigDecimal targetRate,
            @RequestParam(required = false) Integer ruleMask) {
        return R.ok(spcAnalyzeService.analyze(file, chartType, hasHeader, lsl, usl,
                cpkTarget, sampleSize, targetRate, ruleMask));
    }

    /**
     * SPC 临时模拟：生成样本并直接计算，不落库、不接收监控项 ID。
     *
     * <p>结果标记为 SIMULATED，仅供演示计算过程；正式监控项只能用实际数据录入。</p>
     */
    @PostMapping("/spc/analyze/simulate")
    public R<SpcAnalyzeService.Result> analyzeSimulate(
            @RequestBody SpcAnalyzeService.SimulateRequest request) {
        return R.ok(spcAnalyzeService.simulate(request));
    }

    /**
     * 临时分析导出：前端把内存中的参数、全部子组与控制图截图 POST 过来，
     * 这里直接生成 .xlsx 流式返回，<b>不落库</b>。
     */
    @PostMapping("/spc/analyze/export")
    public ResponseEntity<byte[]> exportAnalyze(
            @RequestBody SpcAnalyzeExportService.Request request) {
        return download(spcAnalyzeExportService.export(request));
    }

    /* ------------------------------ MSA ------------------------------ */

    public record GrrRequest(
            String code,
            String gaugeName,
            String gaugeCode,
            String charName,
            BigDecimal tolerance,
            Long gaugeId,
            /** XR（均值-极差，默认）或 ANOVA（方差分析，AIAG 第四版推荐）。 */
            String method,
            List<List<List<BigDecimal>>> data
    ) {
    }

    @GetMapping("/msa/studies")
    public R<List<MsaStudy>> studies(@RequestParam Long projectId) {
        return R.ok(msaService.studies(projectId));
    }

    @GetMapping("/msa/studies/{id}")
    public R<MsaStudy> study(@PathVariable Long id) {
        return R.ok(msaService.study(id));
    }

    @PostMapping("/msa/studies")
    @SaCheckPermission("msa.edit")
    public R<MsaStudy> runGrr(@RequestParam Long projectId, @RequestBody GrrRequest request) {
        return R.ok(msaService.runGrr(projectId, request.code(), request.gaugeName(),
                request.gaugeCode(), request.charName(), request.tolerance(),
                request.gaugeId(), request.method(), request.data(), operator()));
    }

    /** 只用算法重算不落库，供前端实时预览。 */
    @PostMapping("/msa/preview")
    public R<GrrCalculator.Result> preview(@RequestBody GrrRequest request) {
        return R.ok(msaService.runPreview(request.data(), request.tolerance()));
    }

    /** ANOVA 方差分析：返回完整平方和 / 均方 / 方差分量表。 */
    @PostMapping("/msa/preview/anova")
    public R<GrrAnovaCalculator.Result> previewAnova(@RequestBody GrrRequest request) {
        return R.ok(msaService.previewAnova(request.data(), request.tolerance()));
    }

    /** 按「基准值 + 公差 + 目标 %GRR」生成演示数据；不落库，前端填进录入网格。 */
    @PostMapping("/msa/demo")
    public R<List<List<List<java.math.BigDecimal>>>> demo(@RequestBody DemoRequest request) {
        return R.ok(msaService.demoBySpec(
                request.partBase() == null ? 100.0 : request.partBase(),
                request.tolerance() == null ? 0.2 : request.tolerance(),
                request.targetPctGrr() == null ? 10.0 : request.targetPctGrr(),
                request.parts() == null ? 10 : request.parts(),
                request.operators() == null ? 3 : request.operators(),
                request.trials() == null ? 3 : request.trials(),
                request.seed() == null ? System.nanoTime() : request.seed()));
    }

    public record DemoRequest(Double partBase, Double tolerance, Double targetPctGrr,
                              Integer parts, Integer operators, Integer trials, Long seed) {
    }

    @GetMapping("/msa/studies/{id}/recompute")
    public R<GrrCalculator.Result> recompute(@PathVariable Long id) {
        return R.ok(msaService.recompute(id));
    }

    /** GR&amp;R 研究报告：Word / Excel（A4 纵向归档，含统计图与签批栏）。 */
    @GetMapping("/msa/studies/{id}/export")
    public ResponseEntity<byte[]> exportStudy(@PathVariable Long id,
                                              @RequestParam(defaultValue = "docx") String format) {
        return download(msaExportService.exportStudy(id, format));
    }

    /** 公司级 MSA 计划导出：签批栏 + 1–12 月打点矩阵。 */
    @GetMapping("/msa/plans/export")
    @SaCheckPermission(value = {"msa.edit", "msa.assess", "msa.void"}, mode = cn.dev33.satoken.annotation.SaMode.OR)
    public ResponseEntity<byte[]> exportPlans(@RequestParam(defaultValue = "docx") String format) {
        return download(msaExportService.exportPlans(format));
    }

    private ResponseEntity<byte[]> download(com.apqp.tools.spc.export.SpcExportService.ExportedFile file) {
        String encoded = java.net.URLEncoder.encode(file.filename(),
                java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .contentType(org.springframework.http.MediaType.parseMediaType(file.contentType()))
                .body(file.bytes());
    }

    @DeleteMapping("/msa/studies/{id}")
    @SaCheckPermission("msa.edit")
    public R<Void> deleteStudy(@PathVariable Long id) {
        msaService.delete(id);
        return R.ok();
    }

    private String operator() {
        Object username = StpUtil.getSession().get("username");
        return username == null ? StpUtil.getLoginIdAsString() : username.toString();
    }
}
