package com.apqp.system.service;

import com.apqp.system.entity.SysRole;
import com.apqp.system.entity.SysRolePermission;
import com.apqp.system.entity.SysUserRole;
import com.apqp.system.mapper.SysRoleMapper;
import com.apqp.system.mapper.SysRolePermissionMapper;
import com.apqp.system.mapper.SysUserRoleMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 权限点与角色解析。
 *
 * <p>权限点命名沿用旧系统（如 {@code fmea.edit}、{@code cp.approve}），
 * 便于旧库数据平滑迁移；admin 角色返回通配符 {@code *}。</p>
 */
@Service
@RequiredArgsConstructor
public class PermissionService {

    private final SysUserRoleMapper userRoleMapper;
    private final SysRoleMapper roleMapper;
    private final SysRolePermissionMapper rolePermissionMapper;

    public List<Long> roleIdsOf(Long userId) {
        return userRoleMapper.selectList(
                        Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, userId))
                .stream()
                .map(SysUserRole::getRoleId)
                .toList();
    }

    public List<SysRole> enabledRolesOf(Long userId) {
        List<Long> roleIds = roleIdsOf(userId);
        if (roleIds.isEmpty()) {
            return List.of();
        }
        return roleMapper.selectBatchIds(roleIds).stream()
                .filter(role -> role.getStatus() == null || role.getStatus() == 1)
                .toList();
    }

    public List<String> rolesOf(Long userId) {
        return enabledRolesOf(userId).stream()
                .map(SysRole::getRoleCode)
                .sorted()
                .toList();
    }

    public List<String> permissionsOf(Long userId) {
        List<SysRole> roles = enabledRolesOf(userId);
        if (roles.stream().anyMatch(role -> "admin".equals(role.getRoleCode()))) {
            return List.of("*");
        }
        List<Long> roleIds = roles.stream().map(SysRole::getId).toList();
        if (roleIds.isEmpty()) {
            return List.of();
        }
        return rolePermissionMapper.selectList(
                        Wrappers.<SysRolePermission>lambdaQuery().in(SysRolePermission::getRoleId, roleIds))
                .stream()
                .map(SysRolePermission::getPermission)
                .distinct()
                .sorted()
                .toList();
    }
}
