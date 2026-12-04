package com.apqp.tools.project.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.apqp.common.core.R;
import com.apqp.system.dto.UserCandidateView;
import com.apqp.tools.project.dto.ProjectForceDeleteRequest;
import com.apqp.tools.project.dto.ProjectMemberSaveRequest;
import com.apqp.tools.project.dto.ProjectMemberView;
import com.apqp.tools.project.dto.ProjectSaveRequest;
import com.apqp.tools.project.dto.ProjectVisibilityRequest;
import com.apqp.tools.project.entity.ApqpProject;
import com.apqp.tools.project.service.ApqpProjectService;
import com.apqp.tools.project.service.ProjectForceDeleteService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/projects")
@RequiredArgsConstructor
public class ApqpProjectController {

    private final ApqpProjectService projectService;
    private final ProjectForceDeleteService forceDeleteService;

    /** 项目列表：只返回当前用户可见的项目（data_scope=ALL 时返回全部）。 */
    @GetMapping
    public R<List<ApqpProject>> list(@RequestParam(required = false) String keyword,
                                     @RequestParam(defaultValue = "false") boolean includeHidden) {
        return R.ok(projectService.list(keyword, includeHidden));
    }

    @PostMapping
    @SaCheckPermission("project.manage")
    public R<Long> create(@Valid @RequestBody ProjectSaveRequest request) {
        return R.ok(projectService.create(request));
    }

    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable Long id) {
        projectService.delete(id);
        return R.ok();
    }

    /** 受控强删预览：逐表统计项目级记录，供管理员确认。 */
    @GetMapping("/{id}/force-delete/preview")
    @SaCheckPermission("project.manage")
    public R<ProjectForceDeleteService.Preview> forceDeletePreview(@PathVariable Long id) {
        return R.ok(forceDeleteService.preview(id));
    }

    /** 受控强删：必须输入项目编号；仅在管理员明确确认后调用。 */
    @PostMapping("/{id}/force-delete")
    @SaCheckPermission("project.manage")
    public R<ProjectForceDeleteService.Result> forceDelete(
            @PathVariable Long id,
            @Valid @RequestBody ProjectForceDeleteRequest request) {
        return R.ok(forceDeleteService.forceDelete(id, request.confirmCode(), request.reason()));
    }

    @PutMapping("/{id}/visibility")
    public R<Void> visibility(@PathVariable Long id, @Valid @RequestBody ProjectVisibilityRequest request) {
        projectService.setVisibility(id, request.hidden());
        return R.ok();
    }

    @GetMapping("/{id}")
    public R<ApqpProject> detail(@PathVariable Long id) {
        return R.ok(projectService.get(id));
    }

    /* ---------------------------------------------------------- 项目成员 */

    /** 候选用户仅对该项目的项目经理/跨项目管理员开放。 */
    @GetMapping("/{id}/candidate-users")
    public R<List<UserCandidateView>> candidateUsers(@PathVariable Long id,
                                                     @RequestParam(required = false) String keyword) {
        return R.ok(projectService.candidateUsers(id, keyword));
    }

    /** 成员列表。项目成员或跨项目视角可读。 */
    @GetMapping("/{id}/members")
    public R<List<ProjectMemberView>> members(@PathVariable Long id) {
        return R.ok(projectService.members(id));
    }

    /** 新增成员（同一用户重复添加时更新角色）。需要项目经理或管理员。 */
    @PostMapping("/{id}/members")
    public R<Long> addMember(@PathVariable Long id,
                             @Valid @RequestBody ProjectMemberSaveRequest request) {
        return R.ok(projectService.addMember(id, request.userId(), request.memberRole()));
    }

    /** 修改成员角色。 */
    @PutMapping("/{id}/members/{userId}")
    public R<Void> updateMember(@PathVariable Long id,
                                @PathVariable Long userId,
                                @RequestBody Map<String, String> body) {
        projectService.updateMemberRole(id, userId, body.get("memberRole"));
        return R.ok();
    }

    /** 移除成员（最后一名项目经理不能移除）。 */
    @DeleteMapping("/{id}/members/{userId}")
    public R<Void> removeMember(@PathVariable Long id, @PathVariable Long userId) {
        projectService.removeMember(id, userId);
        return R.ok();
    }
}
