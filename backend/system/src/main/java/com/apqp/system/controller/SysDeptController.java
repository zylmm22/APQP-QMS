package com.apqp.system.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.apqp.common.core.R;
import com.apqp.system.dto.DeptNode;
import com.apqp.system.entity.SysDept;
import com.apqp.system.service.SysDeptService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/system/depts")
@RequiredArgsConstructor
@SaCheckPermission("user.manage")
public class SysDeptController {

    private final SysDeptService deptService;

    /** 平级部门列表；保留 /tree 路径以兼容既有前端调用。 */
    @GetMapping({"/tree", "/list"})
    public R<List<DeptNode>> list() {
        return R.ok(deptService.list());
    }

    @PostMapping
    public R<Long> create(@RequestBody SysDept dept) {
        dept.setId(null);
        return R.ok(deptService.save(dept));
    }

    @PutMapping("/{id}")
    public R<Long> update(@PathVariable Long id, @RequestBody SysDept dept) {
        dept.setId(id);
        return R.ok(deptService.save(dept));
    }

    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        deptService.delete(id);
        return R.ok();
    }
}
