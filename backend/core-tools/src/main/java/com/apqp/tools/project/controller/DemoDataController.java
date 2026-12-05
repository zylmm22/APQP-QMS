package com.apqp.tools.project.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.apqp.common.core.R;
import com.apqp.tools.project.service.DemoDataService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 演示数据体检与清理，仅管理员使用。 */
@RestController
@RequestMapping("/api/admin/demo-data")
@RequiredArgsConstructor
public class DemoDataController {

    private final DemoDataService demoDataService;

    public record CleanRequest(String confirmCode, Boolean dryRun, Boolean force) {
    }

    @GetMapping("/inspect")
    @SaCheckPermission("project.manage")
    public R<DemoDataService.DemoInspect> inspect() {
        return R.ok(demoDataService.inspect());
    }

    @PostMapping("/clean")
    @SaCheckPermission("project.manage")
    public R<DemoDataService.DemoCleanResult> clean(@RequestBody(required = false) CleanRequest request) {
        String confirmCode = request == null ? null : request.confirmCode();
        // 缺省按 dry-run 处理，避免误删。
        boolean dryRun = request == null || request.dryRun() == null || request.dryRun();
        boolean force = request != null && Boolean.TRUE.equals(request.force());
        return R.ok(demoDataService.clean(confirmCode, dryRun, force));
    }
}
