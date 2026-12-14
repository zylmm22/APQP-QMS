package com.apqp.tools.apqp.service;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.project.service.ProjectLifecycleService;
import com.apqp.tools.apqp.dto.DeliverableSaveRequest;
import com.apqp.tools.apqp.dto.DeliverableView;
import com.apqp.tools.apqp.dto.ProjectOverview;
import com.apqp.tools.apqp.dto.StageView;
import com.apqp.tools.apqp.entity.ApqpDeliverable;
import com.apqp.tools.apqp.entity.ApqpStage;
import com.apqp.tools.apqp.mapper.ApqpDeliverableMapper;
import com.apqp.tools.apqp.mapper.ApqpStageMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * APQP 门径与交付物。
 *
 * <p>门径硬性卡点：本阶段所有必选交付物「已批准」之前，不允许通过门径进入下一阶段。
 * 交付物状态机：未开始 → 编制中 → 待审批 →（批准）已批准 /（退回）已退回 → 编制中。</p>
 */
@Service
@RequiredArgsConstructor
public class ApqpGateService {

    public static final Set<String> STAGE_STATUS = Set.of("未开始", "进行中", "已完成");
    private static final Set<String> GATE_STATUS = Set.of("待评审", "已通过", "已退回");

    private final ApqpStageMapper stageMapper;
    private final ApqpDeliverableMapper deliverableMapper;
    private final FormSchemaService formSchemaService;
    private final FormDataBinder formDataBinder;
    private final com.apqp.tools.apqp.export.DeliverableExportService deliverableExportService;
    private final DeliverablePermission deliverablePermission;
    private final ProjectLifecycleService projectLifecycleService;
    private final ProjectAccessService projectAccessService;

    public ProjectOverview overview(Long projectId) {
        projectAccessService.requireMember(projectId);
        List<ApqpStage> stages = stageMapper.selectList(Wrappers.<ApqpStage>lambdaQuery()
                .eq(ApqpStage::getProjectId, projectId)
                .orderByAsc(ApqpStage::getPhase));
        if (stages.isEmpty()) {
            throw new BizException(404, "项目尚未建立 APQP 阶段");
        }
        List<ApqpDeliverable> deliverables = deliverableMapper.selectList(
                Wrappers.<ApqpDeliverable>lambdaQuery()
                        .eq(ApqpDeliverable::getProjectId, projectId)
                        .orderByAsc(ApqpDeliverable::getPhase)
                        .orderByAsc(ApqpDeliverable::getCode));

        Map<Integer, List<DeliverableView>> byPhase = new LinkedHashMap<>();
        int approvedTotal = 0;
        int pendingTotal = 0;
        for (ApqpDeliverable deliverable : deliverables) {
            byPhase.computeIfAbsent(deliverable.getPhase(), key -> new ArrayList<>())
                    .add(toView(deliverable));
            if ("已批准".equals(deliverable.getStatus())) {
                approvedTotal++;
            }
            if ("待审批".equals(deliverable.getStatus())) {
                pendingTotal++;
            }
        }

        List<StageView> views = stages.stream()
                .map(stage -> StageView.of(stage,
                        byPhase.getOrDefault(stage.getPhase(), List.of())))
                .toList();

        int currentPhase = stages.stream()
                .filter(stage -> !"已完成".equals(stage.getStatus()))
                .map(ApqpStage::getPhase)
                .findFirst()
                .orElse(stages.get(stages.size() - 1).getPhase());

        return new ProjectOverview(
                projectId,
                currentPhase,
                stages.stream().mapToInt(stage -> "已完成".equals(stage.getStatus()) ? 1 : 0).sum(),
                deliverables.size(),
                approvedTotal,
                pendingTotal,
                views);
    }

    public List<StageView> stages(Long projectId) {
        return overview(projectId).stages();
    }

    /* ------------------------------------------------------- 交付物 */

    /**
     * 保存交付物。有表单模板的走结构化存储；无模板的回退到纯文本 content。
     * 只要填了任何内容就进入「编制中」，避免大量未开始的交付物被误判为已开工。
     */
    @Transactional
    public void updateDeliverable(Long id, DeliverableSaveRequest request, String operator) {
        ApqpDeliverable deliverable = requireDeliverableForWrite(id);
        deliverablePermission.requireEdit(deliverable);
        if ("待审批".equals(deliverable.getStatus()) || "已批准".equals(deliverable.getStatus())) {
            throw new BizException("交付物处于「" + deliverable.getStatus() + "」，请先退回再修改");
        }
        if (StringUtils.hasText(request.name())) {
            deliverable.setName(request.name().trim());
        }
        deliverable.setOwner(request.owner());
        // isRequired 是门径卡点依据，只能由种子数据决定；请求体不再包含该字段
        deliverable.setContent(request.content());
        deliverable.setRejectReason(null);

        var schema = formSchemaService.find(deliverable.getCode()).orElse(null);
        if (schema != null) {
            String dataJson = formDataBinder.build(schema, request.fields(), request.tables(),
                    request.sign(), deliverable.getDataJson());
            // 普通保存不丢同步来源：页面上的「建议重新同步」依赖 _sync.at
            dataJson = formDataBinder.preserveSync(deliverable.getDataJson(), dataJson);
            deliverable.setDataJson(dataJson);
            deliverable.setFormRev(schema.getRev());
            // 预置行不算填写，只有人真正填了必填项才认为开工
            boolean touched = formDataBinder.completeness(schema, dataJson).filled() > 0;
            if (StringUtils.hasText(request.content()) || touched) {
                deliverable.setStatus("编制中");
            }
        } else if (StringUtils.hasText(request.content())) {
            deliverable.setStatus("编制中");
        }
        deliverableMapper.updateById(deliverable);
    }

    @Transactional
    public void submit(Long id, String operator) {
        ApqpDeliverable deliverable = requireDeliverableForWrite(id);
        deliverablePermission.requireEdit(deliverable);
        if ("已批准".equals(deliverable.getStatus())) {
            throw new BizException("交付物已批准，无需重复提交");
        }
        // 已提交待审批的不能再提交一次：否则任何人都能把 submittedBy 改成自己，
        // 「不能批准自己提交的交付物」就形同虚设——先提交一次再批准即可绕过。
        // 要改内容必须由审批人退回，退回后重新提交时提交人才会更新，这是符合预期的。
        if ("待审批".equals(deliverable.getStatus())) {
            throw new BizException(409, "交付物已提交待审批，不能重复提交；如需修改请先由审批人退回");
        }
        var schema = formSchemaService.find(deliverable.getCode()).orElse(null);
        if (schema != null) {
            // 结构化表单：按模板的必填项校验，缺项直接列出，不让半成品进入审批
            formDataBinder.validate(schema, deliverable.getDataJson());
        } else if (!StringUtils.hasText(deliverable.getContent())) {
            throw new BizException("交付物内容为空，不能提交审批");
        }
        // 条件更新，而不是「读到什么就信什么」：两个请求同时通过上面的检查时，
        // 只有第一条能把状态从非「待审批」改成「待审批」；第二条受影响行数为 0，
        // 按冲突返回而不是让后到的覆盖先到的提交人。
        LocalDateTime now = LocalDateTime.now();
        int updated = deliverableMapper.update(null, Wrappers.<ApqpDeliverable>lambdaUpdate()
                .eq(ApqpDeliverable::getId, id)
                .ne(ApqpDeliverable::getStatus, "待审批")
                .ne(ApqpDeliverable::getStatus, "已批准")
                .set(ApqpDeliverable::getStatus, "待审批")
                .set(ApqpDeliverable::getSubmittedBy, operator)
                .set(ApqpDeliverable::getSubmittedAt, now));
        if (updated == 0) {
            throw new BizException(409, "交付物已被提交或已批准，请刷新后再操作");
        }
    }

    @Transactional
    public void approve(Long id, String operator) {
        ApqpDeliverable deliverable = requireDeliverableForWrite(id);
        deliverablePermission.requireApprove(deliverable);
        requireNotSelfSubmitted(deliverable, operator, "批准");
        if (!"待审批".equals(deliverable.getStatus())) {
            throw new BizException("只有「待审批」的交付物可以批准，当前状态：" + deliverable.getStatus());
        }
        // 显式 set：批准要同时清掉上一次退回的人和原因，updateById 会跳过 null。
        // 条件更新：并发审批/退回时只有先到的能改，后到的按冲突返回。
        LocalDateTime now = LocalDateTime.now();
        int updated = deliverableMapper.update(null, Wrappers.<ApqpDeliverable>lambdaUpdate()
                .eq(ApqpDeliverable::getId, deliverable.getId())
                .eq(ApqpDeliverable::getStatus, "待审批")
                .set(ApqpDeliverable::getStatus, "已批准")
                .set(ApqpDeliverable::getApprovedBy, operator)
                .set(ApqpDeliverable::getApprovedAt, now)
                .set(ApqpDeliverable::getRejectedBy, null)
                .set(ApqpDeliverable::getRejectedAt, null)
                .set(ApqpDeliverable::getRejectReason, null));
        if (updated == 0) {
            throw new BizException(409, "交付物状态已被他人修改，请刷新后再操作");
        }
    }

    @Transactional
    public void reject(Long id, String reason, String operator) {
        ApqpDeliverable deliverable = requireDeliverableForWrite(id);
        deliverablePermission.requireApprove(deliverable);
        requireNotSelfSubmitted(deliverable, operator, "退回");
        if (!"待审批".equals(deliverable.getStatus())) {
            throw new BizException("只有「待审批」的交付物可以退回，当前状态：" + deliverable.getStatus());
        }
        if (!StringUtils.hasText(reason)) {
            throw new BizException("退回必须说明原因");
        }
        // 退回写 rejected_*，不再冒用 approved_*：否则报表会把「被退回」算成一次审批，
        // 审批人/审批时间也指向了退回操作。旧的审批记录一并清空。
        int updated = deliverableMapper.update(null, Wrappers.<ApqpDeliverable>lambdaUpdate()
                .eq(ApqpDeliverable::getId, deliverable.getId())
                .eq(ApqpDeliverable::getStatus, "待审批")
                .set(ApqpDeliverable::getStatus, "已退回")
                .set(ApqpDeliverable::getRejectReason, reason)
                .set(ApqpDeliverable::getRejectedBy, operator)
                .set(ApqpDeliverable::getRejectedAt, LocalDateTime.now())
                .set(ApqpDeliverable::getApprovedBy, null)
                .set(ApqpDeliverable::getApprovedAt, null));
        if (updated == 0) {
            throw new BizException(409, "交付物状态已被他人修改，请刷新后再操作");
        }
    }

    /* ------------------------------------------------------- 门径 */

    @Transactional
    public StageView reviewGate(Long stageId, String decision, String comment, String operator) {
        if (!GATE_STATUS.contains(decision)) {
            throw new BizException("评审结论只能是 已通过 / 已退回");
        }
        ApqpStage stage = stageMapper.selectById(stageId);
        if (stage == null) {
            throw new BizException(404, "阶段不存在");
        }
        projectLifecycleService.beginBusinessWrite(stage.getProjectId());
        stage = stageMapper.selectById(stageId);
        if (stage == null) {
            throw new BizException(404, "阶段不存在");
        }
        requireCurrentStage(stage, decision);
        boolean withdrawing = "已通过".equals(stage.getGateStatus()) && "已退回".equals(decision);

        List<ApqpDeliverable> deliverables = deliverableMapper.selectList(
                Wrappers.<ApqpDeliverable>lambdaQuery()
                        .eq(ApqpDeliverable::getProjectId, stage.getProjectId())
                        .eq(ApqpDeliverable::getPhase, stage.getPhase()));

        if ("已通过".equals(decision)) {
            List<String> blocking = deliverables.stream()
                    .filter(item -> item.getIsRequired() != null && item.getIsRequired() == 1)
                    .filter(item -> !"已批准".equals(item.getStatus()))
                    .map(item -> item.getCode() + " " + item.getName() + "（" + item.getStatus() + "）")
                    .toList();
            if (!blocking.isEmpty()) {
                throw new BizException("必选交付物未全部批准，不能通过门径：" + String.join("；", blocking));
            }
            stage.setStatus("已完成");
            stage.setFinishedAt(LocalDateTime.now());
        } else {
            stage.setStatus("进行中");
            stage.setFinishedAt(null);
        }

        // 乐观锁：以「读到时的 gateStatus」作为更新前提，而不是「不等于新值」。
        // 两个人同时点「通过」时，只有先到的能把状态改掉；后到的读到的还是旧值、
        // 前提不成立，受影响行数为 0，按冲突返回，避免把 gateReviewedAt 覆盖成更晚的时间。
        // 用「不等于新值」会把「已退回 → 再退回」这类同值重入误判成冲突。
        String expectedGate = stage.getGateStatus();
        LocalDateTime reviewedAt = LocalDateTime.now();
        int updated = stageMapper.update(null, Wrappers.<ApqpStage>lambdaUpdate()
                .eq(ApqpStage::getId, stage.getId())
                .eq(expectedGate != null, ApqpStage::getGateStatus, expectedGate)
                .isNull(expectedGate == null, ApqpStage::getGateStatus)
                .set(ApqpStage::getStatus, stage.getStatus())
                .set(ApqpStage::getFinishedAt, stage.getFinishedAt())
                .set(ApqpStage::getGateStatus, decision)
                .set(ApqpStage::getGateReviewer, operator)
                .set(ApqpStage::getGateReviewedAt, reviewedAt)
                .set(ApqpStage::getGateComment, comment));
        if (updated == 0) {
            throw new BizException(409, "阶段状态已被他人修改，请刷新后再评审");
        }
        stage.setGateStatus(decision);
        stage.setGateReviewer(operator);
        stage.setGateReviewedAt(reviewedAt);
        stage.setGateComment(comment);

        ApqpStage next = stageMapper.selectOne(Wrappers.<ApqpStage>lambdaQuery()
                .eq(ApqpStage::getProjectId, stage.getProjectId())
                .eq(ApqpStage::getPhase, stage.getPhase() + 1));
        if ("已通过".equals(decision)) {
            // 通过后激活下一阶段
            if (next != null && "未开始".equals(next.getStatus())) {
                next.setStatus("进行中");
                next.setStartedAt(LocalDateTime.now());
                stageMapper.updateById(next);
            }
        } else if (withdrawing && next != null && "进行中".equals(next.getStatus())) {
            // 撤回已通过的门径时，下一阶段是上一阶段通过时自动开始、还没做任何事的，
            // 一并退回「未开始」；否则会留下一个「前置阶段没完成但后置阶段已在做」的错乱状态。
            // 已经有门径记录或已填了交付物的不动——那是真在做了，不该被别人的撤回抹掉。
            boolean untouched = !"已通过".equals(next.getGateStatus())
                    && !"已退回".equals(next.getGateStatus())
                    && deliverableMapper.selectCount(Wrappers.<ApqpDeliverable>lambdaQuery()
                    .eq(ApqpDeliverable::getProjectId, next.getProjectId())
                    .eq(ApqpDeliverable::getPhase, next.getPhase())
                    .ne(ApqpDeliverable::getStatus, "未开始")) == 0;
            if (untouched) {
                next.setStatus("未开始");
                next.setStartedAt(null);
                stageMapper.updateById(next);
            }
        }

        return StageView.of(stage, deliverables.stream().map(this::toView).toList());
    }

    /** 交付物详情：附表单模板，供前端编辑器渲染。查看需 doc.view 或该交付物的编辑/审批权限。 */
    public java.util.Map<String, Object> deliverableDetail(Long id) {
        ApqpDeliverable deliverable = requireDeliverable(id);
        deliverablePermission.requireView(deliverable);
        var schema = formSchemaService.find(deliverable.getCode()).orElse(null);
        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("deliverable", toView(deliverable));
        result.put("schema", schema);
        return result;
    }

    public List<com.apqp.tools.apqp.dto.FormSchema> formSchemas() {
        return formSchemaService.all();
    }

    /** 导出为 Word / Excel，供纸质归档。导出属于读取，同样受查看权限约束。 */
    public com.apqp.tools.apqp.export.DeliverableExportService.ExportedFile export(Long id, String format) {
        ApqpDeliverable deliverable = requireDeliverable(id);
        deliverablePermission.requireView(deliverable);
        return deliverableExportService.export(deliverable, format);
    }

    private DeliverableView toView(ApqpDeliverable deliverable) {
        var schema = formSchemaService.find(deliverable.getCode()).orElse(null);
        DeliverableView view;
        if (schema == null) {
            view = DeliverableView.of(deliverable);
        } else {
            var completeness = formDataBinder.completeness(schema, deliverable.getDataJson());
            view = DeliverableView.of(deliverable, formDataBinder.asMap(deliverable.getDataJson()),
                    true, completeness.filled(), completeness.total(),
                    completeness.percent(), completeness.missing());
        }
        return redactIfNoView(deliverable, view);
    }

    /**
     * 列表/概览只下发状态与完整度，正文由详情接口在校验查看权限后单独给。
     *
     * <p>否则「登录即可读全部交付物正文」——写操作有权限点、读却是敞开的。
     * 这里保留 name/status/完整度，是为了让无查看权限的人仍能看到本阶段还剩哪些表没批；
     * 正文（一句话结论 + 表单数据）一律置空。</p>
     */
    private DeliverableView redactIfNoView(ApqpDeliverable deliverable, DeliverableView view) {
        if (deliverablePermission.canView(deliverable)) {
            return view;
        }
        return new DeliverableView(
                view.id(), view.code(), view.name(), view.owner(), view.isRequired(),
                view.status(), view.version(), null, null, view.formRev(), view.formAvailable(),
                view.filled(), view.requiredTotal(), view.percent(), view.missing(),
                view.submittedBy(), view.submittedAt(), view.approvedBy(), view.approvedAt(),
                view.rejectedBy(), view.rejectedAt(), view.rejectReason());
    }

    private ApqpDeliverable requireDeliverableForWrite(Long id) {
        ApqpDeliverable deliverable = requireDeliverable(id);
        projectLifecycleService.beginBusinessWrite(deliverable.getProjectId());
        return requireDeliverable(id);
    }

    private ApqpDeliverable requireDeliverable(Long id) {
        ApqpDeliverable deliverable = deliverableMapper.selectById(id);
        if (deliverable == null) {
            throw new BizException(404, "交付物不存在");
        }
        return deliverable;
    }

    /**
     * 门径评审的状态机约束。
     *
     * <p>合法转移只有两条：</p>
     * <ul>
     *   <li>进行中 + 待评审/已退回 → 已通过或已退回</li>
     *   <li>已完成 + 已通过 → 已退回（<b>唯一</b>的「撤回已通过门径」路径）</li>
     * </ul>
     *
     * <p>第二条是必须留的：门径通过后才发现交付物有错时，如果没有退回路径，
     * 这个阶段就永久锁死，错误只能靠新建项目绕开。但已经「已通过」时不能再判「已通过」
     * ——那等于把归档时间戳改成今天，让评审记录失去意义。</p>
     *
     * <p>「未开始」的阶段一律不允许判定：它还没进入策划，跳过前置阶段属于越权推进。</p>
     */
    private void requireCurrentStage(ApqpStage stage, String decision) {
        if ("未开始".equals(stage.getStatus())) {
            throw new BizException(409, "阶段「" + stage.getName()
                    + "」尚未开始，不能评审；请先完成上一阶段门径");
        }
        if ("已通过".equals(stage.getGateStatus())) {
            if (!"已退回".equals(decision)) {
                throw new BizException(409, "阶段「" + stage.getName()
                        + "」已通过门径，不能重复评审；如需重新评审请先执行「退回」");
            }
            if (!"已完成".equals(stage.getStatus())) {
                throw new BizException(409, "阶段「" + stage.getName()
                        + "」状态为「" + stage.getStatus() + "」，不能退回");
            }
            return;
        }
        if (!"进行中".equals(stage.getStatus())) {
            throw new BizException(409, "只有「进行中」的阶段可以评审，当前状态："
                    + stage.getStatus());
        }
    }

    /**
     * 职责分离：普通用户不得审批（或退回）自己提交的交付物；启用的 admin 角色例外。
     *
     * <p>APQP 要求「编制 → 审核 → 批准」由不同的人完成；不拦这一条，
     * 同时持有 {@code doc.edit} 与 {@code doc.approve} 的单个人就能把一个阶段
     * 从空白一路批到「已批准」，门径卡点形同虚设。</p>
     */
    private void requireNotSelfSubmitted(ApqpDeliverable deliverable, String operator, String actionName) {
        if (StpUtil.hasRole("admin")) {
            return;
        }
        if (StringUtils.hasText(deliverable.getSubmittedBy())
                && deliverable.getSubmittedBy().equals(operator)) {
            throw new BizException(403, "不能" + actionName + "自己提交的交付物，请由他人复核或先退回给其他人");
        }
    }
}
