package com.apqp.config;

import cn.dev33.satoken.context.SaHolder;
import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.system.entity.SysUser;
import com.apqp.system.mapper.SysUserMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Sa-Token 拦截器配置。
 *
 * <ul>
 *   <li>注解鉴权：{@code @SaCheckPermission} / {@code @SaCheckLogin}</li>
 *   <li>路由鉴权：除登录接口外，所有 /api/** 必须登录；且账号必须处于启用状态</li>
 * </ul>
 *
 * <p>每个请求都回查一次 {@code sys_user.status}：停用账号时 {@link com.apqp.system.service.SysUserService}
 * 会踢掉在线会话，但会话存储可能重启丢失，这里作为兜底，保证被停用的账号不能靠旧 token 继续使用
 * （否则停用只在下次登录时生效，最长可拖 24 小时）。</p>
 */
@Configuration
@RequiredArgsConstructor
public class SaTokenConfigure implements WebMvcConfigurer {

    private final SysUserMapper userMapper;
    private final ProjectScopeInterceptor projectScopeInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SaInterceptor())
                .addPathPatterns("/**")
                .order(1);

        registry.addInterceptor(new SaInterceptor(handle -> {
                    // 预检请求不带 token，放行交给 CORS 处理，避免未登录判断把预检打成 500
                    if (HttpMethod.OPTIONS.matches(SaHolder.getRequest().getMethod())) {
                        return;
                    }
                    StpUtil.checkLogin();
                    requireActiveUser();
                    requirePasswordChanged();
                }))
                .addPathPatterns("/api/**")
                .excludePathPatterns("/api/auth/login")
                .order(2);

        // 项目级数据隔离：放在登录校验之后，且必须在业务事务开始前抛 403
        registry.addInterceptor(projectScopeInterceptor)
                .addPathPatterns("/api/**")
                .order(3);
    }

    /** 登录态有效但账号已被停用/删除时，直接按未登录处理并清掉会话。 */
    private void requireActiveUser() {
        long userId = StpUtil.getLoginIdAsLong();
        SysUser user = userMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getId, userId)
                .select(SysUser::getId, SysUser::getStatus));
        if (user == null || (user.getStatus() != null && user.getStatus() == 0)) {
            StpUtil.logout();
            StpUtil.checkLogin();
        }
    }

    /** 初始/重置密码未修改前，只放行改密与退出所需的接口。 */
    private void requirePasswordChanged() {
        long userId = StpUtil.getLoginIdAsLong();
        SysUser user = userMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getId, userId)
                .select(SysUser::getId, SysUser::getMustChangePassword));
        if (user == null || user.getMustChangePassword() == null || user.getMustChangePassword() != 1) {
            return;
        }
        String path = SaHolder.getRequest().getRequestPath();
        if (("/api/auth/me".equals(path) || "/api/auth/password".equals(path)
                || "/api/auth/logout".equals(path))) {
            return;
        }
        throw new BizException(403, "请先修改初始密码");
    }
}
