package com.apqp.tools.migration.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.apqp.common.core.R;
import com.apqp.tools.migration.dto.ImportReport;
import com.apqp.tools.migration.dto.RegressionReport;
import com.apqp.tools.migration.service.LegacyMigrationService;
import com.apqp.tools.migration.service.RegressionService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Phase 7：旧库迁移与精度回归。
 *
 * <p>迁移：先跑 {@code node .migration/extract-legacy.js} 导出 JSON，再调用本接口导入（幂等）。</p>
 */
@RestController
@Profile("!prod")
@RequestMapping("/api/migration")
@RequiredArgsConstructor
public class MigrationController {

    private final LegacyMigrationService migrationService;
    private final RegressionService regressionService;

    @PostMapping("/import")
    @SaCheckPermission("project.manage")
    public R<ImportReport> importLegacy() {
        return R.ok(migrationService.importAll());
    }

    @GetMapping("/regression")
    @SaCheckPermission("project.manage")
    public R<RegressionReport> regression() {
        return R.ok(regressionService.run());
    }
}
