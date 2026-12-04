package com.apqp.tools.basedata.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.core.PageResult;
import com.apqp.common.core.R;
import com.apqp.tools.basedata.dto.BaseDataRequest;
import com.apqp.tools.basedata.entity.BaseDataItem;
import com.apqp.tools.basedata.service.BaseDataService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/base-data")
@RequiredArgsConstructor
public class BaseDataController {

    private final BaseDataService service;

    @GetMapping
    public R<PageResult<BaseDataItem>> list(
            @RequestParam String dataType,
            @RequestParam(required = false) Long parentId,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        return R.ok(service.list(dataType, parentId, category, keyword, page, size));
    }

    @GetMapping("/options")
    public R<List<BaseDataItem>> options(@RequestParam String category) {
        return R.ok(service.options(category));
    }

    @PostMapping
    @SaCheckPermission("dict.edit")
    public R<Long> create(@Valid @RequestBody BaseDataRequest request) {
        return R.ok(service.save(null, request, operator()));
    }

    @PutMapping("/{id}")
    @SaCheckPermission("dict.edit")
    public R<Void> update(@PathVariable Long id, @Valid @RequestBody BaseDataRequest request) {
        service.save(id, request, operator());
        return R.ok();
    }

    @DeleteMapping("/{id}")
    @SaCheckPermission("dict.edit")
    public R<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return R.ok();
    }

    @PostMapping("/batch-delete")
    @SaCheckPermission("dict.edit")
    public R<Void> batchDelete(@RequestBody List<Long> ids) {
        service.batchDelete(ids);
        return R.ok();
    }

    private String operator() {
        Object username = StpUtil.getSession().get("username");
        return username == null ? StpUtil.getLoginIdAsString() : username.toString();
    }
}
