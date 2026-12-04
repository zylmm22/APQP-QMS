package com.apqp.tools.apqp.sync;

import com.apqp.common.exception.BizException;
import com.apqp.tools.apqp.dto.FormSchema;
import com.apqp.tools.apqp.entity.ApqpDeliverable;
import com.apqp.tools.apqp.mapper.ApqpDeliverableMapper;
import com.apqp.tools.apqp.service.DeliverablePermission;
import com.apqp.tools.apqp.service.FormDataBinder;
import com.apqp.tools.apqp.service.FormSchemaService;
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
import com.apqp.tools.msa.entity.MsaGauge;
import com.apqp.tools.msa.entity.MsaPlan;
import com.apqp.tools.msa.mapper.MsaGaugeMapper;
import com.apqp.tools.msa.mapper.MsaPlanMapper;
import com.apqp.tools.msa.service.MsaPlanService;
import com.apqp.tools.pfd.entity.BizProcessFlow;
import com.apqp.tools.pfd.entity.BizProcessStep;
import com.apqp.tools.pfd.mapper.BizProcessFlowMapper;
import com.apqp.tools.pfd.mapper.BizProcessStepMapper;
import com.apqp.tools.project.entity.ApqpProject;
import com.apqp.tools.project.mapper.ApqpProjectMapper;
import com.apqp.tools.project.service.ProjectLifecycleService;
import com.apqp.tools.spc.entity.MsaStudy;
import com.apqp.tools.spc.mapper.MsaStudyMapper;
import com.apqp.tools.spc.service.SpcService;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 交付物 ↔ 工具模块的数据联动。
 *
 * <p>方向约定：默认工具 → 交付物（PULL），只有 P3-09 → msa_plan 是交付物 → 工具（PUSH）。
 * 同步只搬数字，不改变交付物的审批状态——签不签字仍由人决定。</p>
 *
 * <p>冲突策略：fill 只填空单元格，overwrite 覆盖；fixed 列永远不写。
 * 每次同步在 data_json 根节点写 {@code _sync}，普通保存会保留它，用来提示「工具数据已更新」。</p>
 */
@Service
@RequiredArgsConstructor
public class DeliverableSyncService {

    /** P3-09 表格行内部的稳定行键：跟随行对象移动，用户重排/删行也不会错位。 */
    private static final String ROW_KEY_FIELD = "_rowKey";

    /** 支持「工具 → 交付物」的编号。 */
    private static final Set<String> PULL_CODES = Set.of(
            "P2-02", "P3-01", "P3-02", "P3-03", "P4-02", "P4-03", "P5-01", "P3-09");
    private static final String MSA_PLAN_CODE = "P3-09";

    private final ApqpDeliverableMapper deliverableMapper;
    private final ApqpProjectMapper projectMapper;
    private final FormSchemaService formSchemaService;
    private final FormDataBinder formDataBinder;
    private final DeliverablePermission deliverablePermission;
    private final ObjectMapper objectMapper;

    private final FmeaHeaderMapper fmeaHeaderMapper;
    private final FmeaStructureMapper fmeaStructureMapper;
    private final FmeaRowMapper fmeaRowMapper;
    private final BizProcessFlowMapper flowMapper;
    private final BizProcessStepMapper stepMapper;
    private final ControlPlanMapper controlPlanMapper;
    private final CpRowMapper cpRowMapper;
    private final SpcService spcService;
    private final MsaStudyMapper studyMapper;
    private final MsaPlanMapper planMapper;
    private final MsaPlanService planService;
    private final MsaGaugeMapper gaugeMapper;
    private final ProjectLifecycleService projectLifecycleService;

    /* ============================================================ 预览/同步 */

    public Map<String, Object> preview(Long deliverableId) {
        ApqpDeliverable deliverable = require(deliverableId);
        deliverablePermission.requireView(deliverable);
        Evaluation evaluation = evaluate(deliverable);
        return previewOf(deliverable, evaluation);
    }

    /**
     * 应用同步。
     *
     * @param mode fill（只填空）/ overwrite（覆盖）
     */
    @Transactional
    public Map<String, Object> sync(Long deliverableId, String mode) {
        ApqpDeliverable deliverable = requireForWrite(deliverableId);
        deliverablePermission.requireEdit(deliverable);
        requireEditable(deliverable);
        String useMode = "overwrite".equalsIgnoreCase(mode) ? "overwrite" : "fill";
        Evaluation evaluation = evaluate(deliverable);
        if (!evaluation.available()) {
            throw new BizException(evaluation.label() + " 当前没有可同步的数据");
        }
        FormSchema schema = formSchemaService.find(deliverable.getCode())
                .orElseThrow(() -> new BizException("该交付物没有标准表单模板"));

        ObjectNode root = (ObjectNode) formDataBinder.parse(deliverable.getDataJson());
        ensureDefaults(root, schema);
        int applied = 0;
        int skipped = 0;
        List<String> cells = new ArrayList<>();
        for (CellWrite write : evaluation.writes()) {
            if (!StringUtils.hasText(write.value())) {
                skipped++;
                continue;
            }
            boolean blank = isBlank(root, write);
            if ("fill".equals(useMode) && !blank) {
                skipped++;
                continue;
            }
            apply(root, write);
            cells.add(cellKey(write));
            applied++;
        }
        if (applied == 0) {
            return Map.of(
                    "applied", 0,
                    "skipped", skipped,
                    "message", "没有可写入的空单元格（已填内容保持不变）");
        }
        writeSyncMeta(root, evaluation, useMode, cells);
        deliverable.setDataJson(writeJson(root));
        deliverable.setFormRev(schema.getRev());
        // 同步不改 status：交付物仍需人工提交/批准
        deliverableMapper.updateById(deliverable);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("applied", applied);
        result.put("skipped", skipped);
        result.put("mode", useMode);
        result.put("provider", evaluation.provider());
        result.put("at", LocalDateTime.now().toString());
        result.put("message", "已同步 " + applied + " 个单元格"
                + (skipped > 0 ? "，跳过 " + skipped + " 个已填/空值单元格" : ""));
        return result;
    }

    /* ============================================================ P3-09 下发 */

    @Transactional
    public Map<String, Object> pushMsaPlan(Long deliverableId) {
        ApqpDeliverable deliverable = requireForWrite(deliverableId);
        if (!MSA_PLAN_CODE.equals(deliverable.getCode())) {
            throw new BizException("只有 P3-09 MSA 计划支持下发到 MSA 模块");
        }
        deliverablePermission.requireEdit(deliverable);
        requireEditable(deliverable);
        FormSchema schema = formSchemaService.find(MSA_PLAN_CODE)
                .orElseThrow(() -> new BizException("P3-09 表单模板不存在"));
        ObjectNode root = (ObjectNode) formDataBinder.parse(deliverable.getDataJson());
        ensureDefaults(root, schema);
        JsonNode rows = root.path("tables").path("plan");
        ApqpProject project = projectMapper.selectById(deliverable.getProjectId());
        String projectName = project == null ? null : project.getCode() + " " + project.getName();

        int created = 0;
        int updated = 0;
        int completed = 0;
        int skipped = 0;
        List<String> messages = new ArrayList<>();
        // 已下发的计划按行键索引；旧数据仍以「no / 下标」为键，首次重新下发时迁移。
        Map<String, MsaPlan> originPlans = new LinkedHashMap<>();
        for (MsaPlan existingPlan : planService.plansByOrigin(deliverableId)) {
            if (StringUtils.hasText(existingPlan.getOriginRowKey())) {
                originPlans.putIfAbsent(existingPlan.getOriginRowKey(), existingPlan);
            }
        }
        Set<String> usedKeys = new LinkedHashSet<>();
        boolean keysAssigned = false;
        for (int index = 0; index < rows.size(); index++) {
            JsonNode row = rows.get(index);
            String rowKey = row.path(ROW_KEY_FIELD).asText("").trim();
            if (rowKey.isBlank() || usedKeys.contains(rowKey)) {
                String legacyKey = legacyRowKey(row, index);
                MsaPlan legacyPlan = originPlans.remove(legacyKey);
                rowKey = newRowKey(usedKeys);
                ((ObjectNode) row).put(ROW_KEY_FIELD, rowKey);
                keysAssigned = true;
                if (legacyPlan != null) {
                    planService.rekeyOrigin(legacyPlan.getId(), rowKey);
                }
            }
            usedKeys.add(rowKey);
            String charName = row.path("charNo").asText("").trim();
            String gaugeCode = row.path("gaugeCode").asText("").trim();
            String gaugeName = row.path("gaugeName").asText("").trim();
            if (charName.isBlank() && gaugeCode.isBlank() && gaugeName.isBlank()) {
                continue;
            }
            String typeLabel = row.path("type").asText("");
            String studyType = mapStudyType(typeLabel);
            if (studyType == null) {
                skipped++;
                messages.add("行 " + rowKey + "：「" + typeLabel + "」暂不支持自动下发（当前只支持 GR&R）");
                continue;
            }
            MsaGauge gauge = null;
            if (!gaugeCode.isBlank()) {
                gauge = gaugeMapper.selectOne(Wrappers.<MsaGauge>lambdaQuery()
                        .eq(MsaGauge::getCode, gaugeCode).last("LIMIT 1"));
            }
            if (gauge != null) {
                gaugeName = StringUtils.hasText(gaugeName) ? gaugeName : gauge.getName();
            }
            if (charName.isBlank()) {
                skipped++;
                messages.add("行 " + rowKey + "：被测量特性为空，无法建 MSA 计划");
                continue;
            }
            MsaPlanService.DeliverableUpsert upsert = planService.upsertFromDeliverable(
                    deliverableId, rowKey, deliverable.getProjectId(), projectName,
                    gauge == null ? null : gauge.getId(), gaugeCode, gaugeName, charName, studyType,
                    null, parseDate(row.path("planned").asText("")), row.path("owner").asText(""),
                    "来源 P3-09 行 " + rowKey);
            if (upsert.created()) {
                created++;
            } else if (upsert.plan().getStudyId() != null) {
                completed++;
                messages.add("行 " + rowKey + "：已完成研究，保留原结论（" + upsert.plan().getCode() + "）");
            } else {
                updated++;
            }
        }
        if (keysAssigned) {
            // 稳定行键要随表格一起保存，否则重排行后回填仍会按位置错配
            deliverable.setDataJson(writeJson(root));
            deliverableMapper.updateById(deliverable);
        }
        // 下发后立刻把状态回填到交付物，用户不用再点一次「同步工具数据」
        int statusSynced = forceWriteMsaStatuses(deliverable);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("created", created);
        result.put("updated", updated);
        result.put("completed", completed);
        result.put("skipped", skipped);
        result.put("messages", messages);
        result.put("statusSynced", statusSynced);
        result.put("message", "已下发 MSA 计划：新建 " + created + "，更新 " + updated
                + (skipped > 0 ? "，跳过 " + skipped : ""));
        return result;
    }

    /**
     * 把 MSA 计划状态强制写进 P3-09 的「状态」列。
     *
     * <p>与 {@link #sync} 的 fill 不同：状态是工具侧得出的结论，交付物上的旧值不算「人工填写」，
     * 所以这里无条件覆盖，避免下发后页面上仍显示「未开始」。</p>
     */
    private int forceWriteMsaStatuses(ApqpDeliverable deliverable) {
        FormSchema schema = formSchemaService.find(MSA_PLAN_CODE).orElse(null);
        if (schema == null) {
            return 0;
        }
        ObjectNode root = (ObjectNode) formDataBinder.parse(deliverable.getDataJson());
        ensureDefaults(root, schema);
        Evaluation evaluation = fromMsaPlanStatus(deliverable);
        int applied = 0;
        for (CellWrite write : evaluation.writes()) {
            if (!"status".equals(write.column()) || write.row() < 0) {
                continue;
            }
            apply(root, write);
            applied++;
        }
        if (applied == 0) {
            return 0;
        }
        writeSyncMeta(root, evaluation, "status", List.of("plan"));
        deliverable.setDataJson(writeJson(root));
        deliverableMapper.updateById(deliverable);
        return applied;
    }

    /**
     * MSA 研究完成后回填 P3-09 对应行状态。
     *
     * <p>只改表格里的「状态」单元格，不改交付物审批状态；已提交/已批准的不动。</p>
     */
    @Transactional
    public void writeBackMsaStatus(MsaPlan plan, String status) {
        if (plan == null) {
            return;
        }
        plan = plan.getId() == null ? null : planMapper.selectById(plan.getId());
        if (plan == null) {
            throw new BizException(404, "MSA 计划不存在");
        }
        if (plan.getOriginDeliverableId() == null || !StringUtils.hasText(plan.getOriginRowKey())) {
            return;
        }
        ApqpDeliverable deliverable = deliverableMapper.selectById(plan.getOriginDeliverableId());
        if (deliverable == null || "待审批".equals(deliverable.getStatus())
                || "已批准".equals(deliverable.getStatus())) {
            return;
        }
        if (!Objects.equals(plan.getProjectId(), deliverable.getProjectId())) {
            throw new BizException("MSA 计划与来源交付物不属于同一项目");
        }
        deliverable = requireForWrite(deliverable.getId());
        if ("待审批".equals(deliverable.getStatus()) || "已批准".equals(deliverable.getStatus())) {
            return;
        }
        FormSchema schema = formSchemaService.find(deliverable.getCode()).orElse(null);
        if (schema == null) {
            return;
        }
        ObjectNode root = (ObjectNode) formDataBinder.parse(deliverable.getDataJson());
        ensureDefaults(root, schema);
        JsonNode rows = root.path("tables").path("plan");
        boolean changed = false;
        for (int index = 0; index < rows.size(); index++) {
            JsonNode row = rows.get(index);
            String stableKey = row.path(ROW_KEY_FIELD).asText("").trim();
            if (StringUtils.hasText(stableKey) && stableKey.equals(plan.getOriginRowKey())) {
                ((ObjectNode) row).put("status", status);
                changed = true;
                break;
            }
            if (legacyRowKey(row, index).equals(plan.getOriginRowKey())) {
                ((ObjectNode) row).put("status", status);
                changed = true;
                break;
            }
        }
        if (!changed) {
            return;
        }
        writeSyncMeta(root, new Evaluation("MSA", "MSA 计划", true, LocalDateTime.now(),
                List.of(String.valueOf(plan.getId())), List.of(), List.of(), false),
                "tool", List.of("plan." + plan.getOriginRowKey() + ".status"));
        deliverable.setDataJson(writeJson(root));
        deliverableMapper.updateById(deliverable);
    }

    /* ============================================================ 各交付物的取数 */

    private Evaluation evaluate(ApqpDeliverable deliverable) {
        return switch (deliverable.getCode()) {
            case "P2-02" -> fromDfmea(deliverable);
            case "P3-01" -> fromPfd(deliverable);
            case "P3-02" -> fromPfmea(deliverable);
            case "P3-03" -> fromPreLaunchCp(deliverable);
            case "P4-02" -> fromSpc(deliverable);
            case "P4-03" -> fromMsa(deliverable);
            case "P5-01" -> fromProductionCp(deliverable);
            case "P3-09" -> fromMsaPlanStatus(deliverable);
            default -> new Evaluation("—", "未配置", false, null, List.of(),
                    List.of("该交付物没有配置工具联动"), List.of(), false);
        };
    }

    /** P2-02 DVP&R ← DFMEA 特殊特性：按验证项目关键词匹配，填特性编号与要求。 */
    private Evaluation fromDfmea(ApqpDeliverable deliverable) {
        FmeaHeader header = findFmea(deliverable.getProjectId(), "DFMEA");
        if (header == null) {
            return unavailable("DFMEA", "DFMEA", "本项目还没有 DFMEA");
        }
        List<FmeaRow> rows = fmeaRowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery()
                .eq(FmeaRow::getFmeaId, header.getId()).orderByAsc(FmeaRow::getSeq));
        Map<String, FmeaRow> chars = new LinkedHashMap<>();
        for (FmeaRow row : rows) {
            if (StringUtils.hasText(row.getCharNo())) {
                chars.putIfAbsent(row.getCharNo(), row);
            }
        }
        if (chars.isEmpty()) {
            return unavailable("DFMEA", "DFMEA 特殊特性", "DFMEA 里还没有特性编号，先在第 4 步补上");
        }
        Map<Long, FmeaStructure> structures = structuresOf(header.getId());
        List<CellWrite> writes = new ArrayList<>();
        FormSchema schema = formSchemaService.find("P2-02").orElse(null);
        List<Map<String, String>> dvpRows = schema == null ? List.of() : defaultRows(schema, "dvp");
        Set<String> used = new LinkedHashSet<>();
        for (int index = 0; index < Math.max(dvpRows.size(), 1); index++) {
            String test = index < dvpRows.size() ? dvpRows.get(index).getOrDefault("test", "") : "";
            String keyword = keywordFor(test);
            if (keyword == null) {
                continue;
            }
            FmeaRow matched = chars.values().stream()
                    .filter(row -> !used.contains(row.getCharNo()))
                    .filter(row -> matches(row, structures, keyword))
                    .findFirst().orElse(null);
            if (matched == null) {
                continue;
            }
            used.add(matched.getCharNo());
            writes.add(cell("dvp", index, "charNo", "特性编号", matched.getCharNo()));
            writes.add(cell("dvp", index, "requirement", "设计特性 / 要求",
                    requirementText(matched, structures)));
        }
        return new Evaluation("DFMEA", "DFMEA 特殊特性", !writes.isEmpty(), latest(rows),
                rows.stream().map(row -> String.valueOf(row.getId())).toList(),
                List.of("共 " + chars.size() + " 条特殊特性，按验证项目关键词匹配；未匹配的行保持手工填写。"),
                writes, false);
    }

    /** P3-01 PFD ← 过程流程图：概况 + 关键工序清单。 */
    private Evaluation fromPfd(ApqpDeliverable deliverable) {
        BizProcessFlow flow = latestFlow(deliverable.getProjectId());
        if (flow == null) {
            return unavailable("PFD", "工艺流程图", "本项目还没有过程流程图");
        }
        List<BizProcessStep> steps = stepMapper.selectList(Wrappers.<BizProcessStep>lambdaQuery()
                .eq(BizProcessStep::getFlowId, flow.getId())
                .orderByAsc(BizProcessStep::getSeq).orderByAsc(BizProcessStep::getStepNo));
        if (steps.isEmpty()) {
            return unavailable("PFD", "工艺流程图", "流程图「" + flow.getName() + "」还没有工序");
        }
        List<CellWrite> writes = new ArrayList<>();
        writes.add(field("overview", "flowNo", "流程图编号", flow.getCode()));
        writes.add(field("overview", "version", "版本", flow.getVersion()));
        writes.add(field("overview", "stepCount", "工序数", String.valueOf(steps.size())));
        writes.add(field("overview", "typeDistribution", "工序类型分布", distribution(steps)));
        if (StringUtils.hasText(flow.getDescription())) {
            writes.add(field("overview", "coverage", "覆盖范围", flow.getDescription()));
        }
        List<BizProcessStep> keySteps = new ArrayList<>(steps.stream()
                .filter(step -> StringUtils.hasText(step.getProductChar())
                        || StringUtils.hasText(step.getProcessChar())
                        || StringUtils.hasText(step.getKeyChar())
                        || StringUtils.hasText(step.getSpecialSymbol())).toList());
        for (BizProcessStep step : steps) {
            if (keySteps.size() >= 8) {
                break;
            }
            if (!keySteps.contains(step)) {
                keySteps.add(step);
            }
        }
        keySteps.sort(Comparator.comparing(BizProcessStep::getSeq,
                Comparator.nullsLast(Integer::compareTo)));
        for (int index = 0; index < Math.min(8, keySteps.size()); index++) {
            BizProcessStep step = keySteps.get(index);
            writes.add(cell("steps", index, "stepNo", "工序号", step.getStepNo()));
            writes.add(cell("steps", index, "stepName", "工序名称", step.getName()));
            writes.add(cell("steps", index, "type", "类型", step.getStepType()));
            writes.add(cell("steps", index, "equipment", "关键设备", step.getEquipment()));
            writes.add(cell("steps", index, "keyChar", "关键特性",
                    firstText(step.getProcessChar(), step.getProductChar(), step.getKeyChar())));
            writes.add(cell("steps", index, "controlMethod", "控制方法", step.getControlMethod()));
            writes.add(cell("steps", index, "note", "备注", step.getRemark()));
        }
        return new Evaluation("PFD", "工艺流程图", true, latestFlowTime(flow, steps),
                List.of(String.valueOf(flow.getId())),
                List.of("取「" + flow.getName() + " " + flow.getVersion() + "」；共 " + steps.size()
                        + " 道工序，交付物只列 8 道关键工序，完整清单在 PFD 工作台。"),
                writes, false);
    }

    /** P3-02 PFMEA ← PFMEA 高风险项：AP=H 的分析行、特殊特性与未关闭风险。 */
    private Evaluation fromPfmea(ApqpDeliverable deliverable) {
        FmeaHeader header = findFmea(deliverable.getProjectId(), "PFMEA");
        if (header == null) {
            return unavailable("PFMEA", "PFMEA", "本项目还没有 PFMEA");
        }
        List<FmeaRow> rows = fmeaRowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery()
                .eq(FmeaRow::getFmeaId, header.getId()).orderByAsc(FmeaRow::getSeq));
        if (rows.isEmpty()) {
            return unavailable("PFMEA", "PFMEA", "PFMEA 还没有分析行");
        }
        Map<Long, FmeaStructure> structures = structuresOf(header.getId());
        List<CellWrite> writes = new ArrayList<>();
        writes.add(field("scope", "subject", "分析对象", header.getTitle()));
        writes.add(field("scope", "team", "PFMEA 团队", header.getPlanTeam()));
        writes.add(field("scope", "boundary", "边界（含 / 不含）", header.getPlanScope()));
        BizProcessFlow flow = latestFlow(deliverable.getProjectId());
        if (flow != null) {
            writes.add(field("scope", "pfdRef", "依据的 PFD 版本",
                    flow.getCode() + " " + flow.getVersion()));
        }
        FmeaHeader dfmea = findFmea(deliverable.getProjectId(), "DFMEA");
        if (dfmea != null) {
            writes.add(field("scope", "dfmeaRef", "继承的 DFMEA 版本",
                    StringUtils.hasText(dfmea.getRevision()) ? dfmea.getRevision() : dfmea.getTitle()));
        }
        List<FmeaRow> high = rows.stream().filter(row -> "H".equals(row.getAp())).toList();
        for (int index = 0; index < Math.min(6, high.size()); index++) {
            FmeaRow row = high.get(index);
            writes.add(cell("risk", index, "no", "序号", String.valueOf(index + 1)));
            writes.add(cell("risk", index, "stepNo", "工序号", stepNoOf(row, structures)));
            writes.add(cell("risk", index, "chain", "失效链（影响 → 模式 → 原因）",
                    chain(row)));
            writes.add(cell("risk", index, "s", "S", text(row.getSeverity())));
            writes.add(cell("risk", index, "o", "O", text(row.getOccurrence())));
            writes.add(cell("risk", index, "d", "D", text(row.getDetection())));
            writes.add(cell("risk", index, "ap", "AP", row.getAp()));
            writes.add(cell("risk", index, "decision", "处置决定", row.getDecision()));
            writes.add(cell("risk", index, "action", "措施", row.getActionDesc()));
            writes.add(cell("risk", index, "status", "状态", row.getActionStatus()));
        }
        String specials = rows.stream()
                .filter(row -> StringUtils.hasText(row.getCharNo()))
                .map(row -> row.getCharNo()
                        + (StringUtils.hasText(row.getSpecialSymbol()) ? " " + row.getSpecialSymbol() : ""))
                .distinct().reduce((left, right) -> left + "；" + right).orElse("");
        writes.add(field("output", "specialChars", "过程特殊特性", specials));
        long open = high.stream().filter(row -> !StringUtils.hasText(row.getDecision())).count();
        writes.add(field("output", "openRisk", "未关闭风险", open == 0 ? "无 AP=高且未处置的行"
                : open + " 行 AP=高 尚未给出处置决定"));
        if (StringUtils.hasText(header.getSummary())) {
            writes.add(field("output", "verdict", "结论", header.getSummary()));
        }
        return new Evaluation("PFMEA", "PFMEA 高风险项", true, latest(rows),
                rows.stream().map(row -> String.valueOf(row.getId())).toList(),
                List.of("共 " + high.size() + " 行 AP=高，交付物只列前 6 行；完整分析在 PFMEA 工作台。"),
                writes, false);
    }

    /** P3-03 试生产 CP ← 控制计划 PRE_LAUNCH 的关键控制项。 */
    private Evaluation fromPreLaunchCp(ApqpDeliverable deliverable) {
        ControlPlan plan = latestPlan(deliverable.getProjectId(), "PRE_LAUNCH");
        if (plan == null) {
            return unavailable("CP", "控制计划（试生产）", "本项目还没有试生产控制计划");
        }
        List<CpRow> rows = cpRows(plan.getId());
        if (rows.isEmpty()) {
            return unavailable("CP", "控制计划（试生产）", "控制计划还没有行项目");
        }
        List<CellWrite> writes = new ArrayList<>();
        writes.add(field("overview", "cpNo", "控制计划编号", "CP-PRE-" + plan.getId()));
        writes.add(field("overview", "version", "版本", plan.getVersion()));
        writes.add(field("overview", "stepCovered", "覆盖工序数",
                String.valueOf(rows.stream().map(CpRow::getStepNo).filter(Objects::nonNull).distinct().count())));
        writes.add(field("overview", "charCovered", "覆盖特性数（含特殊特性）",
                String.valueOf(rows.stream().map(CpRow::getProcessChar).filter(StringUtils::hasText).distinct().count())));
        BizProcessFlow flow = latestFlow(deliverable.getProjectId());
        if (flow != null) {
            writes.add(field("overview", "pfdRef", "依据的 PFD 版本",
                    flow.getCode() + " " + flow.getVersion()));
        }
        FmeaHeader pfmea = findFmea(deliverable.getProjectId(), "PFMEA");
        if (pfmea != null) {
            writes.add(field("overview", "pfmeaRef", "依据的 PFMEA 版本",
                    StringUtils.hasText(pfmea.getRevision()) ? pfmea.getRevision() : pfmea.getTitle()));
        }
        List<CpRow> key = rows.stream()
                .filter(row -> StringUtils.hasText(row.getSpecialSymbol())
                        || (row.getSpcApplied() != null && row.getSpcApplied() == 1))
                .limit(6).toList();
        if (key.isEmpty()) {
            key = rows.stream().limit(6).toList();
        }
        for (int index = 0; index < key.size(); index++) {
            CpRow row = key.get(index);
            writes.add(cell("keyControls", index, "stepNo", "工序号", row.getStepNo()));
            writes.add(cell("keyControls", index, "processChar", "过程特性", row.getProcessChar()));
            writes.add(cell("keyControls", index, "symbol", "特殊特性", row.getSpecialSymbol()));
            writes.add(cell("keyControls", index, "controlMethod", "控制方法", row.getControlMethod()));
            writes.add(cell("keyControls", index, "sample", "样本容量", row.getSampleSize()));
            writes.add(cell("keyControls", index, "frequency", "频次", frequency(row)));
            writes.add(cell("keyControls", index, "reaction", "反应计划", row.getReactionPlan()));
        }
        return new Evaluation("CP", "控制计划（试生产）", true, latestCp(plan, rows),
                List.of(String.valueOf(plan.getId())),
                List.of("控制计划共 " + rows.size() + " 行，交付物只列特殊特性/SPC 行。"), writes, false);
    }

    /** P4-02 SPC ← 监控项能力计算结果。 */
    private Evaluation fromSpc(ApqpDeliverable deliverable) {
        List<Map<String, Object>> summary = spcService.summary(deliverable.getProjectId());
        if (summary.isEmpty()) {
            return unavailable("SPC", "SPC 监控项", "本项目还没有 SPC 监控项");
        }
        List<CellWrite> writes = new ArrayList<>();
        writes.add(field("study", "studyDate", "研究日期", LocalDate.now().toString()));
        writes.add(field("study", "batch", "数据来源批次", "SPC 监控项最新数据"));
        writes.add(field("study", "charCount", "覆盖特性数", String.valueOf(summary.size())));
        writes.add(field("study", "criteria", "判定准则", "Cpk ≥ 目标值；目标默认 1.33"));
        for (int index = 0; index < Math.min(5, summary.size()); index++) {
            Map<String, Object> item = summary.get(index);
            writes.add(cell("results", index, "charNo", "特性编号", text(item.get("code"))));
            writes.add(cell("results", index, "charName", "特性名称", text(item.get("name"))));
            writes.add(cell("results", index, "subgroups", "子组数", text(item.get("subgroupCount"))));
            writes.add(cell("results", index, "cp", "Cp", decimal(item.get("cp"))));
            writes.add(cell("results", index, "cpk", "Cpk", decimal(item.get("cpk"))));
            writes.add(cell("results", index, "ppk", "Ppk", decimal(item.get("ppk"))));
            writes.add(cell("results", index, "violations", "判异点数", text(item.get("violations"))));
            writes.add(cell("results", index, "verdict", "判定", text(item.get("verdict"))));
        }
        LocalDateTime updated = summary.stream()
                .map(item -> (LocalDateTime) item.get("updatedAt"))
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo).orElse(null);
        List<String> sourceIds = summary.stream().map(item -> text(item.get("id"))).toList();
        return new Evaluation("SPC", "SPC 能力结果", true, updated, sourceIds,
                List.of("共 " + summary.size() + " 个监控项，交付物只列前 5 个；判异数与页面同口径。"),
                writes, false);
    }

    /** P4-03 MSA 报告 ← MSA 研究结果。 */
    private Evaluation fromMsa(ApqpDeliverable deliverable) {
        List<MsaStudy> studies = studyMapper.selectList(Wrappers.<MsaStudy>lambdaQuery()
                .eq(MsaStudy::getProjectId, deliverable.getProjectId())
                .orderByDesc(MsaStudy::getStudiedAt));
        if (studies.isEmpty()) {
            return unavailable("MSA", "MSA 研究", "本项目还没有 MSA 研究，先到 MSA 工作台做 GR&R");
        }
        List<CellWrite> writes = new ArrayList<>();
        List<String> conditional = new ArrayList<>();
        List<String> rejected = new ArrayList<>();
        boolean anyConditional = false;
        boolean anyRejected = false;
        for (int index = 0; index < Math.min(5, studies.size()); index++) {
            MsaStudy study = studies.get(index);
            writes.add(cell("results", index, "no", "序号", String.valueOf(index + 1)));
            writes.add(cell("results", index, "charName", "特性", study.getCharName()));
            writes.add(cell("results", index, "gaugeCode", "检具编号", study.getGaugeCode()));
            writes.add(cell("results", index, "gaugeName", "量具名称", study.getGaugeName()));
            writes.add(cell("results", index, "type", "研究类型",
                    "GR&R " + ("ANOVA".equalsIgnoreCase(study.getGrrMethod()) ? "方差分析" : "均值极差")));
            writes.add(cell("results", index, "pctGrr", "%GRR", decimal(study.getPctGrr())));
            writes.add(cell("results", index, "pctTol", "%公差", decimal(study.getPctTol())));
            writes.add(cell("results", index, "ndc", "ndc", text(study.getNdc())));
            writes.add(cell("results", index, "verdict", "判定", study.getJudgment()));
        }
        // 表格只展示最近五项，总体判定必须覆盖本项目的全部研究。
        for (MsaStudy study : studies) {
            if ("条件接受".equals(study.getJudgment())) {
                anyConditional = true;
                conditional.add(study.getCode() + "：" + study.getJudgmentReason());
            }
            if ("不接受".equals(study.getJudgment())) {
                anyRejected = true;
                rejected.add(study.getCode() + "：" + study.getJudgmentReason());
            }
        }
        if (!conditional.isEmpty()) {
            writes.add(field("conclusion", "conditional", "条件接受的书面批准",
                    String.join("\n", conditional)));
        }
        if (!rejected.isEmpty()) {
            writes.add(field("conclusion", "rejected", "不接受时的处置",
                    String.join("\n", rejected)));
        }
        writes.add(field("conclusion", "verdict", "总体结论",
                anyRejected ? "存在不可接受" : anyConditional ? "存在条件接受" : "测量系统全部可接受"));
        return new Evaluation("MSA", "MSA 研究结果", true,
                studies.stream().map(MsaStudy::getUpdatedAt).filter(Objects::nonNull)
                        .max(LocalDateTime::compareTo).orElse(null),
                studies.stream().map(study -> String.valueOf(study.getId())).toList(),
                List.of("共 " + studies.size() + " 项研究，交付物只列最近 5 项；%GRR 与判定直接取 MSA 工作台结果。"),
                writes, false);
    }

    /** P5-01 生产 CP ← 控制计划 PRODUCTION 的概况（变更内容仍需人工判断）。 */
    private Evaluation fromProductionCp(ApqpDeliverable deliverable) {
        ControlPlan plan = latestPlan(deliverable.getProjectId(), "PRODUCTION");
        if (plan == null) {
            return unavailable("CP", "控制计划（量产）", "本项目还没有量产控制计划");
        }
        List<CellWrite> writes = new ArrayList<>();
        writes.add(field("overview", "cpNo", "控制计划编号", "CP-PROD-" + plan.getId()));
        writes.add(field("overview", "version", "版本", plan.getVersion()));
        ControlPlan preLaunch = latestPlan(deliverable.getProjectId(), "PRE_LAUNCH");
        if (preLaunch != null) {
            writes.add(field("overview", "upgradeFrom", "升版来源（试生产 CP 版本）",
                    "CP-PRE-" + preLaunch.getId() + " " + preLaunch.getVersion()));
        }
        return new Evaluation("CP", "控制计划（量产）", true, plan.getUpdatedAt(),
                List.of(String.valueOf(plan.getId())),
                List.of("只同步概况；相对试生产 CP 的变更必须由人判断，不自动填写。"), writes, false);
    }

    /** P3-09 ← msa_plan 状态回填。 */
    private Evaluation fromMsaPlanStatus(ApqpDeliverable deliverable) {
        FormSchema schema = formSchemaService.find(MSA_PLAN_CODE).orElse(null);
        if (schema == null) {
            return unavailable("MSA", "MSA 计划", "P3-09 模板不存在");
        }
        List<Map<String, String>> rows = defaultRows(schema, "plan");
        ObjectNode root = (ObjectNode) formDataBinder.parse(deliverable.getDataJson());
        JsonNode stored = root.path("tables").path("plan");
        Map<String, MsaPlan> plans = new LinkedHashMap<>();
        for (MsaPlan candidate : planService.plansByOrigin(deliverable.getId())) {
            if (StringUtils.hasText(candidate.getOriginRowKey())) {
                plans.putIfAbsent(candidate.getOriginRowKey(), candidate);
            }
        }
        int count = Math.max(rows.size(), stored.isArray() ? stored.size() : 0);
        List<CellWrite> writes = new ArrayList<>();
        List<String> sourceIds = new ArrayList<>();
        LocalDateTime updated = null;
        int linked = 0;
        for (int index = 0; index < count; index++) {
            String rowKey = index < stored.size() ? stored.get(index).path("no").asText("").trim() : "";
            if (rowKey.isBlank() && index < rows.size()) {
                rowKey = rows.get(index).getOrDefault("no", "").trim();
            }
            if (rowKey.isBlank()) {
                rowKey = String.valueOf(index + 1);
            }
            // 稳定行键优先：用户重排行后状态仍回到原来那一行；旧数据按 no / 下标兜底。
            String stableKey = index < stored.size()
                    ? stored.get(index).path(ROW_KEY_FIELD).asText("").trim() : "";
            MsaPlan plan = StringUtils.hasText(stableKey) ? plans.get(stableKey) : null;
            if (plan == null) {
                plan = plans.get(rowKey);
            }
            if (plan == null) {
                continue;
            }
            linked++;
            sourceIds.add(String.valueOf(plan.getId()));
            if (plan.getUpdatedAt() != null
                    && (updated == null || plan.getUpdatedAt().isAfter(updated))) {
                updated = plan.getUpdatedAt();
            }
            String status = switch (plan.getStatus() == null ? "" : plan.getStatus()) {
                case "已完成" -> "已完成";
                case "进行中" -> "进行中";
                default -> "未开始";
            };
            writes.add(cell("plan", index, "status", "状态", status));
        }
        return new Evaluation("MSA", "MSA 计划", true, updated, sourceIds,
                linked == 0 ? List.of("还没有下发过计划；点「下发到 MSA 计划」建立关联。")
                        : List.of("已关联 " + linked + " 条 MSA 计划；研究完成后状态会自动回填。"),
                writes, true);
    }

    /** 旧版行键：表格的「序号」列，无序号时退回当前下标（+1）。 */
    private String legacyRowKey(JsonNode row, int index) {
        String key = row.path("no").asText("").trim();
        return key.isBlank() ? String.valueOf(index + 1) : key;
    }

    private String newRowKey(Set<String> usedKeys) {
        String key;
        do {
            key = "R" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        } while (usedKeys.contains(key));
        return key;
    }

    /* ============================================================ 内部：写入 */

    private void ensureDefaults(ObjectNode root, FormSchema schema) {
        ObjectNode tables = root.withObject("tables");
        for (FormSchema.Section section : schema.getSections()) {
            if (!"table".equals(section.getType()) || section.getDefaultRows() == null
                    || section.getDefaultRows().isEmpty()) {
                continue;
            }
            JsonNode existing = tables.get(section.getKey());
            if (existing != null && existing.isArray() && !existing.isEmpty()) {
                continue;
            }
            ArrayNode array = tables.putArray(section.getKey());
            for (Map<String, String> row : section.getDefaultRows()) {
                array.add(objectMapper.valueToTree(row));
            }
        }
    }

    private boolean isBlank(ObjectNode root, CellWrite write) {
        if (write.row() < 0) {
            return root.path("fields").path(write.column()).asText("").isBlank();
        }
        JsonNode table = root.path("tables").path(write.section());
        if (!table.isArray() || table.size() <= write.row()) {
            return true;
        }
        return table.get(write.row()).path(write.column()).asText("").isBlank();
    }

    private void apply(ObjectNode root, CellWrite write) {
        if (write.row() < 0) {
            root.withObject("fields").put(write.column(), write.value());
            return;
        }
        ArrayNode table = (ArrayNode) root.withObject("tables").withArray(write.section());
        while (table.size() <= write.row()) {
            table.addObject();
        }
        ((ObjectNode) table.get(write.row())).put(write.column(), write.value());
    }

    private void writeSyncMeta(ObjectNode root, Evaluation evaluation, String mode, List<String> cells) {
        ObjectNode meta = root.putObject("_sync");
        meta.put("provider", evaluation.provider());
        meta.put("label", evaluation.label());
        meta.put("at", LocalDateTime.now().toString());
        meta.put("mode", mode);
        meta.put("cells", cells.size());
        ArrayNode sourceIds = meta.putArray("sourceIds");
        evaluation.sourceIds().forEach(sourceIds::add);
        ArrayNode cellArray = meta.putArray("cellKeys");
        cells.forEach(cellArray::add);
        // 截断提示随表单一起保存，归档后也能看到「只导出了前 N 项」
        ArrayNode noteArray = meta.putArray("notes");
        evaluation.notes().forEach(noteArray::add);
    }

    private String writeJson(ObjectNode root) {
        try {
            return objectMapper.writeValueAsString(root);
        } catch (Exception exception) {
            throw new BizException("同步数据序列化失败");
        }
    }

    /* ============================================================ 内部：查询与格式化 */

    private ApqpDeliverable requireForWrite(Long id) {
        ApqpDeliverable deliverable = require(id);
        projectLifecycleService.beginBusinessWrite(deliverable.getProjectId());
        return require(id);
    }

    private ApqpDeliverable require(Long id) {
        ApqpDeliverable deliverable = deliverableMapper.selectById(id);
        if (deliverable == null) {
            throw new BizException(404, "交付物不存在");
        }
        return deliverable;
    }

    private void requireEditable(ApqpDeliverable deliverable) {
        if ("待审批".equals(deliverable.getStatus()) || "已批准".equals(deliverable.getStatus())) {
            throw new BizException("交付物处于「" + deliverable.getStatus() + "」，请先退回再同步");
        }
    }

    private FmeaHeader findFmea(Long projectId, String type) {
        return fmeaHeaderMapper.selectOne(Wrappers.<FmeaHeader>lambdaQuery()
                .eq(FmeaHeader::getProjectId, projectId)
                .eq(FmeaHeader::getFmeaType, type));
    }

    private Map<Long, FmeaStructure> structuresOf(Long fmeaId) {
        Map<Long, FmeaStructure> result = new LinkedHashMap<>();
        fmeaStructureMapper.selectList(Wrappers.<FmeaStructure>lambdaQuery()
                        .eq(FmeaStructure::getFmeaId, fmeaId))
                .forEach(node -> result.put(node.getId(), node));
        return result;
    }

    private BizProcessFlow latestFlow(Long projectId) {
        List<BizProcessFlow> flows = flowMapper.selectList(Wrappers.<BizProcessFlow>lambdaQuery()
                .eq(BizProcessFlow::getProjectId, projectId)
                .eq(BizProcessFlow::getPfdMode, "PROCESS")
                .orderByDesc(BizProcessFlow::getUpdatedAt));
        return flows.stream().filter(flow -> "已发布".equals(flow.getStatus())).findFirst()
                .orElse(flows.isEmpty() ? null : flows.get(0));
    }

    private ControlPlan latestPlan(Long projectId, String stage) {
        return controlPlanMapper.selectOne(Wrappers.<ControlPlan>lambdaQuery()
                .eq(ControlPlan::getProjectId, projectId)
                .eq(ControlPlan::getStage, stage)
                .orderByDesc(ControlPlan::getId)
                .last("LIMIT 1"));
    }

    private List<CpRow> cpRows(Long cpId) {
        return cpRowMapper.selectList(Wrappers.<CpRow>lambdaQuery()
                .eq(CpRow::getCpId, cpId).orderByAsc(CpRow::getSeq));
    }

    private List<Map<String, String>> defaultRows(FormSchema schema, String sectionKey) {
        return schema.getSections().stream()
                .filter(section -> sectionKey.equals(section.getKey()))
                .findFirst()
                .map(section -> section.getDefaultRows() == null ? List.<Map<String, String>>of()
                        : section.getDefaultRows())
                .orElse(List.of());
    }

    private String keywordFor(String test) {
        if (test == null) {
            return null;
        }
        if (test.contains("温度") || test.contains("TCR") || test.contains("温漂") || test.contains("热")) {
            return "温度|TCR|温漂|热|焊";
        }
        if (test.contains("耐压") || test.contains("绝缘")) {
            return "耐压|绝缘";
        }
        if (test.contains("可焊") || test.contains("焊接")) {
            return "焊";
        }
        if (test.contains("振动") || test.contains("冲击")) {
            return "振动|冲击|机械|强度";
        }
        if (test.contains("寿命")) {
            return "寿命|老化|耐久";
        }
        if (test.contains("电气") || test.contains("负载")) {
            return "阻值|精度|电气|功率|负载";
        }
        if (test.contains("尺寸") || test.contains("外观")) {
            return "尺寸|外观|标识|涂层";
        }
        if (test.contains("包装") || test.contains("运输")) {
            return "包装|运输|外观";
        }
        return null;
    }

    private boolean matches(FmeaRow row, Map<Long, FmeaStructure> structures, String keyword) {
        String text = String.join(" ",
                nullToEmpty(row.getCharNo()), nullToEmpty(row.getFeDesc()),
                nullToEmpty(row.getFmDesc()), nullToEmpty(row.getFcDesc()),
                nullToEmpty(row.getDecisionNote()));
        if (row.getStructureId() != null && structures.containsKey(row.getStructureId())) {
            FmeaStructure node = structures.get(row.getStructureId());
            text += " " + nullToEmpty(node.getName()) + " " + nullToEmpty(node.getFunctionDesc())
                    + " " + nullToEmpty(node.getRequirement());
        }
        for (String part : keyword.split("\\|")) {
            if (text.contains(part)) {
                return true;
            }
        }
        return false;
    }

    private String requirementText(FmeaRow row, Map<Long, FmeaStructure> structures) {
        String detail = row.getDecisionNote();
        if (row.getStructureId() != null && structures.containsKey(row.getStructureId())) {
            FmeaStructure node = structures.get(row.getStructureId());
            detail = StringUtils.hasText(node.getRequirement()) ? node.getRequirement()
                    : StringUtils.hasText(node.getFunctionDesc()) ? node.getFunctionDesc() : detail;
        }
        if (!StringUtils.hasText(detail)) {
            detail = row.getFmDesc();
        }
        return row.getCharNo()
                + (StringUtils.hasText(row.getSpecialSymbol()) ? " " + row.getSpecialSymbol() : "")
                + (StringUtils.hasText(detail) ? "：" + detail : "");
    }

    private String stepNoOf(FmeaRow row, Map<Long, FmeaStructure> structures) {
        FmeaStructure node = row.getStructureId() == null ? null : structures.get(row.getStructureId());
        int guard = 0;
        while (node != null && node.getStepId() == null && node.getParentId() != null && guard++ < 20) {
            node = structures.get(node.getParentId());
        }
        if (node == null || node.getStepId() == null) {
            return null;
        }
        BizProcessStep step = stepMapper.selectById(node.getStepId());
        return step == null ? null : step.getStepNo();
    }

    private String chain(FmeaRow row) {
        List<String> parts = new ArrayList<>();
        if (StringUtils.hasText(row.getFeDesc())) {
            parts.add(row.getFeDesc());
        }
        if (StringUtils.hasText(row.getFmDesc())) {
            parts.add(row.getFmDesc());
        }
        if (StringUtils.hasText(row.getFcDesc())) {
            parts.add(row.getFcDesc());
        }
        return String.join(" → ", parts);
    }

    private String distribution(List<BizProcessStep> steps) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (BizProcessStep step : steps) {
            counts.merge(step.getStepType() == null ? "加工" : step.getStepType(), 1L, Long::sum);
        }
        return counts.entrySet().stream()
                .map(entry -> entry.getKey() + " " + entry.getValue())
                .reduce((left, right) -> left + " / " + right).orElse("");
    }

    private String frequency(CpRow row) {
        StringBuilder text = new StringBuilder();
        if (row.getFreqValue() != null) {
            text.append(row.getFreqValue());
        }
        if (StringUtils.hasText(row.getFreqUnit())) {
            text.append(row.getFreqUnit());
        }
        if (StringUtils.hasText(row.getFreqTrigger())) {
            if (!text.isEmpty()) {
                text.append(" / ");
            }
            text.append(row.getFreqTrigger());
        }
        return text.toString();
    }

    private String mapStudyType(String label) {
        if (label == null) {
            return null;
        }
        String text = label.replace(" ", "");
        if (text.contains("GR&R") || text.contains("GRR") || text.contains("均值极差")
                || text.contains("方差分析") || text.contains("计量型")) {
            return "GRR";
        }
        return null;
    }

    private LocalDate parseDate(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException exception) {
            return null;
        }
    }

    private LocalDateTime latest(List<FmeaRow> rows) {
        return rows.stream().map(FmeaRow::getUpdatedAt).filter(Objects::nonNull)
                .max(LocalDateTime::compareTo).orElse(null);
    }

    private LocalDateTime latestFlowTime(BizProcessFlow flow, List<BizProcessStep> steps) {
        LocalDateTime result = flow.getUpdatedAt();
        for (BizProcessStep step : steps) {
            if (step.getUpdatedAt() != null && (result == null || step.getUpdatedAt().isAfter(result))) {
                result = step.getUpdatedAt();
            }
        }
        return result;
    }

    private LocalDateTime latestCp(ControlPlan plan, List<CpRow> rows) {
        LocalDateTime result = plan.getUpdatedAt();
        for (CpRow row : rows) {
            if (row.getUpdatedAt() != null && (result == null || row.getUpdatedAt().isAfter(result))) {
                result = row.getUpdatedAt();
            }
        }
        return result;
    }

    private String decimal(Object value) {
        if (value == null) {
            return "";
        }
        try {
            return new BigDecimal(value.toString()).setScale(4, RoundingMode.HALF_UP).toPlainString();
        } catch (NumberFormatException exception) {
            return value.toString();
        }
    }

    private String text(Object value) {
        return value == null ? "" : value.toString();
    }

    private String firstText(String... values) {
        for (String value : values) {
            if (StringUtils.hasText(value)) return value;
        }
        return null;
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private CellWrite field(String section, String column, String label, String value) {
        return new CellWrite(section, -1, column, label, value);
    }

    private CellWrite cell(String section, int row, String column, String label, String value) {
        return new CellWrite(section, row, column, label, value);
    }

    private String cellKey(CellWrite write) {
        return write.section() + "." + (write.row() < 0 ? "-" : write.row()) + "." + write.column();
    }

    private Evaluation unavailable(String provider, String label, String note) {
        return new Evaluation(provider, label, false, null, List.of(), List.of(note), List.of(), false);
    }

    private Map<String, Object> previewOf(ApqpDeliverable deliverable, Evaluation evaluation) {
        ObjectNode root = (ObjectNode) formDataBinder.parse(deliverable.getDataJson());
        int overwrite = 0;
        int fillable = 0;
        List<Map<String, Object>> sample = new ArrayList<>();
        for (CellWrite write : evaluation.writes()) {
            if (!StringUtils.hasText(write.value())) {
                continue;
            }
            overwrite++;
            boolean blank = isBlank(root, write);
            if (blank) {
                fillable++;
            }
            if (sample.size() < 10) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("section", write.section());
                item.put("row", write.row() < 0 ? null : write.row() + 1);
                item.put("column", write.column());
                item.put("label", write.label());
                item.put("value", write.value());
                item.put("willWrite", blank);
                sample.add(item);
            }
        }
        JsonNode meta = root.path("_sync");
        String at = meta.path("at").asText("");
        LocalDateTime syncAt = parseDateTime(at);
        boolean stale = evaluation.sourceUpdatedAt() != null && syncAt != null
                && evaluation.sourceUpdatedAt().isAfter(syncAt);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("code", deliverable.getCode());
        result.put("name", deliverable.getName());
        result.put("provider", evaluation.provider());
        result.put("providerLabel", evaluation.label());
        result.put("available", evaluation.available());
        result.put("sourceUpdatedAt", evaluation.sourceUpdatedAt() == null ? null
                : evaluation.sourceUpdatedAt().toString());
        result.put("syncAt", StringUtils.hasText(at) ? at : null);
        result.put("stale", stale);
        result.put("total", overwrite);
        result.put("fillable", fillable);
        result.put("overwrite", overwrite);
        result.put("notes", evaluation.notes());
        result.put("sample", sample);
        result.put("push", evaluation.push());
        result.put("pullSupported", PULL_CODES.contains(deliverable.getCode()));
        return result;
    }

    private LocalDateTime parseDateTime(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException exception) {
            return null;
        }
    }

    private record CellWrite(String section, int row, String column, String label, String value) {
    }

    private record Evaluation(String provider, String label, boolean available,
                              LocalDateTime sourceUpdatedAt, List<String> sourceIds,
                              List<String> notes, List<CellWrite> writes, boolean push) {
    }
}
