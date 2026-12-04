package com.apqp.system.service;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.system.dto.LoginRequest;
import com.apqp.system.dto.LoginResult;
import com.apqp.system.dto.UserProfile;
import com.apqp.system.entity.SysDept;
import com.apqp.system.entity.SysUser;
import com.apqp.system.mapper.SysDeptMapper;
import com.apqp.system.mapper.SysUserMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Service
@RequiredArgsConstructor
public class AuthService {

    /** 连续失败 5 次锁定 10 分钟：挡住脚本撞库，同时不会把记错密码的人长期关在门外。 */
    private static final int MAX_LOGIN_FAILURES = 5;
    private static final int LOCK_MINUTES = 10;
    private static final DateTimeFormatter LOCK_TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final SysUserMapper userMapper;
    private final SysDeptMapper deptMapper;
    private final PermissionService permissionService;
    private final PasswordEncoder passwordEncoder;

    public LoginResult login(LoginRequest request) {
        LocalDateTime now = LocalDateTime.now();
        SysUser user = userMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, request.username()));
        if (user != null && user.getLoginLockedUntil() != null
                && user.getLoginLockedUntil().isAfter(now)) {
            throw new BizException(423, "登录失败次数过多，账号已锁定至 "
                    + user.getLoginLockedUntil().format(LOCK_TIME) + "，请稍后再试");
        }
        if (user == null || !passwordEncoder.matches(request.password(), user.getPassword())) {
            if (user != null) {
                recordLoginFailure(user.getId());
            }
            throw new BizException(401, "用户名或密码错误");
        }
        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BizException(403, "账号已停用，请联系管理员");
        }

        // 显式 set：登录成功后要把失败计数与锁定时间真正清掉，updateById 会跳过 null。
        userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                .eq(SysUser::getId, user.getId())
                .set(SysUser::getLastLoginAt, now)
                .set(SysUser::getLoginFailCount, 0)
                .set(SysUser::getLoginLockedUntil, null));
        StpUtil.login(user.getId());
        // 会话里缓存用户名：业务表（如 PFD 发布人）记录可读的账号名而非雪花 ID
        StpUtil.getSession().set("username", user.getUsername());
        StpUtil.getSession().set("displayName", user.getDisplayName());

        return new LoginResult(
                StpUtil.getTokenName(),
                StpUtil.getTokenValue(),
                profileOf(user),
                permissionService.rolesOf(user.getId()),
                permissionService.permissionsOf(user.getId()),
                user.getMustChangePassword() != null && user.getMustChangePassword() == 1);
    }

    public UserProfile currentProfile() {
        long userId = StpUtil.getLoginIdAsLong();
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(401, "登录状态已失效");
        }
        return profileOf(user);
    }

    public void logout() {
        StpUtil.logout();
    }

    /**
     * 当前用户自助改密：校验原密码、长度与新旧不同，改完踢掉全部会话强制重新登录。
     */
    public void changePassword(String oldPassword, String newPassword) {
        long userId = StpUtil.getLoginIdAsLong();
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(401, "登录状态已失效");
        }
        if (!passwordEncoder.matches(oldPassword, user.getPassword())) {
            throw new BizException("原密码不正确");
        }
        if (newPassword == null || newPassword.length() < SysUserService.MIN_PASSWORD_LENGTH) {
            throw new BizException("密码长度不能少于 " + SysUserService.MIN_PASSWORD_LENGTH + " 位");
        }
        if (newPassword.equals(oldPassword)) {
            throw new BizException("新密码不能与原密码相同");
        }
        SysUser update = new SysUser();
        update.setId(userId);
        update.setPassword(passwordEncoder.encode(newPassword));
        update.setMustChangePassword(0);
        userMapper.updateById(update);
        // 改密后旧 token 一律作废，避免泄露的会话继续可用
        StpUtil.logout(userId);
    }

    /** 原子自增失败次数；达到阈值再写锁定截止时间。 */
    private void recordLoginFailure(Long userId) {
        userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                .eq(SysUser::getId, userId)
                .setSql("login_fail_count = COALESCE(login_fail_count, 0) + 1"));
        SysUser latest = userMapper.selectById(userId);
        if (latest != null && latest.getLoginFailCount() != null
                && latest.getLoginFailCount() >= MAX_LOGIN_FAILURES) {
            userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                    .eq(SysUser::getId, userId)
                    .set(SysUser::getLoginLockedUntil, LocalDateTime.now().plusMinutes(LOCK_MINUTES)));
        }
    }

    private UserProfile profileOf(SysUser user) {
        String deptName = null;
        if (user.getDeptId() != null) {
            SysDept dept = deptMapper.selectById(user.getDeptId());
            deptName = dept == null ? null : dept.getDeptName();
        }
        return new UserProfile(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                user.getDeptId(),
                deptName,
                user.getStatus(),
                permissionService.rolesOf(user.getId()),
                permissionService.permissionsOf(user.getId()));
    }
}
