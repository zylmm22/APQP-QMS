package com.apqp.flowable.service;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.flowable.dto.ProcessDefinitionView;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.flowable.dto.TaskView;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.repository.Deployment;
import org.flowable.engine.repository.DeploymentBuilder;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.task.api.Task;
import org.flowable.task.api.TaskQuery;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Flowable 8 门径流程的最小封装。
 *
 * <p>Phase 1 只提供流程定义部署、发起、任务查询与办理；
 * Phase 3 再补 APQP 五阶段 Gate 的 BPMN 与硬性卡点校验。</p>
 *
 * <p><b>为何统一关闭 Schema 校验：</b>Flowable 部署时用自带的 BPMN20.xsd 校验 XML，
 * 而该 XSD 位于 flowable-bpmn-converter 依赖 jar 内；打成 Spring Boot 可执行 jar 后
 * 它处于嵌套 jar 中，JDK 的 XSD 解析器无法解析其相对 import，会抛
 * {@code src-resolve: 无法将名称 'extension' 解析为 'element declaration'}。
 * 关闭 Schema 校验后 Flowable 仍执行自身的流程语义校验，流程可执行性不受影响。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ApqpFlowService {

    private final RepositoryService repositoryService;
    private final RuntimeService runtimeService;
    private final TaskService taskService;
    private final ProjectAccessService projectAccessService;

    public List<ProcessDefinitionView> definitions() {
        return repositoryService.createProcessDefinitionQuery()
                .latestVersion()
                .orderByProcessDefinitionKey().asc()
                .list()
                .stream()
                .map(this::toView)
                .toList();
    }

    /** 部署 classpath 下的 BPMN；同一 key 已存在时不重复部署。 */
    public Deployment deployClasspath(String resource) {
        DeploymentBuilder builder = repositoryService.createDeployment()
                .name(resource)
                .addClasspathResource(resource)
                .disableSchemaValidation();
        return builder.deploy();
    }

    public String deployIfAbsent(String resource, String processKey) {
        ProcessDefinition existing = repositoryService.createProcessDefinitionQuery()
                .processDefinitionKey(processKey)
                .latestVersion()
                .singleResult();
        if (existing != null) {
            return existing.getDeploymentId();
        }
        Deployment deployment = deployClasspath(resource);
        log.info("已部署流程定义 {}（deploymentId={}）", processKey, deployment.getId());
        return deployment.getId();
    }

    public String start(String processKey, String businessKey, Map<String, Object> variables) {
        Map<String, Object> safeVariables = variables == null
                ? new HashMap<>()
                : new HashMap<>(variables);
        Long projectId = resolveProjectId(businessKey, safeVariables);
        projectAccessService.requireWritableMember(projectId);
        safeVariables.put("projectId", projectId);

        String normalizedBusinessKey = normalizeBusinessKey(projectId, businessKey);
        ProcessInstance instance = runtimeService.startProcessInstanceByKey(
                processKey, normalizedBusinessKey, safeVariables);
        return instance.getId();
    }

    /**
     * 待办查询。
     *
     * <p>默认只看自己的待办；只有具备门径判定权限的人才能查看或指定他人待办，
     * 否则普通账号能一次拿到全系统所有审批任务（含主任人）。</p>
     */
    public List<TaskView> tasks(String assignee) {
        String current = currentAssignee();
        boolean canSeeAll = StpUtil.hasPermission("gate.decide")
                || StpUtil.hasPermission("project.manage");
        TaskQuery query = taskService.createTaskQuery()
                .active()
                .orderByTaskCreateTime().desc();
        if (StringUtils.hasText(assignee)) {
            if (!canSeeAll && !isSelf(assignee)) {
                throw new BizException(403, "只能查看自己的待办；查看他人待办需要门径判定权限");
            }
            query.taskAssignee(assignee);
        } else if (!canSeeAll) {
            query.taskAssignee(current);
        }
        return query.list().stream()
                // 任务查询不能只按 assignee 过滤：管理员也只能看到自己有项目权限的任务。
                .map(task -> new TaskProject(task, projectIdForTask(task)))
                .filter(item -> item.projectId() != null
                        && projectAccessService.canAccess(item.projectId()))
                .map(TaskProject::task)
                .map(this::toView)
                .toList();
    }

    /**
     * 办理任务。
     *
     * <p>Flowable 的 {@code complete(taskId)} 不校验办理人，只要知道 taskId 就能代办；
     * 因此必须在这里比对任务的 assignee 与当前登录人，否则任何登录账号都能推进别人的审批。</p>
     */
    public void complete(String taskId, Map<String, Object> variables) {
        Task task = taskService.createTaskQuery().taskId(taskId).singleResult();
        if (task == null) {
            throw new BizException(404, "任务不存在或已办理：" + taskId);
        }
        ProcessInstance instance = runtimeService.createProcessInstanceQuery()
                .processInstanceId(task.getProcessInstanceId())
                .singleResult();
        Long projectId = projectIdForInstance(instance);
        if (projectId == null) {
            throw new BizException(403, "任务缺少有效项目归属，拒绝办理");
        }
        projectAccessService.requireWritableMember(projectId);

        Map<String, Object> safeVariables = variables == null
                ? new HashMap<>()
                : new HashMap<>(variables);
        Long payloadProjectId = projectIdFromValue(safeVariables.get("projectId"));
        if (payloadProjectId != null && !projectId.equals(payloadProjectId)) {
            throw new BizException(403, "任务变量的项目归属与流程不一致");
        }
        safeVariables.put("projectId", projectId);

        boolean privileged = StpUtil.hasPermission("gate.decide")
                || StpUtil.hasPermission("project.manage");
        if (StringUtils.hasText(task.getAssignee()) && !isSelf(task.getAssignee())) {
            if (!privileged) {
                throw new BizException(403, "只能办理分配给自己的任务（当前任务办理人：" + task.getAssignee() + "）");
            }
            // 有门径判定权限的人代办时，把办理人改成自己，审计记录才说得清是谁批的
            taskService.setAssignee(taskId, currentAssignee());
        }
        taskService.complete(taskId, safeVariables);
    }

    /**
     * 从流程变量或业务键解析项目 ID；新流程必须至少提供其中一种。
     * 业务键支持 {@code project:<id>:...}、{@code projectId:<id>:...} 和纯数字 ID。
     */
    private Long resolveProjectId(String businessKey, Map<String, Object> variables) {
        Long variableProjectId = projectIdFromValue(variables.get("projectId"));
        Long businessProjectId = projectIdFromBusinessKey(businessKey);
        if (variableProjectId != null && businessProjectId != null
                && !variableProjectId.equals(businessProjectId)) {
            throw new BizException(400, "流程变量与业务键的项目归属不一致");
        }
        Long projectId = variableProjectId != null ? variableProjectId : businessProjectId;
        if (projectId == null) {
            throw new BizException(400, "流程必须携带 projectId 或带项目 ID 的 businessKey");
        }
        return projectId;
    }

    private Long projectIdForTask(Task task) {
        ProcessInstance instance = runtimeService.createProcessInstanceQuery()
                .processInstanceId(task.getProcessInstanceId())
                .singleResult();
        return projectIdForInstance(instance);
    }

    private Long projectIdForInstance(ProcessInstance instance) {
        if (instance == null) {
            return null;
        }
        Long variableProjectId = projectIdFromValue(runtimeService.getVariable(instance.getId(), "projectId"));
        Long businessProjectId = projectIdFromBusinessKey(instance.getBusinessKey());
        if (variableProjectId != null && businessProjectId != null
                && !variableProjectId.equals(businessProjectId)) {
            log.warn("流程实例 {} 的项目变量与 businessKey 不一致，拒绝按项目归属处理", instance.getId());
            return null;
        }
        return variableProjectId != null ? variableProjectId : businessProjectId;
    }

    private Long projectIdFromBusinessKey(String businessKey) {
        if (!StringUtils.hasText(businessKey)) {
            return null;
        }
        String key = businessKey.trim();
        if (key.matches("\\d+")) {
            return parseProjectId(key, businessKey);
        }
        String prefix = null;
        if (key.startsWith("project:")) {
            prefix = "project:";
        } else if (key.startsWith("projectId:")) {
            prefix = "projectId:";
        }
        if (prefix == null) {
            return null;
        }
        int start = prefix.length();
        int end = key.indexOf(':', start);
        String token = end < 0 ? key.substring(start) : key.substring(start, end);
        return parseProjectId(token, businessKey);
    }

    private Long projectIdFromValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return parseProjectId(number.toString(), number.toString());
        }
        if (value instanceof String text && StringUtils.hasText(text)) {
            return parseProjectId(text.trim(), text);
        }
        throw new BizException(400, "projectId 必须是正整数");
    }

    private Long parseProjectId(String value, String source) {
        try {
            return validateProjectId(Long.parseLong(value), source);
        } catch (NumberFormatException exception) {
            throw new BizException(400, "无效的项目 ID：" + source);
        }
    }

    private Long validateProjectId(long projectId, String source) {
        if (projectId <= 0) {
            throw new BizException(400, "无效的项目 ID：" + source);
        }
        return projectId;
    }

    private String normalizeBusinessKey(Long projectId, String businessKey) {
        if (!StringUtils.hasText(businessKey)) {
            return "project:" + projectId;
        }
        String key = businessKey.trim();
        if (key.matches("\\d+")) {
            return "project:" + projectId;
        }
        if (key.startsWith("project:") || key.startsWith("projectId:")) {
            int start = key.indexOf(':') + 1;
            int end = key.indexOf(':', start);
            String suffix = end < 0 ? "" : key.substring(end + 1);
            return StringUtils.hasText(suffix)
                    ? "project:" + projectId + ":" + suffix
                    : "project:" + projectId;
        }
        return "project:" + projectId + ":" + key;
    }

    /**
     * 任务的 assignee 沿用业务约定写「用户名」（BPMN 里是 {@code ${reviewer}}），
     * 而 Sa-Token 的登录 ID 是雪花号；两种写法都算本人。
     */
    private boolean isSelf(String assignee) {
        return assignee != null
                && (assignee.equals(currentAssignee()) || assignee.equals(StpUtil.getLoginIdAsString()));
    }

    /** 当前登录人的用户名（会话里缓存的），取不到时退回登录 ID。 */
    private String currentAssignee() {
        Object username = StpUtil.getSession().get("username");
        return username == null ? StpUtil.getLoginIdAsString() : username.toString();
    }

    private ProcessDefinitionView toView(ProcessDefinition definition) {
        return new ProcessDefinitionView(
                definition.getId(),
                definition.getKey(),
                definition.getName(),
                definition.getVersion(),
                definition.getDeploymentId(),
                definition.isSuspended());
    }

    private TaskView toView(Task task) {
        return new TaskView(
                task.getId(),
                task.getName(),
                task.getTaskDefinitionKey(),
                task.getProcessInstanceId(),
                task.getAssignee(),
                task.getCreateTime());
    }

    private record TaskProject(Task task, Long projectId) {
    }
}
