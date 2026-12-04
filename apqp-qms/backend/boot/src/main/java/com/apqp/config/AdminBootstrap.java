package com.apqp.config;

import com.apqp.system.entity.SysRole;
import com.apqp.system.entity.SysUser;
import com.apqp.system.entity.SysUserRole;
import com.apqp.system.mapper.SysRoleMapper;
import com.apqp.system.mapper.SysUserMapper;
import com.apqp.system.mapper.SysUserRoleMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Map;

/**
 * 首次启动引导：库中没有管理员时自动创建，并绑定 admin 角色。
 *
 * <p>密码可通过环境变量 APQP_ADMIN_PASSWORD 覆盖；已存在的账号不会被覆盖。</p>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class AdminBootstrap {

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbc;

    @Value("${apqp.bootstrap.admin-username:admin}")
    private String adminUsername;

    @Value("${apqp.bootstrap.admin-password:Admin@123}")
    private String adminPassword;

    @Bean
    public ApplicationRunner adminBootstrapRunner() {
        return args -> {
            SysUser existing = userMapper.selectOne(
                    Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, adminUsername).last("LIMIT 1"));
            SysRole role = ensureAdminRole();
            if (existing != null) {
                ensureAdminBinding(existing, role);
                // 升级前创建的管理员如果仍在使用初始密码，也要求先改密。
                if ((existing.getMustChangePassword() == null || existing.getMustChangePassword() == 0)
                        && passwordEncoder.matches(adminPassword, existing.getPassword())) {
                    existing.setMustChangePassword(1);
                    userMapper.updateById(existing);
                    log.warn("管理员「{}」仍在使用初始密码，已要求下次登录先修改密码", adminUsername);
                }
                return;
            }

            SysUser admin = new SysUser();
            admin.setUsername(adminUsername);
            admin.setPassword(passwordEncoder.encode(adminPassword));
            admin.setDisplayName("系统管理员");
            admin.setStatus(1);
            admin.setMustChangePassword(1);
            userMapper.insert(admin);
            userRoleMapper.insert(new SysUserRole(admin.getId(), role.getId()));
            log.warn("已创建初始管理员「{}」，请登录后立即修改密码", adminUsername);
        };
    }

    /**
     * 管理员角色是系统可恢复的安全边界：历史数据中若被逻辑删除或停用，
     * 启动时恢复为启用状态，避免所有账号都失去管理员权限。
     */
    private SysRole ensureAdminRole() {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, status, deleted FROM sys_role WHERE role_code = 'admin'");
        if (rows.isEmpty()) {
            SysRole role = new SysRole();
            role.setRoleCode("admin");
            role.setRoleName("系统管理员");
            role.setDataScope("ALL");
            role.setStatus(1);
            role.setSortNo(1);
            roleMapper.insert(role);
            log.warn("系统管理员角色不存在，已自动创建");
            return role;
        }
        Map<String, Object> row = rows.getFirst();
        Long id = ((Number) row.get("id")).longValue();
        int status = row.get("status") == null ? 1 : ((Number) row.get("status")).intValue();
        int deleted = row.get("deleted") == null ? 0 : ((Number) row.get("deleted")).intValue();
        if (status != 1 || deleted != 0) {
            jdbc.update("UPDATE sys_role SET status = 1, deleted = 0 WHERE id = ?", id);
            log.warn("系统管理员角色曾被停用或删除，已自动恢复");
        }
        return roleMapper.selectById(id);
    }

    /** 配置的管理员账号必须持有管理员角色；只在缺失时补绑定，不覆盖其他角色。 */
    private void ensureAdminBinding(SysUser user, SysRole role) {
        Long bound = userRoleMapper.selectCount(Wrappers.<SysUserRole>lambdaQuery()
                .eq(SysUserRole::getUserId, user.getId())
                .eq(SysUserRole::getRoleId, role.getId()));
        if (bound == null || bound == 0) {
            userRoleMapper.insert(new SysUserRole(user.getId(), role.getId()));
            log.warn("管理员账号「{}」缺少管理员角色，已自动补绑定", adminUsername);
        }
        if (userMapper.countEnabledAdmins() == 0) {
            jdbc.update("UPDATE sys_user SET status = 1, deleted = 0 WHERE id = ?", user.getId());
            log.warn("系统没有启用的管理员，已重新启用管理员账号「{}」", adminUsername);
        }
    }
}
