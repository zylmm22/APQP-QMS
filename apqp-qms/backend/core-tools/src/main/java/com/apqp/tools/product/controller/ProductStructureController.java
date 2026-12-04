package com.apqp.tools.product.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.apqp.common.core.R;
import com.apqp.tools.product.dto.ProductNodeSaveRequest;
import com.apqp.tools.product.dto.ProductNodeView;
import com.apqp.tools.product.dto.ProductStructureBulkRequest;
import com.apqp.tools.product.entity.BizProductNode;
import com.apqp.tools.product.entity.BizProductStructureImage;
import com.apqp.tools.product.service.ProductStructureService;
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
@RequestMapping("/api/product")
@RequiredArgsConstructor
public class ProductStructureController {

    private final ProductStructureService structureService;

    @GetMapping("/tree")
    public R<List<ProductNodeView>> tree(@RequestParam Long projectId) {
        return R.ok(structureService.tree(projectId));
    }

    @GetMapping("/image")
    public R<BizProductStructureImage> image(@RequestParam Long projectId) {
        return R.ok(structureService.image(projectId));
    }

    @PutMapping("/image")
    @SaCheckPermission("bom.edit")
    public R<Void> saveImage(@RequestParam Long projectId, @RequestBody ImageSaveRequest request) {
        structureService.saveImage(projectId, request.imageData(), request.width(), request.height());
        return R.ok();
    }

    @DeleteMapping("/image")
    @SaCheckPermission("bom.edit")
    public R<Void> clearImage(@RequestParam Long projectId) {
        structureService.clearImage(projectId);
        return R.ok();
    }

    @GetMapping("/nodes/{id}")
    public R<BizProductNode> detail(@PathVariable Long id) {
        return R.ok(structureService.get(id));
    }

    @PostMapping("/nodes")
    @SaCheckPermission("bom.edit")
    public R<Long> create(@Valid @RequestBody ProductNodeSaveRequest request) {
        return R.ok(structureService.create(request));
    }

    @PostMapping("/nodes/bulk")
    @SaCheckPermission("bom.edit")
    public R<java.util.Map<String, Object>> createBulk(
            @Valid @RequestBody ProductStructureBulkRequest request,
            @RequestParam(defaultValue = "false") boolean replaceExisting) {
        return R.ok(structureService.createBulk(request, replaceExisting));
    }

    @PutMapping("/nodes/{id}")
    @SaCheckPermission("bom.edit")
    public R<Void> update(@PathVariable Long id, @Valid @RequestBody ProductNodeSaveRequest request) {
        structureService.update(id, request);
        return R.ok();
    }

    @DeleteMapping("/nodes/{id}")
    @SaCheckPermission("bom.edit")
    public R<Void> delete(@PathVariable Long id) {
        structureService.delete(id);
        return R.ok();
    }

    public record ImageSaveRequest(String imageData, Integer width, Integer height) {
    }
}
