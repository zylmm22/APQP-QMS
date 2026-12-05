package com.apqp.system.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.apqp.common.core.PageResult;
import com.apqp.common.core.R;
import com.apqp.system.dto.ResetPasswordRequest;
import com.apqp.system.dto.UserSaveRequest;
import com.apqp.system.entity.SysUser;
import com.apqp.system.service.SysUserService;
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
@RequestMapping("/api/system/users")
@RequiredArgsConstructor
public class SysUserController {

    private final SysUserService userService;

    @GetMapping
    @SaCheckPermission("user.manage")
    public R<PageResult<SysUser>> page(@RequestParam(defaultValue = "1") long page,
                                       @RequestParam(defaultValue = "20") long size,
                                       @RequestParam(required = false) String keyword,
                                       @RequestParam(required = false) Long deptId,
                                       @RequestParam(required = false) Integer status) {
        return R.ok(userService.page(page, size, keyword, deptId, status));
    }

    @GetMapping("/{id}")
    @SaCheckPermission("user.manage")
    public R<SysUser> detail(@PathVariable Long id) {
        return R.ok(userService.detail(id));
    }

    @GetMapping("/{id}/roles")
    @SaCheckPermission("user.manage")
    public R<List<Long>> roles(@PathVariable Long id) {
        return R.ok(userService.roleIdsOf(id));
    }

    @PostMapping
    @SaCheckPermission("user.manage")
    public R<Long> create(@Valid @RequestBody UserSaveRequest request) {
        return R.ok(userService.save(null, request));
    }

    @PutMapping("/{id}")
    @SaCheckPermission("user.manage")
    public R<Long> update(@PathVariable Long id, @Valid @RequestBody UserSaveRequest request) {
        return R.ok(userService.save(id, request));
    }

    @PostMapping("/{id}/reset-password")
    @SaCheckPermission("user.manage")
    public R<Void> resetPassword(@PathVariable Long id,
                                 @Valid @RequestBody ResetPasswordRequest request) {
        userService.resetPassword(id, request.password());
        return R.ok();
    }

    @DeleteMapping("/{id}")
    @SaCheckPermission("user.manage")
    public R<Void> delete(@PathVariable Long id) {
        userService.delete(id);
        return R.ok();
    }
}
