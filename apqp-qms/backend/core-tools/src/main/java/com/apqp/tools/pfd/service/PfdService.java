package com.apqp.tools.pfd.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.cp.entity.CpRow;
import com.apqp.tools.cp.mapper.CpRowMapper;
import com.apqp.tools.fmea.entity.FmeaStructure;
import com.apqp.tools.fmea.mapper.FmeaStructureMapper;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.project.service.ProjectLifecycleService;
import com.apqp.tools.project.entity.ApqpProject;
import com.apqp.tools.pfd.dto.FlowSaveRequest;
import com.apqp.tools.pfd.dto.LinkSaveRequest;
import com.apqp.tools.pfd.dto.PfdCanvas;
import com.apqp.tools.pfd.dto.StepSaveRequest;
import com.apqp.tools.pfd.entity.BizProcessFlow;
import com.apqp.tools.pfd.entity.BizProcessStep;
import com.apqp.tools.pfd.entity.BizStepLink;
import com.apqp.tools.pfd.mapper.BizProcessFlowMapper;
import com.apqp.tools.pfd.mapper.BizProcessStepMapper;
import com.apqp.tools.pfd.mapper.BizStepLinkMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class PfdService {

    private static final Set<String> STEP_TYPES = Set.of("加工", "制造", "检验", "搬运", "暂存");
    private static final Set<String> MODES = Set.of("INITIAL", "PROCESS");
    /** 图片 data URL 前缀；拆开写避免被工具当成内联资源处理 */
    private static final String IMAGE_PREFIX = "data:" + "image/";

    /**
     * 允许的底图类型。
     *
     * <p>只校验 {@code data:image/} 前缀不够：{@code image/svg+xml} 也满足前缀，
     * 而 SVG 支持 {@code <script>} 与外部实体。虽然前端用 {@code <img>} 渲染不会执行脚本，
     * 但导出/另存/在其他工具里打开时就是另一回事，因此只放行位图。</p>
     */
    private static final java.util.List<String> ALLOWED_IMAGE_PREFIXES = java.util.List.of(
            "data:" + "image/png",
            "data:" + "image/jpeg",
            "data:" + "image/jpg",
            "data:" + "image/webp");

    private final BizProcessFlowMapper flowMapper;
    private final BizProcessStepMapper stepMapper;
    private final BizStepLinkMapper linkMapper;
    private final FmeaStructureMapper fmeaStructureMapper;
    private final CpRowMapper cpRowMapper;
    private final ProjectLifecycleService projectLifecycleService;
    private final ProjectAccessService projectAccessService;

    /* ------------------------------------------------------------ 流程图 */

    @Transactional
    public List<BizProcessFlow> listFlows(Long projectId, String mode) {
        Set<Long> visible = null;
        if (projectId != null) {
            projectAccessService.requireMember(projectId);
        } else {
            visible = projectAccessService.visibleProjectIds();
            if (visible != null && visible.isEmpty()) {
                return List.of();
            }
        }
        List<BizProcessFlow> flows = flowMapper.selectList(Wrappers.<BizProcessFlow>lambdaQuery()
                .eq(projectId != null, BizProcessFlow::getProjectId, projectId)
                .in(visible != null, BizProcessFlow::getProjectId, visible)
                .eq(StringUtils.hasText(mode), BizProcessFlow::getPfdMode, normalizeMode(mode))
                .orderByAsc(BizProcessFlow::getId));
        if (projectId != null) {
            normalizeDuplicateFlowVersions(flows);
        }
        // 底图几百 KB，列表不带；前端按需调 /flows/{id}/image
        flows.forEach(flow -> flow.setImageData(null));
        return flows;
    }

    /* ---------------------------------------------------------- 截图底图 */

    public BizProcessFlow image(Long flowId) {
        BizProcessFlow flow = getFlow(flowId);
        // 只回图相关的三项，避免把整份流程图再传一遍
        BizProcessFlow image = new BizProcessFlow();
        image.setId(flow.getId());
        image.setImageData(flow.getImageData());
        image.setImageWidth(flow.getImageWidth());
        image.setImageHeight(flow.getImageHeight());
        return image;
    }

    /**
     * 保存截图底图（data URL）。
     *
     * <p>不落磁盘：本项目没有文件存储，底图和平面图一样直接存 TEXT。
     * 上限约 6MB，超过的截图请先压缩——一张 CAD 截图通常 200–600KB。</p>
     */
    @Transactional
    public void saveImage(Long flowId, String imageData, Integer width, Integer height) {
        BizProcessFlow flow = requireFlowForWrite(flowId);
        ensureDraft(flow, "流程图已发布，请先撤回发布再换底图");
        if (!StringUtils.hasText(imageData) || !imageData.startsWith(IMAGE_PREFIX)) {
            throw new BizException("底图必须是图片（" + IMAGE_PREFIX + "...）");
        }
        String normalized = imageData.toLowerCase(java.util.Locale.ROOT);
        if (ALLOWED_IMAGE_PREFIXES.stream().noneMatch(normalized::startsWith)) {
            throw new BizException("底图只支持 PNG / JPEG / WebP；SVG 与其他格式请先转成位图");
        }
        if (imageData.length() > 8_000_000) {
            throw new BizException("图片过大（上限约 6MB），请先压缩截图");
        }
        flow.setImageData(imageData);
        flow.setImageWidth(width);
        flow.setImageHeight(height);
        flowMapper.updateById(flow);
    }

    @Transactional
    public void clearImage(Long flowId) {
        BizProcessFlow flow = requireFlowForWrite(flowId);
        ensureDraft(flow, "流程图已发布，请先撤回发布再改底图");
        // 不能用 updateById：MyBatis-Plus 默认 NOT_NULL 策略会跳过 null 字段，
        // 清除会变成空操作，刷新后底图“复活”。这里显式 SET NULL。
        flowMapper.update(null, Wrappers.<BizProcessFlow>lambdaUpdate()
                .eq(BizProcessFlow::getId, flow.getId())
                .set(BizProcessFlow::getImageData, null)
                .set(BizProcessFlow::getImageWidth, null)
                .set(BizProcessFlow::getImageHeight, null));
    }

    public BizProcessFlow getFlow(Long id) {
        BizProcessFlow flow = flowMapper.selectById(id);
        if (flow == null) {
            throw new BizException(404, "流程图不存在");
        }
        projectAccessService.requireMember(flow.getProjectId());
        return flow;
    }

    public PfdCanvas canvas(Long flowId) {
        BizProcessFlow flow = getFlow(flowId);
        // 底图按需单独取，画布响应保持轻量
        flow.setImageData(null);
        List<BizProcessStep> steps = stepMapper.selectList(Wrappers.<BizProcessStep>lambdaQuery()
                .eq(BizProcessStep::getFlowId, flowId)
                .orderByAsc(BizProcessStep::getSeq)
                .orderByAsc(BizProcessStep::getStepNo));
        List<BizStepLink> links = linkMapper.selectList(Wrappers.<BizStepLink>lambdaQuery()
                .eq(BizStepLink::getFlowId, flowId)
                .orderByAsc(BizStepLink::getId));
        return new PfdCanvas(flow, steps, links);
    }

    @Transactional
    public Long createFlow(FlowSaveRequest request) {
        ApqpProject project = projectLifecycleService.beginBusinessWrite(request.projectId());
        String mode = normalizeMode(request.pfdMode());
        BizProcessFlow flow = new BizProcessFlow();
        flow.setProjectId(request.projectId());
        flow.setCode(StringUtils.hasText(request.code()) ? request.code().trim() : autoFlowCode(request));
        flow.setName(normalizeFlowName(request.name(), project, mode));
        flow.setPfdMode(mode);
        flow.setDescription(request.description());
        flow.setVersion(nextFlowVersion(request.projectId(), mode));
        ensureFlowVersionUnique(request.projectId(), mode, flow.getVersion(), null);
        flow.setStatus("草稿");
        flowMapper.insert(flow);
        return flow.getId();
    }

    @Transactional
    public void updateFlow(Long id, FlowSaveRequest request) {
        BizProcessFlow flow = requireFlowForWrite(id);
        ensureDraft(flow, "流程图已发布，请先撤回发布再修改");
        ApqpProject project = projectLifecycleService.lockAlive(flow.getProjectId());
        flow.setName(normalizeFlowName(request.name(), project, flow.getPfdMode()));
        flow.setCode(StringUtils.hasText(request.code()) ? request.code().trim() : flow.getCode());
        flow.setDescription(request.description());
        flowMapper.updateById(flow);
    }

    @Transactional
    public void publishFlow(Long id, String operator) {
        BizProcessFlow flow = requireFlowForWrite(id);
        if ("已发布".equals(flow.getStatus())) {
            throw new BizException("流程图已是发布状态");
        }
        if (stepMapper.selectCount(Wrappers.<BizProcessStep>lambdaQuery()
                .eq(BizProcessStep::getFlowId, id)) == 0) {
            throw new BizException("流程图为空，不能发布");
        }
        flow.setStatus("已发布");
        flow.setVersion(nextFlowVersion(flow.getProjectId(), flow.getPfdMode()));
        ensureFlowVersionUnique(flow.getProjectId(), flow.getPfdMode(), flow.getVersion(), flow.getId());
        flow.setPublishedAt(LocalDateTime.now());
        flow.setPublishedBy(operator);
        flowMapper.updateById(flow);
    }

    @Transactional
    public void withdrawFlow(Long id) {
        BizProcessFlow flow = requireFlowForWrite(id);
        if (!"已发布".equals(flow.getStatus())) {
            throw new BizException("流程图未发布，无需撤回");
        }
        // 同 clearImage：撤回要真正清空发布人/发布时间，updateById 会跳过 null。
        flowMapper.update(null, Wrappers.<BizProcessFlow>lambdaUpdate()
                .eq(BizProcessFlow::getId, flow.getId())
                .set(BizProcessFlow::getStatus, "草稿")
                .set(BizProcessFlow::getPublishedAt, null)
                .set(BizProcessFlow::getPublishedBy, null));
    }

    /* ------------------------------------------------------------ 工序 */

    @Transactional
    public BizProcessStep createStep(Long flowId, StepSaveRequest request) {
        BizProcessFlow flow = requireFlowForWrite(flowId);
        ensureDraft(flow, "流程图已发布，请先撤回发布再添加工序");

        BizProcessStep step = new BizProcessStep();
        step.setFlowId(flowId);
        applyRequest(step, request);
        if (!StringUtils.hasText(step.getStepNo())) {
            step.setStepNo(nextStepNo(flowId, request.parentStepId()));
        }
        ensureStepNoUnique(flowId, step.getStepNo(), null);
        step.setSeq(nextSeq(flowId));
        step.setPosX(request.posX() == null ? 40 : request.posX());
        step.setPosY(request.posY() == null ? 80 : request.posY());
        step.setStatus(StringUtils.hasText(request.status()) ? request.status() : "草稿");
        try {
            stepMapper.insert(step);
        } catch (DuplicateKeyException exception) {
            // 两个请求同时通过查重时，由唯一索引兜底；把数据库异常转成可读提示。
            throw new BizException(409, "工序号 " + step.getStepNo() + " 已被占用，请刷新后重试");
        }
        return step;
    }

    /**
     * AI 识别确认后批量建工序与连线。
     *
     * <p>逐道调用 {@link #createStep}，编号仍由系统按顺序生成；连线按索引映射到新工序 id，
     * 重复或非法的连线跳过并返回提示。</p>
     */
    @Transactional
    public java.util.Map<String, Object> createStepsBulk(Long flowId,
                                                         com.apqp.tools.pfd.dto.PfdBulkRequest request) {
        BizProcessFlow flow = requireFlowForWrite(flowId);
        ensureDraft(flow, "流程图已发布，请先撤回发布再导入识别结果");
        List<com.apqp.tools.pfd.dto.PfdBulkRequest.Step> steps =
                request.steps() == null ? List.of() : request.steps();
        if (steps.isEmpty()) {
            throw new BizException("识别结果里没有工序");
        }
        if (steps.size() > 40) {
            throw new BizException("一次最多导入 40 道工序（当前 " + steps.size() + "）");
        }
        List<BizProcessStep> created = new java.util.ArrayList<>();
        List<String> messages = new java.util.ArrayList<>();
        for (com.apqp.tools.pfd.dto.PfdBulkRequest.Step step : steps) {
            String name = step.name() == null ? "" : step.name().trim();
            if (name.isBlank()) {
                continue;
            }
            BizProcessStep entity = createStep(flowId, new StepSaveRequest(
                    null, name, step.stepType() == null ? "加工" : step.stepType(),
                    null, null, null, null, null, null, null, null, null, null, null, null,
                    step.posX(), step.posY(), "草稿", "AI 识别导入"));
            created.add(entity);
        }
        if (created.isEmpty()) {
            throw new BizException("识别结果里没有有效工序名称");
        }
        int linked = 0;
        List<List<Integer>> links = request.links() == null ? List.of() : request.links();
        for (List<Integer> pair : links) {
            if (pair == null || pair.size() < 2) {
                continue;
            }
            int source = pair.get(0);
            int target = pair.get(1);
            if (source < 0 || target < 0 || source >= created.size()
                    || target >= created.size() || source == target) {
                messages.add("连线 " + source + "→" + target + " 下标无效，已跳过");
                continue;
            }
            try {
                createLink(flowId, new LinkSaveRequest(
                        created.get(source).getId(), created.get(target).getId(), null));
                linked++;
            } catch (BizException exception) {
                messages.add("连线 " + source + "→" + target + "：" + exception.getMessage());
            }
        }
        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("steps", created.size());
        result.put("links", linked);
        result.put("messages", messages);
        return result;
    }

    @Transactional
    public void updateStep(Long id, StepSaveRequest request) {
        BizProcessStep step = requireStepForWrite(id);
        ensureDraft(getFlow(step.getFlowId()), "流程图已发布，请先撤回发布再修改工序");
        applyRequest(step, request);
        ensureStepNoUnique(step.getFlowId(), step.getStepNo(), id);
        if (request.posX() != null) {
            step.setPosX(request.posX());
        }
        if (request.posY() != null) {
            step.setPosY(request.posY());
        }
        try {
            stepMapper.updateById(step);
        } catch (DuplicateKeyException exception) {
            throw new BizException(409, "工序号 " + step.getStepNo() + " 已被占用，请刷新后重试");
        }
    }

    @Transactional
    public void moveStep(Long id, Integer posX, Integer posY) {
        BizProcessStep step = requireStepForWrite(id);
        step.setPosX(posX);
        step.setPosY(posY);
        stepMapper.updateById(step);
    }

    /**
     * 删除工序：有子工序或已被 PFMEA / 控制计划引用时拒绝；关联连线一并删除。
     *
     * <p>引用检查不能省：删除后 {@code fmea_structure.step_id} 与
     * {@code cp_row.step_id} 会变成悬空外键，下游页面仍按旧工序号显示，
     * 而重新导入同一工序号时又会指向一个不存在的来源。</p>
     */
    @Transactional
    public void deleteStep(Long id) {
        BizProcessStep step = requireStepForWrite(id);
        ensureDraft(getFlow(step.getFlowId()), "流程图已发布，请先撤回发布再删除工序");
        Long children = stepMapper.selectCount(Wrappers.<BizProcessStep>lambdaQuery()
                .eq(BizProcessStep::getParentStepId, id));
        if (children != null && children > 0) {
            throw new BizException("该工序下仍有 " + children + " 个子工序，请先删除子工序");
        }
        Long fmeaRefs = fmeaStructureMapper.selectCount(Wrappers.<FmeaStructure>lambdaQuery()
                .and(w -> w.eq(FmeaStructure::getStepId, id)
                        .or().eq(FmeaStructure::getSourcePfdNodeId, id)));
        if (fmeaRefs != null && fmeaRefs > 0) {
            throw new BizException("该工序已被 PFMEA 结构引用（" + fmeaRefs + " 处），请先处理 PFMEA 后再删除");
        }
        Long cpRefs = cpRowMapper.selectCount(
                Wrappers.<CpRow>lambdaQuery().eq(CpRow::getStepId, id));
        if (cpRefs != null && cpRefs > 0) {
            throw new BizException("该工序已被控制计划引用（" + cpRefs + " 行），请先处理控制计划后再删除");
        }
        stepMapper.deleteById(id);
        linkMapper.delete(Wrappers.<BizStepLink>lambdaQuery()
                .eq(BizStepLink::getSourceStepId, id)
                .or()
                .eq(BizStepLink::getTargetStepId, id));
    }

    /* ------------------------------------------------------------ 连线 */

    @Transactional
    public BizStepLink createLink(Long flowId, LinkSaveRequest request) {
        BizProcessFlow flow = requireFlowForWrite(flowId);
        ensureDraft(flow, "流程图已发布，请先撤回发布再调整流向");
        if (request.sourceStepId().equals(request.targetStepId())) {
            throw new BizException("工序不能连接到自身");
        }
        BizProcessStep source = getStep(request.sourceStepId());
        BizProcessStep target = getStep(request.targetStepId());
        if (!flowId.equals(source.getFlowId()) || !flowId.equals(target.getFlowId())) {
            throw new BizException("连线两端必须属于同一流程图");
        }
        Long existing = linkMapper.selectCount(Wrappers.<BizStepLink>lambdaQuery()
                .eq(BizStepLink::getFlowId, flowId)
                .eq(BizStepLink::getSourceStepId, request.sourceStepId())
                .eq(BizStepLink::getTargetStepId, request.targetStepId()));
        if (existing != null && existing > 0) {
            throw new BizException("这两道工序之间已存在连线");
        }
        BizStepLink link = new BizStepLink();
        link.setFlowId(flowId);
        link.setSourceStepId(request.sourceStepId());
        link.setTargetStepId(request.targetStepId());
        link.setLabel(request.label());
        linkMapper.insert(link);
        return link;
    }

    @Transactional
    public void deleteLink(Long id) {
        BizStepLink link = linkMapper.selectById(id);
        if (link == null) {
            throw new BizException(404, "连线不存在");
        }
        ensureDraft(requireFlowForWrite(link.getFlowId()), "流程图已发布，请先撤回发布再调整流向");
        linkMapper.deleteById(id);
    }

    /* ------------------------------------------------------------ 内部 */

    private BizProcessFlow requireFlowForWrite(Long id) {
        BizProcessFlow flow = getFlow(id);
        projectLifecycleService.beginBusinessWrite(flow.getProjectId());
        return getFlow(id);
    }

    private BizProcessStep requireStepForWrite(Long id) {
        BizProcessStep step = getStep(id);
        requireFlowForWrite(step.getFlowId());
        return getStep(id);
    }

    private BizProcessStep getStep(Long id) {
        BizProcessStep step = stepMapper.selectById(id);
        if (step == null) {
            throw new BizException(404, "工序不存在");
        }
        return step;
    }

    private void applyRequest(BizProcessStep step, StepSaveRequest request) {
        if (request.parentStepId() != null
                && !step.getFlowId().equals(getStep(request.parentStepId()).getFlowId())) {
            throw new BizException("上级工序不属于当前流程图");
        }
        step.setName(request.name().trim());
        step.setStepNo(StringUtils.hasText(request.stepNo()) ? request.stepNo().trim() : step.getStepNo());
        String type = StringUtils.hasText(request.stepType()) ? request.stepType().trim() : "加工";
        if (!STEP_TYPES.contains(type)) {
            throw new BizException("工序类型只能是 加工 / 检验 / 搬运 / 暂存");
        }
        step.setStepType(type);
        step.setParentStepId(request.parentStepId());
        step.setMaterialName(request.materialName());
        step.setEquipment(request.equipment());
        step.setMeasurementEquipment(request.measurementEquipment());
        step.setFixture(request.fixture());
        step.setInputDesc(request.inputDesc());
        step.setOutputDesc(request.outputDesc());
        step.setProductChar(request.productChar());
        step.setProcessChar(request.processChar());
        step.setSpecialSymbol(request.specialSymbol());
        step.setKeyChar(request.keyChar());
        step.setControlMethod(request.controlMethod());
        step.setStatus(StringUtils.hasText(request.status()) ? request.status() : step.getStatus());
        step.setRemark(request.remark());
    }

    private void ensureStepNoUnique(Long flowId, String stepNo, Long excludeId) {
        if (stepMapper.countStepNoIncludingDeleted(flowId, stepNo,
                excludeId == null ? -1L : excludeId) > 0) {
            throw new BizException("工序号 " + stepNo + " 在该流程图中已被占用（含已删除工序）");
        }
    }

    /** 顶层工序号 = 最大数值 + 10；子工序号 = 父号-序号。 */
    private String nextStepNo(Long flowId, Long parentStepId) {
        if (parentStepId != null) {
            BizProcessStep parent = getStep(parentStepId);
            int max = stepMapper.childStepNosIncludingDeleted(flowId, parentStepId).stream()
                    .map(no -> no == null ? "" : no.substring(no.lastIndexOf('-') + 1))
                    .filter(suffix -> suffix.chars().allMatch(Character::isDigit) && !suffix.isEmpty())
                    .mapToInt(Integer::parseInt)
                    .max().orElse(0);
            String parentNo = parent.getStepNo() == null ? "" : parent.getStepNo().split("-")[0];
            return parentNo + "-" + (max + 1);
        }
        int max = stepMapper.topLevelStepNosIncludingDeleted(flowId).stream()
                .filter(StringUtils::hasText)
                .filter(no -> no.chars().allMatch(Character::isDigit))
                .mapToInt(Integer::parseInt)
                .max().orElse(0);
        return String.format("%03d", max + 10);
    }

    private Integer nextSeq(Long flowId) {
        return stepMapper.selectList(Wrappers.<BizProcessStep>lambdaQuery()
                        .eq(BizProcessStep::getFlowId, flowId))
                .stream()
                .map(BizProcessStep::getSeq)
                .filter(seq -> seq != null)
                .max(Integer::compareTo)
                .orElse(0) + 1;
    }

    private String normalizeMode(String mode) {
        if (!StringUtils.hasText(mode)) {
            return "PROCESS";
        }
        String normalized = mode.trim().toUpperCase();
        if (!MODES.contains(normalized)) {
            throw new BizException("流程图模式只能是 INITIAL 或 PROCESS");
        }
        return normalized;
    }

    private String autoFlowCode(FlowSaveRequest request) {
        return "PFD-" + request.projectId() + "-" + normalizeMode(request.pfdMode()) + "-"
                + System.currentTimeMillis() % 100000;
    }

    private void ensureDraft(BizProcessFlow flow, String message) {
        if ("已发布".equals(flow.getStatus())) {
            throw new BizException(message);
        }
    }

    private String nextFlowVersion(Long projectId, String mode) {
        int major = 1;
        int minor = -1;
        List<BizProcessFlow> flows = flowMapper.selectList(Wrappers.<BizProcessFlow>lambdaQuery()
                .eq(BizProcessFlow::getProjectId, projectId)
                .eq(BizProcessFlow::getPfdMode, mode));
        for (BizProcessFlow flow : flows) {
            int[] parsed = parseVersion(flow.getVersion());
            if (parsed == null) {
                continue;
            }
            if (parsed[0] > major || parsed[0] == major && parsed[1] > minor) {
                major = parsed[0];
                minor = parsed[1];
            }
        }
        minor++;
        return "V" + major + "." + Math.max(0, minor);
    }

    /**
     * 修正重复版本号，只作用于返回对象、不落库。
     *
     * <p>listFlows 是 GET：不能因为一次刷新就改写库里的版本号（已发布流程也会被改），
     * 历史重复只做展示层修正；新流程的版本由 createFlow 的 nextFlowVersion 保证唯一。</p>
     */
    private void normalizeDuplicateFlowVersions(List<BizProcessFlow> flows) {
        Map<String, List<BizProcessFlow>> groups = flows.stream()
                .collect(java.util.stream.Collectors.groupingBy(BizProcessFlow::getPfdMode));
        for (List<BizProcessFlow> group : groups.values()) {
            Set<String> seen = new HashSet<>();
            int maxMajor = 1;
            int maxMinor = -1;
            for (BizProcessFlow flow : group) {
                int[] parsed = parseVersion(flow.getVersion());
                if (parsed != null && (parsed[0] > maxMajor || parsed[0] == maxMajor && parsed[1] > maxMinor)) {
                    maxMajor = parsed[0];
                    maxMinor = parsed[1];
                }
            }
            group.sort(java.util.Comparator.comparing(BizProcessFlow::getId));
            for (BizProcessFlow flow : group) {
                String version = StringUtils.hasText(flow.getVersion()) ? flow.getVersion().trim() : "V1.0";
                if (seen.add(version)) {
                    flow.setVersion(version);
                    continue;
                }
                String candidate;
                do {
                    maxMinor++;
                    candidate = "V" + maxMajor + "." + maxMinor;
                } while (seen.contains(candidate));
                flow.setVersion(candidate);
                seen.add(candidate);
            }
        }
    }

    private int[] parseVersion(String version) {
        if (!StringUtils.hasText(version)) {
            return null;
        }
        String[] parts = version.trim().replaceFirst("^[Vv]", "").split("\\.");
        try {
            int major = Integer.parseInt(parts[0]);
            int minor = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            return new int[]{major, minor};
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private void ensureFlowVersionUnique(Long projectId, String mode, String version, Long excludeId) {
        Long count = flowMapper.selectCount(Wrappers.<BizProcessFlow>lambdaQuery()
                .eq(BizProcessFlow::getProjectId, projectId)
                .eq(BizProcessFlow::getPfdMode, mode)
                .eq(BizProcessFlow::getVersion, version)
                .ne(excludeId != null, BizProcessFlow::getId, excludeId));
        if (count != null && count > 0) {
            throw new BizException("同一项目、同一流程图类型下版本 " + version + " 已存在");
        }
    }

    private String normalizeFlowName(String requested, ApqpProject project, String mode) {
        String productName = firstText(project.getProductName(), project.getName(), "产品");
        String suffix = "INITIAL".equals(mode) ? "初始过程图" : "过程流程图";
        String name = StringUtils.hasText(requested) ? requested.trim() : "";
        if (!StringUtils.hasText(name) || Set.of("初始流程图", "初始过程图", "过程流程图").contains(name)) {
            return productName + suffix;
        }
        return name.startsWith(productName) ? name : productName + name;
    }

    private String firstText(String... values) {
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value.trim();
            }
        }
        return "产品";
    }
}
