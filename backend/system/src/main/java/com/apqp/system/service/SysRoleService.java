package com.apqp.system.service;

import com.apqp.common.exception.BizException;
import com.apqp.system.dto.RoleSaveRequest;
import com.apqp.system.dto.RoleView;
import com.apqp.system.entity.SysRole;
import com.apqp.system.entity.SysRolePermission;
import com.apqp.system.entity.SysUserRole;
import com.apqp.system.mapper.SysRoleMapper;
import com.apqp.system.mapper.SysRolePermissionMapper;
import com.apqp.system.mapper.SysUserRoleMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SysRoleService {

    private final SysRoleMapper roleMapper;
    private final SysRolePermissionMapper rolePermissionMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final AdminSecurityService adminSecurity;

    public List<RoleView> list() {
        List<SysRole> roles = roleMapper.selectList(Wrappers.<SysRole>lambdaQuery()
                .orderByAsc(SysRole::getSortNo)
                .orderByAsc(SysRole::getId));
        if (roles.isEmpty()) {
            return List.of();
        }
        List<Long> roleIds = roles.stream().map(SysRole::getId).toList();
        Map<Long, List<String>> permissions = rolePermissionMapper
                .selectList(Wrappers.<SysRolePermission>lambdaQuery().in(SysRolePermission::getRoleId, roleIds))
                .stream()
                .collect(Collectors.groupingBy(SysRolePermission::getRoleId,
                        Collectors.mapping(SysRolePermission::getPermission, Collectors.toList())));

        return roles.stream()
                .map(role -> new RoleView(
                        role.getId(),
                        role.getRoleCode(),
                        role.getRoleName(),
                        role.getDataScope(),
                        role.getSortNo(),
                        role.getStatus(),
                        permissions.getOrDefault(role.getId(), List.of())))
                .toList();
    }

    @Transactional
    public Long save(RoleSaveRequest request) {
        SysRole role;
        SysRole existing = null;
        if (request.id() == null) {
            // 唯一索引包含已删除行：新建前先查全量，避免重复编码抛 500。
            if (roleMapper.countCodeIncludingDeleted(request.roleCode(), -1L) > 0) {
                throw new BizException(409,
                        "角色编码已被使用（已删除角色也占用编码）：" + request.roleCode());
            }
            role = new SysRole();
            role.setRoleCode(request.roleCode());
        } else {
            role = roleMapper.selectById(request.id());
            if (role == null) {
                throw new BizException(404, "角色不存在");
            }
            existing = role;
        }
        String dataScope = request.dataScope() == null ? "MEMBER" : request.dataScope();
        adminSecurity.requireCanManageRole(existing, request.roleCode(), dataScope,
                request.permissions(), request.status());
        if (existing != null && adminSecurity.isAdminRole(existing)) {
            adminSecurity.lockAdminRole();
        }
        role.setRoleName(request.roleName());
        role.setDataScope(dataScope);
        role.setSortNo(request.sortNo() == null ? 0 : request.sortNo());
        role.setStatus(request.status() == null ? 1 : request.status());

        if (role.getId() == null) {
            roleMapper.insert(role);
        } else {
            roleMapper.updateById(role);
        }
        bindPermissions(role.getId(), request.permissions());
        return role.getId();
    }

    @Transactional
    public void delete(Long id) {
        SysRole role = roleMapper.selectById(id);
        if (role == null) {
            throw new BizException(404, "角色不存在");
        }
        if (adminSecurity.isAdminRole(role)) {
            throw new BizException(409, "系统管理员角色不能删除");
        }
        if (!adminSecurity.isAdmin() && adminSecurity.hasWildcardPermission(id)) {
            throw new BizException(403, "只有系统管理员可以删除超级权限角色");
        }
        roleMapper.deleteById(id);
        rolePermissionMapper.delete(
                Wrappers.<SysRolePermission>lambdaQuery().eq(SysRolePermission::getRoleId, id));
        userRoleMapper.delete(
                Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getRoleId, id));
    }

    private void bindPermissions(Long roleId, List<String> permissions) {
        // 未携带 permissions 视为“不修改”；只有显式空数组才清空，避免部分更新误删全部授权
        if (permissions == null) {
            return;
        }
        rolePermissionMapper.delete(
                Wrappers.<SysRolePermission>lambdaQuery().eq(SysRolePermission::getRoleId, roleId));
        permissions.stream().distinct().forEach(permission ->
                rolePermissionMapper.insert(new SysRolePermission(roleId, permission)));
    }
}
