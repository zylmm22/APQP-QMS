package com.apqp.system.security;

import cn.dev33.satoken.context.SaHolder;
import cn.dev33.satoken.context.model.SaStorage;
import cn.dev33.satoken.stp.StpInterface;
import com.apqp.system.service.PermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Sa-Token 权限数据源：从数据库实时解析角色与权限点。
 *
 * <p><b>为什么在这里做请求级记忆</b>：Sa-Token 每次 {@code hasPermission(...)} 都会回调
 * {@link #getPermissionList}，而业务代码判一次「能否查看这份交付物」就要问 6 个候选权限点
 * （{@code doc.view} / {@code doc.edit} / {@code doc.approve} / 单份的 view/edit/approve），
 * 项目概览又要对每份交付物问一遍。不做记忆时一次 overview 请求会发出两百多条
 * {@code sys_user_role} + {@code sys_role} 查询。</p>
 *
 * <p><b>为什么不做跨请求缓存</b>：角色和权限一改必须立刻生效，这是批次 A 定下的语义。
 * 记忆的生命周期是一个请求——请求结束 SaStorage 就没了，最长延迟是一次请求。</p>
 */
@Component
@RequiredArgsConstructor
public class StpInterfaceImpl implements StpInterface {

    private static final String PERMISSION_KEY = "apqp.permissions.";
    private static final String ROLE_KEY = "apqp.roles.";

    private final PermissionService permissionService;

    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
        Long userId = Long.valueOf(loginId.toString());
        String key = PERMISSION_KEY + userId;
        SaStorage storage = requestStorage();
        if (storage != null) {
            Object cached = storage.get(key);
            if (cached instanceof List<?> list) {
                @SuppressWarnings("unchecked")
                List<String> typed = (List<String>) list;
                return typed;
            }
        }
        List<String> permissions = permissionService.permissionsOf(userId);
        if (storage != null) {
            storage.set(key, permissions);
        }
        return permissions;
    }

    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        Long userId = Long.valueOf(loginId.toString());
        String key = ROLE_KEY + userId;
        SaStorage storage = requestStorage();
        if (storage != null) {
            Object cached = storage.get(key);
            if (cached instanceof List<?> list) {
                @SuppressWarnings("unchecked")
                List<String> typed = (List<String>) list;
                return typed;
            }
        }
        List<String> roles = permissionService.rolesOf(userId);
        if (storage != null) {
            storage.set(key, roles);
        }
        return roles;
    }

    /** 不在 Web 请求线程里（如启动期、异步任务）返回 null，调用方退回每次重查。 */
    private SaStorage requestStorage() {
        try {
            return SaHolder.getStorage();
        } catch (RuntimeException exception) {
            return null;
        }
    }
}
