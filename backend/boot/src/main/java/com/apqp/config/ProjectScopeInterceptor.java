package com.apqp.config;

import com.apqp.common.exception.BizException;
import com.apqp.tools.project.service.ProjectAccessService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;

/**
 * 项目级数据隔离拦截器：凡是带 {@code projectId}（路径变量或查询参数）的接口，
 * 先校验当前用户是该项目的成员。
 *
 * <p>放在拦截器而不是逐个 Controller 手写，是因为这类接口有三十多处（PFD / FMEA /
 * CP / SPC / MSA / PPAP / 门径 / 产品树 / 平面图 …），逐个改既容易漏，以后新增的接口
 * 也会忘记加。统一在这里判定，新增带 {@code projectId} 的接口自动受保护。</p>
 *
 * <p>{@code data_scope=ALL} 的角色（总经理、总工、管理者代表等）直接放行，
 * 判定逻辑见 {@link ProjectAccessService}。</p>
 */
@Component
@RequiredArgsConstructor
public class ProjectScopeInterceptor implements HandlerInterceptor {

    private static final String PROJECT_ID = "projectId";

    private final ProjectAccessService projectAccessService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod)) {
            return true;
        }
        Long projectId = resolveProjectId(request);
        if (projectId == null) {
            return true;
        }
        projectAccessService.requireMember(projectId);
        return true;
    }

    /** 依次从路径变量与查询参数里取 projectId；取不到或不是数字时不拦截（交给参数绑定报错）。 */
    private Long resolveProjectId(HttpServletRequest request) {
        Object attribute = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (attribute instanceof Map<?, ?> variables) {
            Object value = variables.get(PROJECT_ID);
            Long parsed = parse(value);
            if (parsed != null) {
                return parsed;
            }
        }
        String parameter = request.getParameter(PROJECT_ID);
        if (parameter == null) {
            return null;
        }
        try {
            return Long.valueOf(parameter.trim());
        } catch (NumberFormatException exception) {
            // 非法数字由 Spring 的参数绑定给出 400，这里的职责不是报参数错
            return null;
        }
    }

    private Long parse(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(value.toString());
        } catch (NumberFormatException exception) {
            return null;
        }
    }
}
