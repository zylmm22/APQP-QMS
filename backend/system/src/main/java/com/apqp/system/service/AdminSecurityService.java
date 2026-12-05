package com.apqp.system.service;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.system.entity.SysRole;
import com.apqp.system.entity.SysRolePermission;
import com.apqp.system.entity.SysUser;
import com.apqp.system.entity.SysUserRole;
import com.apqp.system.mapper.SysRoleMapper;
import com.apqp.system.mapper.SysRolePermissionMapper;
import com.apqp.system.mapper.SysUserMapper;
import com.apqp.system.mapper.SysUserRoleMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 管理员身份与角色/用户变更的公共保护。
 *
 * <p>权限点 {@code *} 只代表业务权限全开，不等同于系统管理员角色。
 * 系统管理员角色不能停用、删除，且任何变更都不能使系统失去最后一名启用的管理员。</p>
 */
@Service
@RequiredArgsConstructor
public class AdminSecurityService {

    public static final String ADMIN_ROLE_CODE = "admin";
    public static final String WILDCARD = "*";

    private final SysRoleMapper roleMapper;
    private final SysRolePermissionMapper rolePermissionMapper;
    private final SysUserMapper userMapper;
    private final SysUserRoleMapper userRoleMapper;

    public boolean isAdmin() {
        return StpUtil.hasRole(ADMIN_ROLE_CODE);
    }

    public void requireAdmin(String message) {
        if (!isAdmin()) {
            throw new BizException(403, message);
        }
    }

    public boolean isAdminRole(SysRole role) {
        return role != null && ADMIN_ROLE_CODE.equals(role.getRoleCode());
    }

    /** 锁住系统管理员角色行，串行化“最后一名管理员”的检查。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public SysRole lockAdminRole() {
        SysRole role = roleMapper.lockByCode(ADMIN_ROLE_CODE);
        if (role == null) {
            throw new BizException(409, "系统管理员角色不存在，请先修复系统数据");
        }
        return role;
    }

    /** 角色是否带通配权限；停用角色也按“敏感角色”处理，避免被悄悄改权限。 */
    public boolean hasWildcardPermission(Long roleId) {
        if (roleId == null) {
            return false;
        }
        Long count = rolePermissionMapper.selectCount(Wrappers.<SysRolePermission>lambdaQuery()
                .eq(SysRolePermission::getRoleId, roleId)
                .eq(SysRolePermission::getPermission, WILDCARD));
        return count != null && count > 0;
    }

    /** 当前用户是否持有启用的系统管理员角色。 */
    public boolean hasAdminRole(Long userId) {
        if (userId == null) {
            return false;
        }
        SysRole role = roleMapper.selectOne(Wrappers.<SysRole>lambdaQuery()
                .eq(SysRole::getRoleCode, ADMIN_ROLE_CODE));
        if (role == null || Integer.valueOf(0).equals(role.getStatus())) {
            return false;
        }
        Long count = userRoleMapper.selectCount(Wrappers.<SysUserRole>lambdaQuery()
                .eq(SysUserRole::getUserId, userId)
                .eq(SysUserRole::getRoleId, role.getId()));
        return count != null && count > 0;
    }

    /** 管理员或持有通配权限的账户都视为高权限账户。 */
    public boolean isPrivilegedUser(Long userId) {
        if (userId == null) {
            return false;
        }
        List<Long> roleIds = userRoleMapper.selectList(Wrappers.<SysUserRole>lambdaQuery()
                        .eq(SysUserRole::getUserId, userId))
                .stream().map(SysUserRole::getRoleId).distinct().toList();
        if (roleIds.isEmpty()) {
            return false;
        }
        List<SysRole> roles = roleMapper.selectBatchIds(roleIds).stream()
                .filter(role -> role.getStatus() == null || role.getStatus() == 1)
                .toList();
        if (roles.stream().anyMatch(this::isAdminRole)) {
            return true;
        }
        List<Long> enabledRoleIds = roles.stream().map(SysRole::getId).toList();
        if (enabledRoleIds.isEmpty()) {
            return false;
        }
        Long count = rolePermissionMapper.selectCount(Wrappers.<SysRolePermission>lambdaQuery()
                .in(SysRolePermission::getRoleId, enabledRoleIds)
                .eq(SysRolePermission::getPermission, WILDCARD));
        return count != null && count > 0;
    }

    /**
     * 非管理员不能修改/删除/停用高权限账户，也不能创建或维护敏感角色。
     * 管理员可以维护角色，但不能停用系统管理员角色本身。
     */
    public void requireCanManageRole(SysRole existing, String roleCode, String dataScope,
                                     List<String> permissions, Integer requestedStatus) {
        if (isAdmin()) {
            if (isAdminRole(existing) && Integer.valueOf(0).equals(requestedStatus)) {
                throw new BizException(409, "系统管理员角色不能停用");
            }
            return;
        }
        if (isAdminRole(existing)
                || (existing != null && ("ALL".equalsIgnoreCase(existing.getDataScope())
                || hasWildcardPermission(existing.getId())))) {
            throw new BizException(403, "只有系统管理员可以修改跨项目或超级权限角色");
        }
        if (ADMIN_ROLE_CODE.equals(roleCode) || "ALL".equalsIgnoreCase(dataScope)
                || (permissions != null && permissions.contains(WILDCARD))) {
            throw new BizException(403, "只有系统管理员可以创建或授予跨项目/超级权限角色");
        }
    }

    /** 非管理员不能把管理员角色或通配权限角色分配给任何账户。 */
    public void requireCanAssignRoles(List<Long> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) {
            return;
        }
        List<Long> distinct = roleIds.stream().distinct().toList();
        List<SysRole> roles = roleMapper.selectBatchIds(distinct);
        if (roles.size() != distinct.size()) {
            throw new BizException("角色不存在或已删除");
        }
        if (isAdmin()) {
            return;
        }
        for (SysRole role : roles) {
            if (isAdminRole(role) || "ALL".equalsIgnoreCase(role.getDataScope())
                    || hasWildcardPermission(role.getId())) {
                throw new BizException(403, "只有系统管理员可以分配跨项目、管理员或超级权限角色");
            }
        }
    }

    public void requireCanModifyUser(SysUser target) {
        if (target != null && !isAdmin() && isPrivilegedUser(target.getId())) {
            throw new BizException(403, "只有系统管理员可以修改管理员或超级权限账户");
        }
    }

    /**
     * 在用户更新/删除前调用。先锁管理员角色行，再判断这次变更是否会让系统
     * 失去最后一名“启用且仍绑定管理员角色”的用户。
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void ensureLastAdminRemains(SysUser target, Integer newStatus, List<Long> newRoleIds) {
        if (target == null) {
            return;
        }
        SysRole adminRole = roleMapper.lockByCode(ADMIN_ROLE_CODE);
        if (adminRole == null) {
            throw new BizException(409, "系统管理员角色不存在，请先修复系统数据");
        }
        if (!Integer.valueOf(1).equals(adminRole.getStatus())) {
            throw new BizException(409, "系统管理员角色已停用，请先修复系统数据");
        }
        boolean currentlyEnabledAdmin = Integer.valueOf(1).equals(target.getStatus())
                && userRoleMapper.selectCount(Wrappers.<SysUserRole>lambdaQuery()
                .eq(SysUserRole::getUserId, target.getId())
                .eq(SysUserRole::getRoleId, adminRole.getId())) > 0;
        if (!currentlyEnabledAdmin) {
            return;
        }
        boolean remainsEnabledAdmin = Integer.valueOf(1).equals(newStatus)
                && newRoleIds != null && newRoleIds.contains(adminRole.getId());
        if (!remainsEnabledAdmin && userMapper.countEnabledAdmins() <= 1) {
            throw new BizException(409, "系统至少需要保留一名启用的管理员，不能删除、停用或取消最后一名管理员的角色");
        }
    }
}
