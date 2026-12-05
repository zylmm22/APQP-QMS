package com.apqp.tools.ppap.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.core.R;
import com.apqp.tools.ppap.dto.PackageResult;
import com.apqp.tools.ppap.dto.PpapView;
import com.apqp.tools.ppap.service.PpapService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Map;

@RestController
@RequestMapping("/api/ppap")
@RequiredArgsConstructor
public class PpapController {

    private static final MediaType XLSX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final PpapService ppapService;

    @GetMapping
    public R<PpapView> view(@RequestParam Long projectId) {
        return R.ok(ppapService.view(projectId));
    }

    /** 导出前门禁状态：前置阶段交付物是否全部批准归档。 */
    @GetMapping("/gate")
    public R<PpapService.GateState> gate(@RequestParam Long projectId) {
        return R.ok(ppapService.gate(projectId));
    }

    @PutMapping("/submission")
    @SaCheckPermission("ppap.edit")
    public R<Void> updateLevel(@RequestParam Long projectId, @RequestBody Map<String, Integer> body) {
        ppapService.updateLevel(projectId, body.get("level"));
        return R.ok();
    }

    @PutMapping("/elements/{id}")
    @SaCheckPermission("ppap.edit")
    public R<Void> updateElement(@PathVariable Long id, @RequestBody Map<String, String> body) {
        ppapService.updateElement(id, body.get("status"), body.get("evidence"), body.get("note"));
        return R.ok();
    }

    @PostMapping("/submit")
    @SaCheckPermission("ppap.approve")
    public R<Void> submit(@RequestParam Long projectId) {
        ppapService.submit(projectId, operator());
        return R.ok();
    }

    /** 打包：返回清单与哈希；同时在同一请求里生成 ZIP（下方接口下载）。 */
    @PostMapping("/package")
    @SaCheckPermission("ppap.edit")
    public R<PackageResult> packageZip(@RequestParam Long projectId) {
        return R.ok(ppapService.buildPackage(projectId, operator()).result());
    }

    /** 打包并直接下载 ZIP。 */
    @GetMapping("/package/download")
    @SaCheckPermission("ppap.edit")
    public ResponseEntity<byte[]> download(@RequestParam Long projectId) {
        PpapService.PackageBuild build = ppapService.buildPackage(projectId, operator());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(build.result().zipName(), StandardCharsets.UTF_8)
                                .build().toString())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(build.zipBytes());
    }

    /** 单独导出控制计划 xlsx。 */
    @GetMapping("/export/cp")
    public ResponseEntity<byte[]> exportCp(@RequestParam Long projectId,
                                          @RequestParam(defaultValue = "PRE_LAUNCH") String stage) {
        byte[] bytes = ppapService.exportControlPlan(projectId, stage);
        return attachment(bytes, "控制计划_" + stage + ".xlsx");
    }

    /** 单独导出 FMEA xlsx。 */
    @GetMapping("/export/fmea")
    public ResponseEntity<byte[]> exportFmea(@RequestParam Long projectId,
                                            @RequestParam(defaultValue = "PFMEA") String type) {
        byte[] bytes = ppapService.exportFmea(projectId, type);
        return attachment(bytes, type + ".xlsx");
    }

    private ResponseEntity<byte[]> attachment(byte[] bytes, String name) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(name, StandardCharsets.UTF_8)
                                .build().toString())
                .contentType(XLSX)
                .body(bytes);
    }

    private String operator() {
        Object username = StpUtil.getSession().get("username");
        return username == null ? StpUtil.getLoginIdAsString() : username.toString();
    }
}
