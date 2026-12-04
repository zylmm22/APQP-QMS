package com.apqp.tools.project.service;

import cn.dev33.satoken.context.SaHolder;
import cn.dev33.satoken.context.model.SaStorage;
import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.system.entity.SysRole;
import com.apqp.system.entity.SysUserRole;
import com.apqp.system.mapper.SysRoleMapper;
import com.apqp.system.mapper.SysUserRoleMapper;
import com.apqp.tools.project.entity.ApqpProjectMember;
import com.apqp.tools.project.mapper.ApqpProjectMemberMapper;
import com.apqp.tools.project.mapper.ApqpProjectMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 项目级数据隔离（{@code sys_role.data_scope} 的实际落地点）。
 *
 * <p>判定规则，与 {@code V24} 迁移的注释一致：</p>
 * <ul>
 *   <li>持有任意<b>启用</b>角色且其中<b>有一个</b> {@code data_scope=ALL} → 可看全部项目；</li>
 *   <li>其余情况（全部角色都是 MEMBER，或没有角色）→ 只看
 *       {@code apqp_project_member} 里自己的项目；没有成员记录就什么都看不到。</li>
 * </ul>
 *
 * <p>为什么直接判 {@code data_scope} 而不是 {@code project.manage} 权限点：
 * 种子数据里 9 个 ALL 角色只有 admin 带 {@code project.manage}，总经理/总工/管理者代表
 * 等 7 个角色虽然是 ALL 却没有该权限点，用权限点判会把它们误降级成 MEMBER。</p>
 *
 * <p>所有按 {@code projectId} 或子资源 ID 取业务数据的入口都要先调用 {@link #requireMember(Long)}，
 * 写入口则需进一步校验 {@link #requireWritableMember(Long)}，确保「只读」成员不能改写项目数据。</p>
 */
@Service
@RequiredArgsConstructor
public class ProjectAccessService {

    private static final String ROLE_PROJECT_MANAGER = "项目经理";
    private static final String ROLE_READONLY = "只读";

    /** 请求级记忆的 key。 */
    private static final String CACHE_KEY = "apqp.visibleProjectIds";

    /**
     * {@code null} 的语义是「跨项目视角」，但请求属性存不了 null，用一个可识别的哨兵。
     *
     * <p>不能用空 Set 当哨兵——空 Set 正好表示「一个项目都看不到」，
     * 两者混在一起会让非成员反而看到全部数据。</p>
     */
    private static final Set<Long> ALL_PROJECTS = Set.of(Long.MIN_VALUE);

    private final ApqpProjectMemberMapper memberMapper;
    private final ApqpProjectMapper projectMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysRoleMapper roleMapper;

    /** 是否具备跨项目视角（任一启用角色的 data_scope=ALL）。 */
    public boolean seesAllProjects() {
        if (!StpUtil.isLogin()) {
            return false;
        }
        return seesAllProjects(StpUtil.getLoginIdAsLong());
    }

    private boolean seesAllProjects(Long userId) {
        List<Long> roleIds = userRoleMapper.selectList(
                        Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, userId))
                .stream()
                .map(SysUserRole::getRoleId)
                .toList();
        if (roleIds.isEmpty()) {
            return false;
        }
        return roleMapper.selectBatchIds(roleIds).stream()
                .filter(role -> role.getStatus() == null || role.getStatus() == 1)
                .anyMatch(role -> "admin".equals(role.getRoleCode())
                        || "ALL".equalsIgnoreCase(role.getDataScope()));
    }

    /**
     * 当前用户可见的项目 ID 集合；{@code null} 表示不限制（跨项目视角）。
     *
     * <p><b>请求级记忆</b>：调用方常在循环里逐条判权限（例如项目概览要对每份交付物
     * 调一次 {@link #canAccess}），每次都重查 {@code sys_user_role} + {@code sys_role}
     * 会让一次 overview 请求发出两百多条 SQL。这里按 userId 在<b>当前请求内</b>记忆一次。</p>
     *
     * <p><b>为什么不做跨请求缓存</b>：成员一改就必须立刻生效（批次 A 的数据隔离语义）。
     * 请求级记忆的最长失效窗口是一个请求，可接受；跨请求缓存会让「刚移除的成员还能看到」
     * 持续到缓存过期。</p>
     */
    public Set<Long> visibleProjectIds() {
        long userId = StpUtil.getLoginIdAsLong();
        SaStorage storage = requestStorage();
        if (storage != null) {
            Object cached = storage.get(CACHE_KEY);
            if (cached instanceof Set<?> set) {
                @SuppressWarnings("unchecked")
                Set<Long> typed = (Set<Long>) set;
                return ALL_PROJECTS.equals(typed) ? null : typed;
            }
        }
        Set<Long> visible = computeVisibleProjectIds(userId);
        if (storage != null) {
            storage.set(CACHE_KEY, visible == null ? ALL_PROJECTS : visible);
        }
        return visible;
    }

    /** 请求级存储；不在 Web 请求线程里（如启动期）返回 null，调用方退回每次重算。 */
    private SaStorage requestStorage() {
        try {
            return SaHolder.getStorage();
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private Set<Long> computeVisibleProjectIds(long userId) {
        if (seesAllProjects(userId)) {
            return null;
        }
        return memberMapper.selectList(Wrappers.<ApqpProjectMember>lambdaQuery()
                        .eq(ApqpProjectMember::getUserId, userId))
                .stream()
                .map(ApqpProjectMember::getProjectId)
                .collect(Collectors.toSet());
    }

    public boolean canAccess(Long projectId) {
        if (projectId == null) {
            return true;
        }
        if (!isAlive(projectId)) {
            return false;
        }
        Set<Long> visible = visibleProjectIds();
        return visible == null || visible.contains(projectId);
    }

    private boolean isAlive(Long projectId) {
        SaStorage storage = requestStorage();
        String key = CACHE_KEY + ".alive." + projectId;
        if (storage != null && storage.get(key) instanceof Boolean alive) return alive;
        boolean alive = projectMapper.selectById(projectId) != null;
        // 一份概览会为 63 份交付物判权，存活校验也只在本请求查询一次。
        if (storage != null) storage.set(key, alive);
        return alive;
    }

    public void invalidateProject(Long projectId) {
        SaStorage storage = requestStorage();
        if (storage != null) {
            storage.delete(CACHE_KEY + ".alive." + projectId);
            storage.delete(CACHE_KEY + ".readonly." + projectId);
        }
        invalidateVisibleProjects();
    }

    /**
     * 成员关系被改动后清掉本次请求的记忆。
     *
     * <p>记忆只在当前请求内有效，所以真正的失效发生在请求结束；这里清一次是为了
     * 同一个请求里「先加成员、再判权限」也能看到最新结果
     * （例如成员维护接口加完人后回读成员列表）。</p>
     */
    public void invalidateVisibleProjects() {
        SaStorage storage = requestStorage();
        if (storage != null) {
            storage.delete(CACHE_KEY);
        }
    }

    /**
     * 当前线程是否处于已认证上下文或 HTTP 请求上下文。
     *
     * <p>用于区分 Web 请求 / 单元测试模拟登录 与 启动期后台引导（如 DemoDataBootstrap）。
     * 只要在 Web 请求中或已登录，均必须严格执行项目隔离与只读校验。</p>
     */
    public boolean requiresAccessEnforcement() {
        if (RequestContextHolder.getRequestAttributes() != null) {
            return true;
        }
        try {
            return StpUtil.isLogin();
        } catch (RuntimeException exception) {
            return false;
        }
    }

    /** 判断当前用户是否为该项目的「只读」成员（跨项目视角 ALL 角色不受限制）。 */
    public boolean isReadOnlyMember(Long projectId) {
        if (projectId == null || seesAllProjects()) {
            return false;
        }
        SaStorage storage = requestStorage();
        String key = CACHE_KEY + ".readonly." + projectId;
        if (storage != null && storage.get(key) instanceof Boolean cached) {
            return cached;
        }
        ApqpProjectMember member = findMember(projectId, StpUtil.getLoginIdAsLong());
        boolean readonly = member != null && ROLE_READONLY.equals(member.getMemberRole());
        if (storage != null) {
            storage.set(key, readonly);
        }
        return readonly;
    }

    /** 校验当前用户能访问该项目，否则 403。 */
    public void requireMember(Long projectId) {
        if (projectId == null) {
            return;
        }
        if (!canAccess(projectId)) {
            throw new BizException(403, "你不是该项目的成员，无权访问项目数据");
        }
    }

    /** 校验当前用户能对该项目执行写操作（必须是项目成员且成员角色非「只读」）。 */
    public void requireWritableMember(Long projectId) {
        if (projectId == null) {
            return;
        }
        requireMember(projectId);
        if (isReadOnlyMember(projectId)) {
            throw new BizException(403, "您在该项目中为只读成员，无权修改数据");
        }
    }

    /** 校验当前用户能维护该项目的成员（项目经理或跨项目视角）。 */
    public void requireProjectAdmin(Long projectId) {
        if (!StpUtil.isLogin()) {
            throw new BizException(401, "未登录");
        }
        requireMember(projectId);
        if (seesAllProjects()) {
            return;
        }
        ApqpProjectMember member = findMember(projectId, StpUtil.getLoginIdAsLong());
        if (member == null || !ROLE_PROJECT_MANAGER.equals(member.getMemberRole())) {
            throw new BizException(403, "只有项目经理或管理员可以维护项目成员");
        }
    }

    public List<ApqpProjectMember> membersOf(Long projectId) {
        return memberMapper.selectList(Wrappers.<ApqpProjectMember>lambdaQuery()
                .eq(ApqpProjectMember::getProjectId, projectId)
                .orderByAsc(ApqpProjectMember::getId));
    }

    public ApqpProjectMember findMember(Long projectId, Long userId) {
        return memberMapper.selectOne(Wrappers.<ApqpProjectMember>lambdaQuery()
                .eq(ApqpProjectMember::getProjectId, projectId)
                .eq(ApqpProjectMember::getUserId, userId)
                .last("LIMIT 1"));
    }
}
