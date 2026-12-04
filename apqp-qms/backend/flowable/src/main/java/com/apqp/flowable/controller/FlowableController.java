package com.apqp.flowable.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.apqp.common.core.R;
import com.apqp.flowable.dto.ProcessDefinitionView;
import com.apqp.flowable.dto.TaskView;
import com.apqp.flowable.service.ApqpFlowService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/flowable")
@RequiredArgsConstructor
public class FlowableController {

    private final ApqpFlowService flowService;

    @GetMapping("/definitions")
    public R<List<ProcessDefinitionView>> definitions() {
        return R.ok(flowService.definitions());
    }

    /** 部署流程定义：属于运维/管理动作，不能由普通业务账号触发。 */
    @PostMapping("/deploy")
    @SaCheckPermission("project.manage")
    public R<String> deploy(@RequestParam String resource) {
        return R.ok(flowService.deployClasspath(resource).getId());
    }

    /** 发起流程：需要门径填写权限，与「提交评审」属于同一类动作。 */
    @PostMapping("/start")
    @SaCheckPermission("gate.fill")
    public R<String> start(@RequestParam String processKey,
                           @RequestParam(required = false) String businessKey,
                           @RequestBody(required = false) Map<String, Object> variables) {
        return R.ok(flowService.start(processKey, businessKey, variables == null ? Map.of() : variables));
    }

    /**
     * 待办列表。默认只看自己的任务；查看/指定他人任务需要门径判定权限。
     */
    @GetMapping("/tasks")
    public R<List<TaskView>> tasks(@RequestParam(required = false) String assignee) {
        return R.ok(flowService.tasks(assignee));
    }

    /** 办理任务：服务层校验办理人必须是当前登录人。 */
    @PostMapping("/tasks/{taskId}/complete")
    public R<Void> complete(@PathVariable String taskId,
                            @RequestBody(required = false) Map<String, Object> variables) {
        flowService.complete(taskId, variables == null ? Map.of() : variables);
        return R.ok();
    }
}
