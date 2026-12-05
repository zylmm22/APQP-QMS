package com.apqp.tools.apqp.controller;

import com.apqp.common.core.R;
import com.apqp.tools.apqp.service.PermissionCatalogService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 权限点目录：中文标签 + 按交付物细化。 */
@RestController
@RequestMapping("/api/permissions")
@RequiredArgsConstructor
public class PermissionCatalogController {

    private final PermissionCatalogService catalogService;

    @GetMapping
    public R<List<PermissionCatalogService.Group>> catalog() {
        return R.ok(catalogService.catalog());
    }

    @GetMapping("/labels")
    public R<Map<String, String>> labels() {
        return R.ok(catalogService.labels());
    }
}
