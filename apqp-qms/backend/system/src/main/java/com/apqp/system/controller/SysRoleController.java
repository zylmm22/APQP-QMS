package com.apqp.system.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.apqp.common.core.R;
import com.apqp.system.dto.RoleSaveRequest;
import com.apqp.system.dto.RoleView;
import com.apqp.system.service.SysRoleService;
import jakarta.validation.Valid;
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
@RequestMapping("/api/system/roles")
@RequiredArgsConstructor
@SaCheckPermission("user.manage")
public class SysRoleController {

    private final SysRoleService roleService;

    @GetMapping
    public R<List<RoleView>> list() {
        return R.ok(roleService.list());
    }

    @PostMapping
    public R<Long> create(@Valid @RequestBody RoleSaveRequest request) {
        return R.ok(roleService.save(new RoleSaveRequest(null,
                request.roleCode(), request.roleName(), request.dataScope(),
                request.sortNo(), request.status(), request.permissions())));
    }

    @PutMapping("/{id}")
    public R<Long> update(@PathVariable Long id, @Valid @RequestBody RoleSaveRequest request) {
        return R.ok(roleService.save(new RoleSaveRequest(id,
                request.roleCode(), request.roleName(), request.dataScope(),
                request.sortNo(), request.status(), request.permissions())));
    }

    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        roleService.delete(id);
        return R.ok();
    }
}
