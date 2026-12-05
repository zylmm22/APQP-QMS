package com.apqp.tools.apqp.service;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.tools.apqp.entity.ApqpDeliverable;
import com.apqp.tools.project.service.ProjectAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 交付物级权限判定（查 / 编 / 审）。
 *
 * <p>权限码形如 {@code doc.P1-01.edit}，比粗粒度的 {@code doc.edit} 精确到单份表单。
 * 判定规则是「单份权限 或 粗粒度权限」任一命中：</p>
 * <ul>
 *   <li>已有角色配的是 {@code doc.edit}，升级后照样能用，不必逐条重配</li>
 *   <li>需要精细分工时（例如只有质量能批 PSW），在角色里单独勾 {@code doc.P4-07.approve}</li>
 *   <li>admin 的 {@code *} 由 Sa-Token 通配匹配，无需特判</li>
 * </ul>
 *
 * <p>除功能权限外，这里还顺带校验<b>项目成员</b>：交付物接口大多按 {@code id} 访问，
 * 路径里没有 {@code projectId}，拦不到 {@code ProjectScopeInterceptor}。
 * 把成员校验放在这一层，所有经过交付物的入口（详情 / 导出 / 保存 / 提交 / 审批 / 同步）
 * 都会一并覆盖。</p>
 */
@Component
@RequiredArgsConstructor
public class DeliverablePermission {

    private final ProjectAccessService projectAccess;

    /** 拒绝时把「该勾哪个权限点」直接告诉管理员，避免看到 403 却查不到原因。 */
    public void requireEdit(ApqpDeliverable deliverable) {
        projectAccess.requireMember(deliverable.getProjectId());
        require(deliverable, "edit", "编制");
    }

    public void requireApprove(ApqpDeliverable deliverable) {
        projectAccess.requireMember(deliverable.getProjectId());
        require(deliverable, "approve", "审批");
    }

    public void requireView(ApqpDeliverable deliverable) {
        if (!canView(deliverable)) {
            throw new BizException(403, "没有「" + deliverable.getCode() + " " + deliverable.getName()
                    + "」的查看权限，需要的权限点：doc." + deliverable.getCode() + ".view 或 doc.view");
        }
    }

    /**
     * 能否查看该交付物内容（详情、导出、同步预览、列表里的 data/content）。
     *
     * <p>「编制 / 审批」天然包含查看：能手改或能批这份表，就不可能看不到它。
     * 因此命中 {@code doc.view}、{@code doc.edit}、{@code doc.approve} 或该交付物对应的
     * 单份权限点，任意一个即视为有权查看。</p>
     */
    public boolean canView(ApqpDeliverable deliverable) {
        if (!StpUtil.isLogin()) {
            return false;
        }
        // 非项目成员一律不可见，功能权限再高也不行
        if (!projectAccess.canAccess(deliverable.getProjectId())) {
            return false;
        }
        String code = deliverable.getCode();
        String[] candidates = {
                "doc.view", "doc.edit", "doc.approve",
                "doc." + code + ".view", "doc." + code + ".edit", "doc." + code + ".approve"
        };
        for (String candidate : candidates) {
            if (StpUtil.hasPermission(candidate)) {
                return true;
            }
        }
        return false;
    }

    private void require(ApqpDeliverable deliverable, String action, String actionName) {
        if (!StpUtil.isLogin()) {
            throw new BizException(401, "未登录");
        }
        String specific = "doc." + deliverable.getCode() + "." + action;
        if (StpUtil.hasPermission(specific) || StpUtil.hasPermission("doc." + action)) {
            return;
        }
        throw new BizException(403, "没有「" + deliverable.getCode() + " " + deliverable.getName()
                + "」的" + actionName + "权限，需要的权限点：" + specific);
    }
}
