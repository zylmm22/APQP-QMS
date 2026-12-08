package com.apqp.tools.cp.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.project.service.ProjectLifecycleService;
import com.apqp.tools.cp.dto.ControlPlanView;
import com.apqp.tools.cp.dto.CpGenerateResult;
import com.apqp.tools.cp.dto.CpRowSaveRequest;
import com.apqp.tools.cp.entity.ControlPlan;
import com.apqp.tools.cp.entity.CpRow;
import com.apqp.tools.cp.mapper.ControlPlanMapper;
import com.apqp.tools.cp.mapper.CpRowMapper;
import com.apqp.tools.fmea.entity.FmeaHeader;
import com.apqp.tools.fmea.entity.FmeaRow;
import com.apqp.tools.fmea.entity.FmeaStructure;
import com.apqp.tools.fmea.mapper.FmeaHeaderMapper;
import com.apqp.tools.fmea.mapper.FmeaRowMapper;
import com.apqp.tools.fmea.mapper.FmeaStructureMapper;
import com.apqp.tools.pfd.entity.BizProcessFlow;
import com.apqp.tools.pfd.entity.BizProcessStep;
import com.apqp.tools.pfd.mapper.BizProcessFlowMapper;
import com.apqp.tools.pfd.mapper.BizProcessStepMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 控制计划。
 *
 * <p><b>自动映射</b>：把「PFMEA 分析行 × PFD 工序」按特性名匹配生成 CP 行。
 * 已人工修改过的行（manual_override=1）不覆盖，保证工程师的现场判断不被算法冲掉。</p>
 */
@Service
@RequiredArgsConstructor
public class ControlPlanService {

    public static final Set<String> STAGES = Set.of("PROTOTYPE", "PRE_LAUNCH", "PRODUCTION");

    private final ControlPlanMapper planMapper;
    private final CpRowMapper rowMapper;
    private final FmeaHeaderMapper fmeaHeaderMapper;
    private final FmeaRowMapper fmeaRowMapper;
    private final FmeaStructureMapper fmeaStructureMapper;
    private final BizProcessFlowMapper flowMapper;
    private final BizProcessStepMapper stepMapper;
    private final StaleSourceService staleSourceService;
    private final ProjectLifecycleService projectLifecycleService;
    private final ProjectAccessService projectAccessService;

    public List<ControlPlan> plans(Long projectId) {
        projectAccessService.requireMember(projectId);
        return planMapper.selectList(Wrappers.<ControlPlan>lambdaQuery()
                .eq(ControlPlan::getProjectId, projectId)
                .orderByAsc(ControlPlan::getStage));
    }

    public ControlPlanView plan(Long projectId, String stage) {
        ControlPlan plan = requirePlan(projectId, normalizeStage(stage));
        List<CpRow> rows = rowMapper.selectList(Wrappers.<CpRow>lambdaQuery()
                .eq(CpRow::getCpId, plan.getId())
                .orderByAsc(CpRow::getSeq));
        return new ControlPlanView(plan, rows);
    }

    @Transactional
    public Long createPlan(Long projectId, String stage, String partNo, String partName,
                           String customer, String preparedBy) {
        String normalized = normalizeStage(stage);
        projectLifecycleService.beginBusinessWrite(projectId);
        ControlPlan existing = planMapper.selectOne(Wrappers.<ControlPlan>lambdaQuery()
                .eq(ControlPlan::getProjectId, projectId)
                .eq(ControlPlan::getStage, normalized));
        if (existing != null) {
            throw new BizException("该阶段已存在控制计划：" + normalized);
        }
        ControlPlan plan = new ControlPlan();
        plan.setProjectId(projectId);
        plan.setStage(normalized);
        plan.setVersion("V1.0");
        plan.setStatus("草稿");
        plan.setPartNo(partNo);
        plan.setPartName(partName);
        plan.setCustomer(customer);
        plan.setPreparedBy(preparedBy);
        planMapper.insert(plan);
        return plan.getId();
    }

    @Transactional
    public Long addRow(Long planId, CpRowSaveRequest request) {
        ControlPlan plan = requirePlanById(planId);
        ensureDraft(plan);
        validateStepProject(plan, request.stepId());
        CpRow row = new CpRow();
        row.setCpId(planId);
        applyRow(row, request);
        row.setSeq(nextSeq(planId));
        row.setManualOverride(1);
        rowMapper.insert(row);
        staleSourceService.markMeasurementsOfPlan(planId, "控制计划行被修改，请重新确认抽样与判定依据");
        return row.getId();
    }

    /** 人工修改一律打 manual_override 标记，自动映射不再覆盖。 */
    @Transactional
    public void updateRow(Long id, CpRowSaveRequest request) {
        CpRow row = requireRow(id);
        ControlPlan plan = requirePlanById(row.getCpId());
        ensureDraft(plan);
        row = requireRow(id);
        validateStepProject(plan, request.stepId());
        applyRow(row, request);
        row.setManualOverride(1);
        // 整行快照显式落库：取消「应用 SPC」等清空操作不能被 updateById 跳过
        rowMapper.update(null, Wrappers.<CpRow>lambdaUpdate()
                .eq(CpRow::getId, row.getId())
                .set(CpRow::getStepId, row.getStepId())
                .set(CpRow::getStepNo, row.getStepNo())
                .set(CpRow::getStepName, row.getStepName())
                .set(CpRow::getProcessChar, row.getProcessChar())
                .set(CpRow::getSpecialSymbol, row.getSpecialSymbol())
                .set(CpRow::getProductChar, row.getProductChar())
                .set(CpRow::getSpecTol, row.getSpecTol())
                .set(CpRow::getControlMethod, row.getControlMethod())
                .set(CpRow::getSampleSize, row.getSampleSize())
                .set(CpRow::getFreqValue, row.getFreqValue())
                .set(CpRow::getFreqUnit, row.getFreqUnit())
                .set(CpRow::getFreqTrigger, row.getFreqTrigger())
                .set(CpRow::getControlMethodType, row.getControlMethodType())
                .set(CpRow::getReactionPlan, row.getReactionPlan())
                .set(CpRow::getManualOverride, row.getManualOverride())
                .set(CpRow::getSpcApplied, row.getSpcApplied())
                .set(CpRow::getSpcChartType, row.getSpcChartType())
                .set(CpRow::getSpcNote, row.getSpcNote())
                .set(CpRow::getSpcTarget, row.getSpcTarget())
                .set(CpRow::getSpcLsl, row.getSpcLsl())
                .set(CpRow::getSpcUsl, row.getSpcUsl()));
        staleSourceService.markMeasurementsOfPlan(row.getCpId(), "控制计划行被修改，请重新确认抽样与判定依据");
    }

    @Transactional
    public void deleteRow(Long id) {
        CpRow row = requireRow(id);
        ensureDraft(requirePlanById(row.getCpId()));
        staleSourceService.markMeasurementsOfPlan(row.getCpId(), "控制计划行被删除，请重新确认监控项是否仍适用");
        rowMapper.deleteById(id);
    }

    @Transactional
    public void approve(Long planId, String operator) {
        ControlPlan plan = requirePlanById(planId);
        Long count = rowMapper.selectCount(Wrappers.<CpRow>lambdaQuery().eq(CpRow::getCpId, planId));
        if (count == null || count == 0) {
            throw new BizException("控制计划为空，不能批准");
        }
        plan.setStatus("已批准");
        plan.setApprovedBy(operator);
        plan.setApprovedAt(LocalDateTime.now());
        // 重新批准意味着「前提已被人重新确认过」，清掉上游变更标记
        staleSourceService.clearPlan(plan);
        planMapper.updateById(plan);
    }

    /**
     * 撤回批准进入修订：状态回到草稿并升一个小版本，原批准记录清空。
     *
     * <p>上游变更（staleReason）只做提示、不自动解锁；由批准人显式撤回后才允许修改。</p>
     */
    @Transactional
    public void withdraw(Long planId) {
        ControlPlan plan = requirePlanById(planId);
        if (!"已批准".equals(plan.getStatus())) {
            throw new BizException("控制计划尚未批准，无需撤回");
        }
        plan.setStatus("草稿");
        plan.setVersion(nextRevision(plan.getVersion()));
        plan.setApprovedBy(null);
        plan.setApprovedAt(null);
        planMapper.updateById(plan);
    }

    private String nextRevision(String version) {
        if (version != null && version.matches("V\\d+\\.\\d+")) {
            String[] parts = version.substring(1).split("\\.");
            return "V" + parts[0] + "." + (Integer.parseInt(parts[1]) + 1);
        }
        return "V1.1";
    }

    /**
     * 一键自动映射：PFMEA 分析行 + PFD 工序 → CP 行。幂等。
     *
     * <p>匹配键：工序号 + 过程特性（取自 PFMEA 的失效原因/现行控制，或工序的关键特性）。</p>
     */
    @Transactional
    public CpGenerateResult generate(Long planId) {
        ControlPlan plan = requirePlanById(planId);
        ensureDraft(plan);
        Long projectId = plan.getProjectId();

        FmeaHeader header = fmeaHeaderMapper.selectOne(Wrappers.<FmeaHeader>lambdaQuery()
                .eq(FmeaHeader::getProjectId, projectId)
                .eq(FmeaHeader::getFmeaType, "PFMEA"));
        if (header == null) {
            throw new BizException("该项目还没有 PFMEA，无法映射控制计划");
        }
        List<FmeaRow> fmeaRows = fmeaRowMapper.selectList(
                Wrappers.<FmeaRow>lambdaQuery().eq(FmeaRow::getFmeaId, header.getId()));
        if (fmeaRows.isEmpty()) {
            throw new BizException("PFMEA 还没有分析行，无法映射控制计划");
        }

        BizProcessFlow flow = flowMapper.selectOne(Wrappers.<BizProcessFlow>lambdaQuery()
                .eq(BizProcessFlow::getProjectId, projectId)
                .eq(BizProcessFlow::getPfdMode, "PROCESS")
                .orderByDesc(BizProcessFlow::getId)
                .last("FETCH FIRST 1 ROWS ONLY"));
        Map<String, BizProcessStep> stepsByNo = new HashMap<>();
        Map<Long, BizProcessStep> stepsById = new HashMap<>();
        if (flow != null) {
            stepMapper.selectList(Wrappers.<BizProcessStep>lambdaQuery()
                            .eq(BizProcessStep::getFlowId, flow.getId()))
                    .forEach(step -> {
                        stepsByNo.put(step.getStepNo(), step);
                        stepsById.put(step.getId(), step);
                    });
        }

        List<CpRow> existing = rowMapper.selectList(
                Wrappers.<CpRow>lambdaQuery().eq(CpRow::getCpId, planId));
        Map<String, CpRow> existingByKey = new HashMap<>();
        existing.forEach(row -> existingByKey.put(keyOf(row.getStepNo(), row.getProcessChar()), row));

        List<String> insertedItems = new ArrayList<>();
        List<String> updatedItems = new ArrayList<>();
        List<String> skippedItems = new ArrayList<>();
        int seq = existing.stream().map(CpRow::getSeq).filter(java.util.Objects::nonNull)
                .max(Integer::compareTo).orElse(0);

        Map<Long, FmeaStructure> structures = new HashMap<>();
        fmeaStructureMapper.selectList(Wrappers.<FmeaStructure>lambdaQuery()
                .eq(FmeaStructure::getFmeaId, header.getId()))
                .forEach(structure -> structures.put(structure.getId(), structure));
        for (FmeaRow fmeaRow : fmeaRows) {
            FmeaStructure owner = structures.get(fmeaRow.getStructureId());
            // 4M 要素失效只作为失效原因来源，不单独生成控制计划行。
            if (owner != null && "工作要素".equals(owner.getNodeType())) {
                continue;
            }
            BizProcessStep step = matchStep(fmeaRow, stepsByNo, stepsById, structures);
            if (step == null) {
                skippedItems.add("PFMEA 行「" + shortText(fmeaRow.getFcDesc()) + "」未匹配到 PFD 工序");
                continue;
            }
            String processChar = firstText(step.getProcessChar(), step.getKeyChar(), fmeaRow.getCharNo(),
                    fmeaRow.getFmDesc(), shortText(fmeaRow.getFcDesc()));
            String key = keyOf(step.getStepNo(), processChar);
            CpRow row = existingByKey.get(key);

            if (row != null && row.getManualOverride() != null && row.getManualOverride() == 1) {
                skippedItems.add("工序 " + step.getStepNo() + "「" + processChar + "」已人工维护，跳过");
                continue;
            }

            if (row == null) {
                row = new CpRow();
                row.setCpId(planId);
                row.setSeq(++seq);
                row.setManualOverride(0);
                applyFromFmea(row, step, fmeaRow, processChar);
                rowMapper.insert(row);
                existingByKey.put(key, row);
                insertedItems.add("工序 " + step.getStepNo() + "「" + processChar + "」");
            } else {
                applyFromFmea(row, step, fmeaRow, processChar);
                row.setManualOverride(0);
                rowMapper.updateById(row);
                updatedItems.add("工序 " + step.getStepNo() + "「" + processChar + "」");
            }
        }

        return new CpGenerateResult(insertedItems.size(), updatedItems.size(), skippedItems.size(),
                insertedItems, updatedItems, skippedItems);
    }

    /* ------------------------------------------------------- 内部 */

    private BizProcessStep matchStep(FmeaRow fmeaRow,
                                     Map<String, BizProcessStep> stepsByNo,
                                     Map<Long, BizProcessStep> stepsById,
                                     Map<Long, FmeaStructure> structures) {
        if (fmeaRow.getStructureId() != null) {
            FmeaStructure structure = structures.get(fmeaRow.getStructureId());
            // PFMEA 的过程步骤直接关联 PFD 工序；工作要素从父级过程步骤继承关联。
            for (int depth = 0; structure != null && depth < 8; depth++) {
                if (structure.getStepId() != null) {
                    BizProcessStep exact = stepsById.get(structure.getStepId());
                    if (exact != null) {
                        return exact;
                    }
                }
                structure = structures.get(structure.getParentId());
            }
        }
        if (!StringUtils.hasText(fmeaRow.getCharNo())) {
            return null;
        }
        String needle = nullToEmpty(fmeaRow.getFmDesc()) + nullToEmpty(fmeaRow.getFcDesc());
        for (BizProcessStep step : stepsByNo.values()) {
            if (StringUtils.hasText(step.getName())
                    && (needle.contains(step.getName()) || fmeaRow.getCharNo().contains(step.getName()))) {
                return step;
            }
        }
        // 仅在具备明确特性编号时允许退回文本关联，避免空字符串匹配任意第一道工序。
        for (BizProcessStep step : stepsByNo.values()) {
            if ((StringUtils.hasText(step.getProcessChar()) && needle.contains(step.getProcessChar()))
                    || (StringUtils.hasText(step.getKeyChar()) && needle.contains(step.getKeyChar()))) {
                return step;
            }
        }
        return null;
    }

    private void applyFromFmea(CpRow row, BizProcessStep step, FmeaRow fmeaRow, String processChar) {
        row.setStepId(step.getId());
        row.setStepNo(step.getStepNo());
        row.setStepName(step.getName());
        row.setProcessChar(processChar);
        row.setSpecialSymbol(firstText(fmeaRow.getSpecialSymbol(), step.getSpecialSymbol(), step.getKeyChar()));
        row.setProductChar(firstText(step.getProductChar(), step.getOutputDesc()));
        row.setSpecTol(step.getControlMethod());
        row.setControlMethod(firstText(fmeaRow.getDcDesc(), step.getControlMethod()));
        row.setSampleSize("5");
        row.setFreqValue(1);
        row.setFreqUnit("批");
        row.setFreqTrigger("每批");
        row.setControlMethodType("计量");
        row.setReactionPlan("隔离本批并追溯上一次合格点");
        row.setFmeaRowId(fmeaRow.getId());
    }

    private void applyRow(CpRow row, CpRowSaveRequest request) {
        row.setStepId(request.stepId());
        row.setStepNo(request.stepNo());
        row.setStepName(request.stepName());
        row.setProcessChar(request.processChar().trim());
        row.setSpecialSymbol(request.specialSymbol());
        row.setProductChar(request.productChar());
        row.setSpecTol(request.specTol());
        row.setControlMethod(request.controlMethod());
        row.setSampleSize(request.sampleSize());
        row.setFreqValue(request.freqValue());
        row.setFreqUnit(request.freqUnit());
        row.setFreqTrigger(request.freqTrigger());
        row.setControlMethodType(request.controlMethodType());
        row.setReactionPlan(request.reactionPlan());
        row.setSpcApplied(Boolean.TRUE.equals(request.spcApplied()) ? 1 : 0);
        row.setSpcChartType(Boolean.TRUE.equals(request.spcApplied()) ? request.spcChartType() : null);
        row.setSpcNote(request.spcNote());
        if (request.spcLsl() != null && request.spcUsl() != null
                && request.spcLsl().compareTo(request.spcUsl()) >= 0) {
            throw new BizException("SPC 规格下限必须小于上限");
        }
        row.setSpcTarget(request.spcTarget());
        row.setSpcLsl(request.spcLsl());
        row.setSpcUsl(request.spcUsl());
    }

    private void validateStepProject(ControlPlan plan, Long stepId) {
        if (stepId == null) {
            return;
        }
        BizProcessStep step = stepMapper.selectById(stepId);
        BizProcessFlow flow = step == null ? null : flowMapper.selectById(step.getFlowId());
        if (flow == null || !java.util.Objects.equals(plan.getProjectId(), flow.getProjectId())) {
            throw new BizException("工序不属于当前控制计划项目");
        }
    }

    private CpRow requireRow(Long id) {
        CpRow row = rowMapper.selectById(id);
        if (row == null) {
            throw new BizException(404, "控制计划行不存在");
        }
        return row;
    }

    private ControlPlan requirePlan(Long projectId, String stage) {
        projectAccessService.requireMember(projectId);
        ControlPlan plan = planMapper.selectOne(Wrappers.<ControlPlan>lambdaQuery()
                .eq(ControlPlan::getProjectId, projectId)
                .eq(ControlPlan::getStage, stage));
        if (plan == null) {
            throw new BizException(404, "该项目还没有 " + stage + " 控制计划");
        }
        return plan;
    }

    private ControlPlan requirePlanById(Long id) {
        ControlPlan plan = planMapper.selectById(id);
        if (plan == null) {
            throw new BizException(404, "控制计划不存在");
        }
        projectLifecycleService.beginBusinessWrite(plan.getProjectId());
        plan = planMapper.selectById(id);
        if (plan == null) {
            throw new BizException(404, "控制计划不存在");
        }
        return plan;
    }

    private void ensureDraft(ControlPlan plan) {
        if ("已批准".equals(plan.getStatus())) {
            throw new BizException("控制计划已批准，不能再修改");
        }
    }

    private String normalizeStage(String stage) {
        String normalized = stage == null ? "" : stage.trim().toUpperCase();
        if (!STAGES.contains(normalized)) {
            throw new BizException("控制计划阶段只能是 PROTOTYPE / PRE_LAUNCH / PRODUCTION");
        }
        return normalized;
    }

    private Integer nextSeq(Long planId) {
        return rowMapper.selectList(Wrappers.<CpRow>lambdaQuery().eq(CpRow::getCpId, planId))
                .stream().map(CpRow::getSeq).filter(java.util.Objects::nonNull)
                .max(Integer::compareTo).orElse(0) + 1;
    }

    private String keyOf(String stepNo, String processChar) {
        return nullToEmpty(stepNo) + "|" + nullToEmpty(processChar);
    }

    private String firstText(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private String shortText(String value) {
        if (value == null) {
            return "";
        }
        return value.length() > 24 ? value.substring(0, 24) + "…" : value;
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
