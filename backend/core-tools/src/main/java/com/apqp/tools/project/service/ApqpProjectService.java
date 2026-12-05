package com.apqp.tools.project.service;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.system.dto.UserCandidateView;
import com.apqp.system.entity.SysDept;
import com.apqp.system.entity.SysUser;
import com.apqp.system.mapper.SysDeptMapper;
import com.apqp.system.mapper.SysUserMapper;
import com.apqp.tools.apqp.mapper.ApqpDeliverableMapper;
import com.apqp.tools.apqp.mapper.ApqpStageMapper;
import com.apqp.tools.fmea.mapper.FmeaHeaderMapper;
import com.apqp.tools.ppap.mapper.PpapElementMapper;
import com.apqp.tools.ppap.mapper.PpapSubmissionMapper;
import com.apqp.tools.project.dto.ProjectMemberView;
import com.apqp.tools.project.dto.ProjectSaveRequest;
import com.apqp.tools.project.entity.ApqpProject;
import com.apqp.tools.project.entity.ApqpProjectMember;
import com.apqp.tools.project.entity.ApqpProjectVisibility;
import com.apqp.tools.project.mapper.ApqpProjectMapper;
import com.apqp.tools.project.mapper.ApqpProjectMemberMapper;
import com.apqp.tools.project.mapper.ApqpProjectVisibilityMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ApqpProjectService {

    private static final Set<String> MEMBER_ROLES = Set.of("项目经理", "成员", "只读");
    private static final String DEFAULT_MEMBER_ROLE = "成员";
    private static final long DEMO_PROJECT_ID = 1L;

    private final ApqpProjectMapper projectMapper;
    private final ApqpProjectMemberMapper memberMapper;
    private final ApqpProjectVisibilityMapper visibilityMapper;
    private final SysUserMapper userMapper;
    private final SysDeptMapper deptMapper;
    private final ProjectAccessService accessService;
    private final ProjectLifecycleService lifecycleService;
    private final ProjectWorkspaceInitializer workspaceInitializer;
    private final ProjectDeletionGuard deletionGuard;
    private final ApqpStageMapper stageMapper;
    private final ApqpDeliverableMapper deliverableMapper;
    private final FmeaHeaderMapper fmeaHeaderMapper;
    private final PpapSubmissionMapper ppapSubmissionMapper;
    private final PpapElementMapper ppapElementMapper;

    /** 项目列表：先按数据权限限定，再应用当前账号的个人隐藏偏好。 */
    public List<ApqpProject> list(String keyword, boolean includeHidden) {
        Set<Long> visible = accessService.visibleProjectIds();
        if (visible != null && visible.isEmpty()) {
            return List.of();
        }
        List<ApqpProject> projects = projectMapper.selectList(Wrappers.<ApqpProject>lambdaQuery()
                .in(visible != null, ApqpProject::getId, visible)
                .and(StringUtils.hasText(keyword), w -> w
                        .like(ApqpProject::getCode, keyword.trim())
                        .or()
                        .like(ApqpProject::getName, keyword.trim()))
                .orderByAsc(ApqpProject::getCode));
        if (projects.isEmpty()) {
            return projects;
        }
        Map<Long, ApqpProjectVisibility> preferences = visibilityMapper.selectList(
                        Wrappers.<ApqpProjectVisibility>lambdaQuery()
                                .eq(ApqpProjectVisibility::getUserId, StpUtil.getLoginIdAsLong())
                                .in(ApqpProjectVisibility::getProjectId,
                                        projects.stream().map(ApqpProject::getId).toList()))
                .stream()
                .collect(Collectors.toMap(ApqpProjectVisibility::getProjectId, Function.identity(), (a, b) -> a));
        return projects.stream().peek(project -> {
            ApqpProjectVisibility preference = preferences.get(project.getId());
            project.setHidden(preference != null && Integer.valueOf(1).equals(preference.getHidden()));
        }).filter(project -> includeHidden || !project.isHidden()).toList();
    }

    /** 兼容现有调用方的默认列表。 */
    public List<ApqpProject> list(String keyword) {
        return list(keyword, false);
    }

    public ApqpProject get(Long id) {
        ApqpProject project = projectMapper.selectById(id);
        if (project == null) {
            throw new BizException(404, "项目不存在");
        }
        accessService.requireMember(id);
        return project;
    }

    @Transactional
    public Long create(ProjectSaveRequest request) {
        requireManagePermission();
        String code = trimRequired(request.code(), "项目编号不能为空");
        String name = trimRequired(request.name(), "项目名称不能为空");
        if (projectMapper.countCodeIncludingDeleted(code) > 0) {
            throw new BizException(409, "项目编号已被使用（已删除项目的编号也会保留）");
        }
        ApqpProject project = new ApqpProject();
        project.setCode(code);
        project.setName(name);
        project.setCustomer(trim(request.customer()));
        project.setPartNo(trim(request.partNo()));
        project.setProductName(trim(request.productName()));
        project.setOwner(StringUtils.hasText(request.owner()) ? request.owner().trim() : operator());
        project.setStatus("进行中");
        project.setStartDate(request.startDate());
        project.setBusinessStarted(0);
        try {
            projectMapper.insert(project);
            ApqpProjectMember manager = new ApqpProjectMember();
            manager.setProjectId(project.getId());
            manager.setUserId(StpUtil.getLoginIdAsLong());
            manager.setMemberRole("项目经理");
            memberMapper.insert(manager);
            workspaceInitializer.initialize(project.getId());
            accessService.invalidateVisibleProjects();
            return project.getId();
        } catch (DuplicateKeyException exception) {
            throw new BizException(409, "项目编号已被使用（已删除项目的编号也会保留）");
        }
    }

    @Transactional
    public void delete(Long id) {
        if (!StpUtil.hasRole("admin")) {
            throw new BizException(403, "只有系统管理员可以删除项目");
        }
        if (DEMO_PROJECT_ID == (id == null ? -1L : id)) {
            throw new BizException(409, "演示项目不能删除");
        }
        ApqpProject project = lifecycleService.lockAlive(id);
        if (!Integer.valueOf(0).equals(project.getBusinessStarted())) {
            throw new BizException(409, "项目已有业务数据或操作记录，不能删除；请保留项目归档");
        }
        deletionGuard.requireEmpty(id);
        // 这里只删除新建项目自动产生的空白骨架；真实业务写入会先将 business_started 置为 1。
        ppapElementMapper.delete(Wrappers.<com.apqp.tools.ppap.entity.PpapElement>lambdaQuery()
                .eq(com.apqp.tools.ppap.entity.PpapElement::getProjectId, id));
        ppapSubmissionMapper.delete(Wrappers.<com.apqp.tools.ppap.entity.PpapSubmission>lambdaQuery()
                .eq(com.apqp.tools.ppap.entity.PpapSubmission::getProjectId, id));
        fmeaHeaderMapper.delete(Wrappers.<com.apqp.tools.fmea.entity.FmeaHeader>lambdaQuery()
                .eq(com.apqp.tools.fmea.entity.FmeaHeader::getProjectId, id));
        deliverableMapper.delete(Wrappers.<com.apqp.tools.apqp.entity.ApqpDeliverable>lambdaQuery()
                .eq(com.apqp.tools.apqp.entity.ApqpDeliverable::getProjectId, id));
        stageMapper.delete(Wrappers.<com.apqp.tools.apqp.entity.ApqpStage>lambdaQuery()
                .eq(com.apqp.tools.apqp.entity.ApqpStage::getProjectId, id));
        memberMapper.delete(Wrappers.<ApqpProjectMember>lambdaQuery()
                .eq(ApqpProjectMember::getProjectId, id));
        visibilityMapper.delete(Wrappers.<ApqpProjectVisibility>lambdaQuery()
                .eq(ApqpProjectVisibility::getProjectId, id));
        projectMapper.deleteById(id);
        accessService.invalidateProject(id);
    }

    @Transactional
    public void setVisibility(Long projectId, boolean hidden) {
        lifecycleService.lockAlive(projectId);
        get(projectId);
        Long userId = StpUtil.getLoginIdAsLong();
        ApqpProjectVisibility preference = visibilityMapper.selectOne(
                Wrappers.<ApqpProjectVisibility>lambdaQuery()
                        .eq(ApqpProjectVisibility::getUserId, userId)
                        .eq(ApqpProjectVisibility::getProjectId, projectId));
        if (preference == null) {
            preference = new ApqpProjectVisibility();
            preference.setUserId(userId);
            preference.setProjectId(projectId);
            preference.setHidden(hidden ? 1 : 0);
            visibilityMapper.insert(preference);
        } else if (!Integer.valueOf(hidden ? 1 : 0).equals(preference.getHidden())) {
            preference.setHidden(hidden ? 1 : 0);
            visibilityMapper.updateById(preference);
        }
    }

    private void requireManagePermission() {
        if (!StpUtil.hasPermission("project.manage")) {
            throw new BizException(403, "没有新建 APQP 项目的权限，需要 project.manage");
        }
    }

    private String operator() {
        Object username = StpUtil.getSession().get("username");
        return username == null ? StpUtil.getLoginIdAsString() : username.toString();
    }

    private String trimRequired(String value, String message) {
        if (!StringUtils.hasText(value)) {
            throw new BizException(message);
        }
        return value.trim();
    }

    private String trim(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    /* ------------------------------------------------------------ 成员 */

    /**
     * 项目成员选择器专用查询。先校验项目成员管理权限，再返回最多 200 个启用用户摘要。
     */
    public List<UserCandidateView> candidateUsers(Long projectId, String keyword) {
        accessService.requireProjectAdmin(projectId);
        var query = Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getStatus, 1)
                .and(StringUtils.hasText(keyword), w -> w
                        .like(SysUser::getUsername, keyword.trim())
                        .or()
                        .like(SysUser::getDisplayName, keyword.trim()))
                .orderByAsc(SysUser::getUsername)
                .last("LIMIT 200");
        List<SysUser> users = userMapper.selectList(query);
        Set<Long> deptIds = users.stream()
                .map(SysUser::getDeptId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> deptNames = deptIds.isEmpty()
                ? Map.of()
                : deptMapper.selectBatchIds(deptIds).stream().collect(Collectors.toMap(
                        SysDept::getId, SysDept::getDeptName, (left, right) -> left));
        return users.stream()
                .map(user -> new UserCandidateView(user.getId(), user.getUsername(),
                        user.getDisplayName(), user.getDeptId() == null ? null : deptNames.get(user.getDeptId())))
                .toList();
    }

    public List<ProjectMemberView> members(Long projectId) {
        accessService.requireMember(projectId);
        List<ApqpProjectMember> members = accessService.membersOf(projectId);
        if (members.isEmpty()) {
            return List.of();
        }
        Map<Long, SysUser> users = userMapper.selectBatchIds(
                        members.stream().map(ApqpProjectMember::getUserId).toList())
                .stream()
                .collect(Collectors.toMap(SysUser::getId, Function.identity()));
        Map<Long, String> deptNames = deptNames(users.values().stream().toList());
        return members.stream().map(member -> {
            SysUser user = users.get(member.getUserId());
            return new ProjectMemberView(
                    member.getId(),
                    member.getUserId(),
                    user == null ? null : user.getUsername(),
                    user == null ? "（已删除用户）" : user.getDisplayName(),
                    user == null || user.getDeptId() == null ? null : deptNames.get(user.getDeptId()),
                    member.getMemberRole());
        }).toList();
    }

    /** 新增成员；同一用户重复添加时更新角色而不是报错。 */
    @Transactional
    public Long addMember(Long projectId, Long userId, String memberRole) {
        lifecycleService.lockAlive(projectId);
        accessService.requireProjectAdmin(projectId);
        if (userId == null) {
            throw new BizException("请选择用户");
        }
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(404, "用户不存在");
        }
        String role = normalizeRole(memberRole);
        ApqpProjectMember existing = accessService.findMember(projectId, userId);
        if (existing != null) {
            existing.setMemberRole(role);
            memberMapper.updateById(existing);
            accessService.invalidateProject(projectId);
            return existing.getId();
        }
        // 唯一索引包含已删除行：直接 insert 会被旧记录撞成 500，恢复旧行即可。
        ApqpProjectMember deleted = memberMapper.findIncludingDeleted(projectId, userId);
        if (deleted != null) {
            memberMapper.restore(deleted.getId(), role);
            accessService.invalidateProject(projectId);
            return deleted.getId();
        }
        ApqpProjectMember member = new ApqpProjectMember();
        member.setProjectId(projectId);
        member.setUserId(userId);
        member.setMemberRole(role);
        memberMapper.insert(member);
        accessService.invalidateProject(projectId);
        return member.getId();
    }

    @Transactional
    public void updateMemberRole(Long projectId, Long userId, String memberRole) {
        lifecycleService.lockAlive(projectId);
        accessService.requireProjectAdmin(projectId);
        ApqpProjectMember member = accessService.findMember(projectId, userId);
        if (member == null) {
            throw new BizException(404, "该用户不是项目成员");
        }
        guardLastManager(projectId, member, "修改");
        member.setMemberRole(normalizeRole(memberRole));
        memberMapper.updateById(member);
        accessService.invalidateProject(projectId);
    }

    @Transactional
    public void removeMember(Long projectId, Long userId) {
        lifecycleService.lockAlive(projectId);
        accessService.requireProjectAdmin(projectId);
        ApqpProjectMember member = accessService.findMember(projectId, userId);
        if (member == null) {
            throw new BizException(404, "该用户不是项目成员");
        }
        guardLastManager(projectId, member, "移除");
        memberMapper.deleteById(member.getId());
        accessService.invalidateProject(projectId);
    }

    private void guardLastManager(Long projectId, ApqpProjectMember target, String action) {
        if (!"项目经理".equals(target.getMemberRole())) {
            return;
        }
        Long others = memberMapper.selectCount(Wrappers.<ApqpProjectMember>lambdaQuery()
                .eq(ApqpProjectMember::getProjectId, projectId)
                .eq(ApqpProjectMember::getMemberRole, "项目经理")
                .ne(ApqpProjectMember::getId, target.getId()));
        if (others == null || others == 0) {
            throw new BizException("项目至少需要保留一名项目经理，不能" + action + "最后一名");
        }
    }

    private String normalizeRole(String memberRole) {
        if (!StringUtils.hasText(memberRole)) {
            return DEFAULT_MEMBER_ROLE;
        }
        String trimmed = memberRole.trim();
        if (!MEMBER_ROLES.contains(trimmed)) {
            throw new BizException("成员角色只能是 项目经理 / 成员 / 只读");
        }
        return trimmed;
    }

    private Map<Long, String> deptNames(List<SysUser> users) {
        List<Long> deptIds = users.stream()
                .map(SysUser::getDeptId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (deptIds.isEmpty()) {
            return Map.of();
        }
        return deptMapper.selectBatchIds(deptIds).stream()
                .collect(Collectors.toMap(SysDept::getId, SysDept::getDeptName, (a, b) -> a));
    }
}
