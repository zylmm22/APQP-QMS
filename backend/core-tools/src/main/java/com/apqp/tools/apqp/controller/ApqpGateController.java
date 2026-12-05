package com.apqp.tools.apqp.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.core.R;
import com.apqp.tools.apqp.dto.DeliverableSaveRequest;
import com.apqp.tools.apqp.dto.GateReviewRequest;
import com.apqp.tools.apqp.dto.ProjectOverview;
import com.apqp.tools.apqp.dto.StageView;
import com.apqp.tools.apqp.service.ApqpGateService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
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
@RequestMapping("/api/apqp")
@RequiredArgsConstructor
public class ApqpGateController {

    private final ApqpGateService gateService;

    @GetMapping("/projects/{projectId}/overview")
    public R<ProjectOverview> overview(@PathVariable Long projectId) {
        return R.ok(gateService.overview(projectId));
    }

    @GetMapping("/projects/{projectId}/stages")
    public R<List<StageView>> stages(@PathVariable Long projectId) {
        return R.ok(gateService.stages(projectId));
    }

    /** 交付物详情：附表单模板，前端据此渲染。 */
    @GetMapping("/deliverables/{id}")
    public R<Map<String, Object>> deliverableDetail(@PathVariable Long id) {
        return R.ok(gateService.deliverableDetail(id));
    }

    /** 全部表单模板索引（含字段与表格定义）。 */
    @GetMapping("/forms")
    public R<List<com.apqp.tools.apqp.dto.FormSchema>> forms() {
        return R.ok(gateService.formSchemas());
    }

    /**
     * 导出交付物为 Word / Excel，供纸质归档。
     * format 取 docx（默认）或 xlsx。
     */
    @GetMapping("/deliverables/{id}/export")
    public ResponseEntity<byte[]> export(@PathVariable Long id,
                                         @RequestParam(defaultValue = "docx") String format) {
        var file = gateService.export(id, format);
        String encoded = java.net.URLEncoder.encode(file.filename(), java.nio.charset.StandardCharsets.UTF_8)
                .replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename*=UTF-8''" + encoded)
                .contentType(org.springframework.http.MediaType.parseMediaType(file.contentType()))
                .body(file.bytes());
    }

    /** 交付物级权限：doc.<编号>.edit 或粗粒度 doc.edit 任一命中。 */
    @PutMapping("/deliverables/{id}")
    public R<Void> updateDeliverable(@PathVariable Long id,
                                     @RequestBody DeliverableSaveRequest request) {
        gateService.updateDeliverable(id, request, operator());
        return R.ok();
    }

    @PostMapping("/deliverables/{id}/submit")
    public R<Void> submit(@PathVariable Long id) {
        gateService.submit(id, operator());
        return R.ok();
    }

    @PostMapping("/deliverables/{id}/approve")
    public R<Void> approve(@PathVariable Long id) {
        gateService.approve(id, operator());
        return R.ok();
    }

    @PostMapping("/deliverables/{id}/reject")
    public R<Void> reject(@PathVariable Long id, @RequestBody Map<String, String> body) {
        gateService.reject(id, body.get("reason"), operator());
        return R.ok();
    }

    /** 门径评审：必选交付物未全部批准时返回 400，并列出阻塞项。 */
    @PostMapping("/stages/{stageId}/review")
    @SaCheckPermission("gate.decide")
    public R<StageView> review(@PathVariable Long stageId,
                               @Valid @RequestBody GateReviewRequest request) {
        return R.ok(gateService.reviewGate(stageId, request.decision(), request.comment(), operator()));
    }

    private String operator() {
        Object username = StpUtil.getSession().get("username");
        return username == null ? StpUtil.getLoginIdAsString() : username.toString();
    }
}
