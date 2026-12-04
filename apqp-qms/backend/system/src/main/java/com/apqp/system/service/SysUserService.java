package com.apqp.system.service;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.core.PageResult;
import com.apqp.common.exception.BizException;
import com.apqp.system.dto.UserSaveRequest;
import com.apqp.system.entity.SysUser;
import com.apqp.system.entity.SysUserRole;
import com.apqp.system.mapper.SysUserMapper;
import com.apqp.system.mapper.SysUserRoleMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class SysUserService {

    /** 重置密码与默认密码统一为 8 位。 */
    public static final int MIN_PASSWORD_LENGTH = 8;

    private final SysUserMapper userMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final PasswordEncoder passwordEncoder;
    private final AdminSecurityService adminSecurity;

    public PageResult<SysUser> page(long pageNo, long pageSize, String keyword, Long deptId, Integer status) {
        LambdaQueryWrapper<SysUser> query = Wrappers.lambdaQuery();
        if (StringUtils.hasText(keyword)) {
            query.and(w -> w.like(SysUser::getUsername, keyword)
                    .or()
                    .like(SysUser::getDisplayName, keyword));
        }
        query.eq(deptId != null, SysUser::getDeptId, deptId)
                .eq(status != null, SysUser::getStatus, status)
                .orderByAsc(SysUser::getUsername);

        Page<SysUser> page = Page.of(pageNo, pageSize);
        userMapper.selectPage(page, query);
        page.getRecords().forEach(user -> user.setPassword(null));
        return PageResult.of(page);
    }

    public SysUser detail(Long id) {
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException(404, "用户不存在");
        }
        user.setPassword(null);
        return user;
    }

    /** 新建 / 修改 / 重置统一走这一条规则，避免三处各写一个长度。 */
    private void ensurePasswordLength(String rawPassword) {
        if (!StringUtils.hasText(rawPassword) || rawPassword.length() < MIN_PASSWORD_LENGTH) {
            throw new BizException("密码长度不能少于 " + MIN_PASSWORD_LENGTH + " 位");
        }
    }

    @Transactional
    public Long save(Long id, UserSaveRequest request) {
        SysUser user;
        if (id == null) {
            if (!StringUtils.hasText(request.password())) {
                throw new BizException("新建用户必须设置初始密码");
            }
            ensurePasswordLength(request.password());
            ensureUsernameUnique(request.username(), null);
            adminSecurity.requireCanAssignRoles(request.roleIds());
            user = new SysUser();
            user.setUsername(request.username());
            user.setPassword(passwordEncoder.encode(request.password()));
            user.setMustChangePassword(1);
            applyProfile(request, user);
            userMapper.insert(user);
        } else {
            user = userMapper.selectById(id);
            if (user == null) {
                throw new BizException(404, "用户不存在");
            }
            adminSecurity.requireCanModifyUser(user);
            adminSecurity.requireCanAssignRoles(request.roleIds());
            Integer newStatus = request.status() == null ? 1 : request.status();
            adminSecurity.ensureLastAdminRemains(user, newStatus, request.roleIds());
            if (!Objects.equals(user.getUsername(), request.username())) {
                ensureUsernameUnique(request.username(), id);
                user.setUsername(request.username());
            }
            applyProfile(request, user);
            user.setStatus(newStatus);
            boolean passwordChanged = StringUtils.hasText(request.password());
            if (passwordChanged) {
                ensurePasswordLength(request.password());
                user.setPassword(passwordEncoder.encode(request.password()));
                user.setMustChangePassword(1);
            }
            // 显式 set：清空部门/邮箱/电话必须真正落库；密码只在本次修改时写入
            var update = Wrappers.<SysUser>lambdaUpdate()
                    .eq(SysUser::getId, user.getId())
                    .set(SysUser::getUsername, user.getUsername())
                    .set(SysUser::getDisplayName, user.getDisplayName())
                    .set(SysUser::getDeptId, user.getDeptId())
                    .set(SysUser::getEmail, user.getEmail())
                    .set(SysUser::getPhone, user.getPhone())
                    .set(SysUser::getStatus, user.getStatus());
            if (passwordChanged) {
                update.set(SysUser::getPassword, user.getPassword())
                        .set(SysUser::getMustChangePassword, user.getMustChangePassword());
            }
            userMapper.update(null, update);
            // 停用（status=0）立即踢掉在线会话，否则已签发的 token 在 24 小时内仍可读写
            if (user.getStatus() != null && user.getStatus() == 0) {
                kickout(id);
            }
        }
        bindRoles(user.getId(), request.roleIds());
        return user.getId();
    }

    @Transactional
    public void delete(Long id) {
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException(404, "用户不存在");
        }
        adminSecurity.requireCanModifyUser(user);
        // 删除前先看项目经理身份：用户被逻辑删除后成员记录还留着，项目会卡在
        // guardLastManager 上——只剩一个「已删除用户」当项目经理，谁都移不掉。
        long managed = userMapper.countManagedProjects(id);
        if (managed > 0) {
            throw new BizException(409, "该用户仍是 " + managed
                    + " 个项目的项目经理，请先在项目成员中移交或移除后再删除");
        }
        adminSecurity.ensureLastAdminRemains(user, 0, List.of());
        userMapper.deleteById(id);
        userRoleMapper.delete(Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, id));
        kickout(id);
    }

    public void resetPassword(Long id, String rawPassword) {
        ensurePasswordLength(rawPassword);
        SysUser user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException(404, "用户不存在");
        }
        adminSecurity.requireCanModifyUser(user);
        // 显式 set：重置密码同时解除登录锁定，否则管理员帮用户重置后仍要等锁定到期。
        userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                .eq(SysUser::getId, id)
                .set(SysUser::getPassword, passwordEncoder.encode(rawPassword))
                .set(SysUser::getMustChangePassword, 1)
                .set(SysUser::getLoginFailCount, 0)
                .set(SysUser::getLoginLockedUntil, null));
        // 重置密码后旧会话不应继续有效
        kickout(id);
    }

    /** 踢掉指定用户的全部登录会话；用户从未登录过也不会报错。 */
    private void kickout(Long userId) {
        if (userId == null) {
            return;
        }
        try {
            StpUtil.logout(userId);
        } catch (Exception ignored) {
            // 会话存储不可用时不影响停用本身：拦截器另有用户状态校验兜底
        }
    }

    public List<Long> roleIdsOf(Long userId) {
        return userRoleMapper.selectList(
                        Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, userId))
                .stream()
                .map(SysUserRole::getRoleId)
                .toList();
    }

    private void applyProfile(UserSaveRequest request, SysUser user) {
        user.setDisplayName(request.displayName());
        user.setDeptId(request.deptId());
        user.setEmail(request.email());
        user.setPhone(request.phone());
        user.setStatus(request.status() == null ? 1 : request.status());
    }

    private void ensureUsernameUnique(String username, Long excludeId) {
        // 唯一索引不区分 deleted：已删除用户仍占着用户名，先查出来返回 409 而不是让 insert 抛 500。
        long count = userMapper.countUsernameIncludingDeleted(username,
                excludeId == null ? -1L : excludeId);
        if (count > 0) {
            throw new BizException(409, "用户名已被使用（已删除用户也占用用户名）：" + username);
        }
    }

    private void bindRoles(Long userId, List<Long> roleIds) {
        // 未携带 roleIds 视为“不修改”；只有显式空数组才清空，避免部分更新误删全部角色
        if (roleIds == null) {
            return;
        }
        userRoleMapper.delete(Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, userId));
        roleIds.stream().distinct().forEach(roleId ->
                userRoleMapper.insert(new SysUserRole(userId, roleId)));
    }
}
