package com.apqp.tools.spc.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.project.service.ProjectLifecycleService;
import com.apqp.tools.spc.AttributeCalculator;
import com.apqp.tools.spc.SpcCalculator;
import com.apqp.tools.spc.WecoRules;
import com.apqp.tools.spc.entity.SpcMeasurement;
import com.apqp.tools.spc.entity.SpcSubgroup;
import com.apqp.tools.cp.entity.ControlPlan;
import com.apqp.tools.cp.entity.CpRow;
import com.apqp.tools.cp.mapper.ControlPlanMapper;
import com.apqp.tools.cp.mapper.CpRowMapper;
import com.apqp.tools.spc.mapper.SpcMeasurementMapper;
import com.apqp.tools.spc.mapper.SpcSubgroupMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SpcService {

    private final SpcMeasurementMapper measurementMapper;
    private final SpcSubgroupMapper subgroupMapper;
    private final SpcCalculator calculator;
    private final AttributeCalculator attributeCalculator;
    private final ObjectMapper objectMapper;
    private final ControlPlanMapper planMapper;
    private final CpRowMapper cpRowMapper;
    private final com.apqp.tools.cp.service.StaleSourceService staleSourceService;
    private final ProjectLifecycleService projectLifecycleService;
    private final ProjectAccessService projectAccessService;

    public List<SpcMeasurement> measurements(Long projectId) {
        projectAccessService.requireMember(projectId);
        return measurementMapper.selectList(Wrappers.<SpcMeasurement>lambdaQuery()
                .eq(SpcMeasurement::getProjectId, projectId)
                .orderByAsc(SpcMeasurement::getCode));
    }

    public SpcMeasurement measurement(Long id) {
        SpcMeasurement measurement = measurementMapper.selectById(id);
        if (measurement == null) {
            throw new BizException(404, "监控项不存在");
        }
        projectAccessService.requireMember(measurement.getProjectId());
        return measurement;
    }

    @Transactional
    public Long createMeasurement(Long projectId, SpcMeasurement payload) {
        projectLifecycleService.beginBusinessWrite(projectId);
        validateControlPlanProject(projectId, payload.getCpRowId());
        if (payload.getCode() == null || payload.getCode().isBlank()) {
            throw new BizException("监控项编号不能为空");
        }
        Long existing = measurementMapper.selectCount(Wrappers.<SpcMeasurement>lambdaQuery()
                .eq(SpcMeasurement::getProjectId, projectId)
                .eq(SpcMeasurement::getCode, payload.getCode()));
        if (existing != null && existing > 0) {
            throw new BizException("监控项编号已存在：" + payload.getCode());
        }
        if (payload.getLsl() != null && payload.getUsl() != null
                && payload.getLsl().compareTo(payload.getUsl()) >= 0) {
            throw new BizException("规格下限必须小于上限");
        }
        payload.setProjectId(projectId);
        if (payload.getChartType() == null) {
            payload.setChartType("XBAR-R");
        }
        if (payload.getCpkTarget() == null) {
            payload.setCpkTarget(new BigDecimal("1.33"));
        }
        if (payload.getBeforeSort() == null) {
            payload.setBeforeSort(1);
        }
        measurementMapper.insert(payload);
        return payload.getId();
    }

    /**
     * 修改监控项：规格限、控制图类型、目标 Cpk、分辨率与显示位数。
     *
     * <p>之前没有编辑入口，从控制计划同步出来的监控项拿不到 LSL/USL，永远算不出 Cpk。</p>
     */
    @Transactional
    public void updateMeasurement(Long id, SpcMeasurement patch) {
        SpcMeasurement measurement = requireMeasurementForWrite(id);
        if (patch.getLsl() != null) {
            measurement.setLsl(patch.getLsl());
        }
        if (patch.getUsl() != null) {
            measurement.setUsl(patch.getUsl());
        }
        // 只改一侧时必须拿另一侧比：之前只在两个都传时才校验，
        // 单独 PUT {"lsl":99} 能把 LSL 写到 USL 之上，随后 Cpk 变负数还进汇总。
        if (measurement.getLsl() != null && measurement.getUsl() != null
                && measurement.getLsl().compareTo(measurement.getUsl()) >= 0) {
            throw new BizException("规格下限必须小于上限（当前 LSL="
                    + measurement.getLsl().toPlainString()
                    + "，USL=" + measurement.getUsl().toPlainString() + "）");
        }
        if (patch.getChartType() != null && !patch.getChartType().isBlank()) {
            measurement.setChartType(patch.getChartType().toUpperCase());
        }
        if (patch.getCpkTarget() != null) {
            measurement.setCpkTarget(patch.getCpkTarget());
        }
        if (patch.getAttributeTarget() != null) {
            measurement.setAttributeTarget(patch.getAttributeTarget());
        }
        if (patch.getResolution() != null) {
            if (patch.getResolution().signum() <= 0) {
                throw new BizException("分辨率必须大于 0");
            }
            measurement.setResolution(patch.getResolution());
        }
        if (patch.getDecimalPlaces() != null) {
            int places = patch.getDecimalPlaces();
            if (places < 0 || places > 6) {
                throw new BizException("显示位数只能在 0–6 之间");
            }
            measurement.setDecimalPlaces(places);
        }
        if (patch.getUnit() != null) {
            measurement.setUnit(patch.getUnit());
        }
        if (patch.getRuleMask() != null) {
            int mask = patch.getRuleMask();
            if (mask < 0 || mask > WecoRules.ALL_RULES_MASK) {
                throw new BizException("判异规则掩码必须在 0–255 之间");
            }
            measurement.setRuleMask(mask);
        }
        measurementMapper.updateById(measurement);
    }

    /** 显示位数：人工指定 → 分辨率推导 → 数据本身，上限 6。 */
    public int effectiveDecimals(SpcMeasurement measurement, List<SpcSubgroup> rows) {
        if (measurement.getDecimalPlaces() != null) {
            return Math.max(0, Math.min(6, measurement.getDecimalPlaces()));
        }
        if (measurement.getResolution() != null && measurement.getResolution().signum() > 0) {
            int scale = Math.max(0, measurement.getResolution().stripTrailingZeros().scale());
            return Math.min(6, scale);
        }
        int decimals = 0;
        for (SpcSubgroup row : rows) {
            for (BigDecimal value : fromJson(row.getValuesJson())) {
                if (value != null) {
                    decimals = Math.max(decimals, Math.max(0, value.stripTrailingZeros().scale()));
                }
            }
        }
        return Math.min(6, decimals);
    }

    /** 导入一组子组数据并重算：覆盖该监控项已有数据。 */
    @Transactional
    public int importSubgroups(Long measurementId, List<List<BigDecimal>> subgroups,
                               List<String> labels) {
        requireMeasurementForWrite(measurementId);
        subgroupMapper.delete(Wrappers.<SpcSubgroup>lambdaQuery()
                .eq(SpcSubgroup::getMeasurementId, measurementId));
        return insertSubgroups(measurementId, subgroups, labels);
    }

    private int insertSubgroups(Long measurementId, List<List<BigDecimal>> subgroups, List<String> labels) {
        if (subgroups == null || subgroups.isEmpty()) {
            throw new BizException("导入数据为空");
        }
        int seq = 0;
        for (int i = 0; i < subgroups.size(); i++) {
            List<BigDecimal> values = subgroups.get(i);
            if (values == null || values.isEmpty()) {
                throw new BizException("第 " + (i + 1) + " 个子组为空");
            }
            SpcSubgroup subgroup = new SpcSubgroup();
            subgroup.setMeasurementId(measurementId);
            subgroup.setSeq(++seq);
            subgroup.setBatchNo(labels != null && i < labels.size() ? labels.get(i) : "S" + seq);
            subgroup.setSampledAt(LocalDateTime.now());
            subgroup.setValuesJson(toJson(values));
            BigDecimal mean = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                    .divide(BigDecimal.valueOf(values.size()), 6, RoundingMode.HALF_UP);
            BigDecimal max = values.stream().max(BigDecimal::compareTo).orElseThrow();
            BigDecimal min = values.stream().min(BigDecimal::compareTo).orElseThrow();
            subgroup.setMeanValue(mean);
            subgroup.setRangeValue(max.subtract(min));
            subgroupMapper.insert(subgroup);
        }
        return seq;
    }

    /** 计数型控制图：P / NP / C / U。子组记录不合格数（或缺陷数）与样本量。 */
    public AttributeCalculator.Result computeAttribute(Long measurementId) {
        return computeAttribute(measurement(measurementId), loadSubgroups(measurementId));
    }

    private AttributeCalculator.Result computeAttribute(SpcMeasurement measurement, List<SpcSubgroup> rows) {
        if (rows.size() < 2) {
            throw new BizException("子组数据不足（当前 " + rows.size() + " 组，至少 2 组）");
        }
        List<AttributeCalculator.Sample> samples = new ArrayList<>();
        for (SpcSubgroup row : rows) {
            List<BigDecimal> values = fromJson(row.getValuesJson());
            if (values.size() < 2) {
                throw new BizException("计数型子组需要「不合格数 + 样本量」两个值（第 "
                        + row.getSeq() + " 组只有 " + values.size() + " 个）");
            }
            samples.add(new AttributeCalculator.Sample(
                    row.getBatchNo() == null ? "S" + row.getSeq() : row.getBatchNo(),
                    values.get(0).longValue(), values.get(1).longValue()));
        }
        try {
            return attributeCalculator.compute(measurement.getChartType(), samples,
                    measurement.getAttributeTarget());
        } catch (IllegalArgumentException exception) {
            throw new BizException(exception.getMessage());
        }
    }

    /** 是否计数型图。 */
    public boolean isAttribute(String chartType) {
        return chartType != null && List.of("P", "NP", "C", "U")
                .contains(chartType.toUpperCase());
    }

    /** 计算并返回控制图 + 能力指数。 */
    public SpcCalculator.Result compute(Long measurementId) {
        return compute(measurement(measurementId), loadSubgroups(measurementId));
    }

    private SpcCalculator.Result compute(SpcMeasurement measurement, List<SpcSubgroup> rows) {
        if (isAttribute(measurement.getChartType())) {
            throw new BizException("该监控项是计数型控制图（" + measurement.getChartType()
                    + "），不能按 X̄-R / X̄-S 计算，请用 /spc/{id}/compute-attribute");
        }
        if (rows.size() < 2) {
            throw new BizException("子组数据不足（当前 " + rows.size() + " 组，至少 2 组）");
        }
        List<SpcCalculator.Subgroup> subgroups = new ArrayList<>();
        for (SpcSubgroup row : rows) {
            List<BigDecimal> values = fromJson(row.getValuesJson());
            subgroups.add(new SpcCalculator.Subgroup(
                    row.getBatchNo() == null ? "S" + row.getSeq() : row.getBatchNo(), values));
        }
        try {
            return calculator.compute(measurement.getChartType(), subgroups,
                    measurement.getLsl(), measurement.getUsl(), measurement.getCpkTarget(),
                    effectiveDecimals(measurement, rows),
                    WecoRules.rulesOf(measurement.getRuleMask()));
        } catch (IllegalArgumentException exception) {
            throw new BizException(exception.getMessage());
        }
    }

    public List<SpcSubgroup> subgroups(Long measurementId) {
        measurement(measurementId);
        return loadSubgroups(measurementId);
    }

    private List<SpcSubgroup> loadSubgroups(Long measurementId) {
        return subgroupMapper.selectList(Wrappers.<SpcSubgroup>lambdaQuery()
                .eq(SpcSubgroup::getMeasurementId, measurementId)
                .orderByAsc(SpcSubgroup::getSeq));
    }

    private String toJson(List<BigDecimal> values) {
        try {
            return objectMapper.writeValueAsString(values);
        } catch (Exception exception) {
            throw new BizException("子组数据序列化失败");
        }
    }

    private List<BigDecimal> fromJson(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<List<BigDecimal>>() {
            });
        } catch (Exception exception) {
            throw new BizException("子组数据解析失败");
        }
    }

    /** 供演示数据初始化使用。 */
    @Transactional
    public void seed(Long projectId, String code, String name, String chartType, String unit,
                     BigDecimal lsl, BigDecimal usl, List<String> labels,
                     List<List<BigDecimal>> data, BigDecimal cpkTarget) {
        projectLifecycleService.beginBusinessWrite(projectId);
        SpcMeasurement measurement = new SpcMeasurement();
        measurement.setProjectId(projectId);
        measurement.setCode(code);
        measurement.setName(name);
        measurement.setChartType(chartType);
        measurement.setUnit(unit);
        measurement.setLsl(lsl);
        measurement.setUsl(usl);
        measurement.setCpkTarget(cpkTarget == null ? new BigDecimal("1.33") : cpkTarget);
        measurement.setSubgroupSize(data.isEmpty() ? 5 : data.get(0).size());
        measurement.setBeforeSort(1);
        measurementMapper.insert(measurement);
        // 初始化没有登录会话；只向本事务刚创建的监控项插入数据。
        insertSubgroups(measurement.getId(), data, labels);
    }

    /**
     * 从「已发布」的控制计划同步监控项。
     *
     * <p>只有批准（发布）后的 CP 才代表受控的过程设计；草稿阶段同步监控项会把还在改的过程特性
     * 带进 SPC，导致控制图对应的是不存在的工艺。同步按工序号 + 过程特性幂等匹配，
     * 已存在的监控项会补齐/更新数值规格限，不动已采的数据。</p>
     *
     * @return 新增 / 更新 / 跳过 的数量
     */
    @Transactional
    public Map<String, Object> syncFromControlPlan(Long projectId, String chartType) {
        projectLifecycleService.beginBusinessWrite(projectId);
        List<ControlPlan> plans = planMapper.selectList(Wrappers.<ControlPlan>lambdaQuery()
                .eq(ControlPlan::getProjectId, projectId));
        List<ControlPlan> published = plans.stream()
                .filter(plan -> "已批准".equals(plan.getStatus()) || "已发布".equals(plan.getStatus()))
                .toList();
        if (published.isEmpty()) {
            throw new BizException("没有已发布的控制计划，不能同步监控项"
                    + "（现有 " + plans.size() + " 份均为草稿，请先批准控制计划）");
        }
        String defaultType = chartType == null ? "XBAR-R" : chartType.toUpperCase();
        int inserted = 0;
        int updated = 0;
        int skippedNoSpc = 0;
        List<String> skipped = new ArrayList<>();
        List<String> missingLimitItems = new ArrayList<>();
        for (ControlPlan plan : published) {
            List<CpRow> rows = cpRowMapper.selectList(Wrappers.<CpRow>lambdaQuery()
                    .eq(CpRow::getCpId, plan.getId())
                    .orderByAsc(CpRow::getSeq));
            for (CpRow row : rows) {
                // 只有控制计划里勾了「应用 SPC」的特性才建监控项，避免把全表工序都塞进 SPC
                if (row.getSpcApplied() == null || row.getSpcApplied() != 1) {
                    skippedNoSpc++;
                    continue;
                }
                if (row.getId() == null || row.getProcessChar() == null || row.getProcessChar().isBlank()) {
                    skipped.add("CP 行 " + row.getId() + " 缺少稳定行 ID 或过程特性");
                    continue;
                }
                String type = row.getSpcChartType() == null || row.getSpcChartType().isBlank()
                        ? defaultType : row.getSpcChartType().toUpperCase();
                // 控制计划行 ID 是稳定且唯一的来源键，不再用易碰撞的特性文本 hash。
                String code = "CP-" + row.getId();
                BigDecimal cpTarget = row.getSpcTarget();
                BigDecimal cpLsl = row.getSpcLsl();
                BigDecimal cpUsl = row.getSpcUsl();
                if (cpLsl != null && cpUsl != null && cpLsl.compareTo(cpUsl) >= 0) {
                    skipped.add(code + " " + row.getProcessChar() + "：SPC 规格下限不小于上限");
                    continue;
                }
                SpcMeasurement existing = measurementMapper.selectOne(Wrappers.<SpcMeasurement>lambdaQuery()
                        .eq(SpcMeasurement::getProjectId, projectId)
                        .eq(SpcMeasurement::getCpRowId, row.getId())
                        .last("LIMIT 1"));
                if (existing == null) {
                    if (measurementMapper.selectCount(Wrappers.<SpcMeasurement>lambdaQuery()
                            .eq(SpcMeasurement::getProjectId, projectId)
                            .eq(SpcMeasurement::getCode, code)) > 0) {
                        throw new BizException(409, "监控项编号已被其他来源占用：" + code);
                    }
                }
                if (existing == null) {
                    // 兼容升级前已按旧 hash 编码同步过的监控项，匹配后迁移到稳定来源关系。
                    String legacyCode = "CP-" + plan.getStage() + "-"
                            + (row.getStepNo() == null ? "0" : row.getStepNo())
                            + "-" + Math.abs(row.getProcessChar().hashCode() % 1000);
                    existing = measurementMapper.selectOne(Wrappers.<SpcMeasurement>lambdaQuery()
                            .eq(SpcMeasurement::getProjectId, projectId)
                            .eq(SpcMeasurement::getCode, legacyCode)
                            .isNull(SpcMeasurement::getCpRowId)
                            .eq(SpcMeasurement::getName, row.getProcessChar())
                            .last("LIMIT 1"));
                }
                if (existing != null) {
                    boolean changed = false;
                    if (existing.getCpRowId() == null) {
                        existing.setCpRowId(row.getId());
                        changed = true;
                    }
                    if (existing.getChartType() == null) {
                        existing.setChartType(type);
                        changed = true;
                    }
                    // 走到这一步说明人重新看过控制计划并同步了一次，前提已重新确认，清掉变更标记。
                    // updateById 跳过 null，所以清标记走单独的 UpdateWrapper 分支。
                    if (existing.getStaleReason() != null) {
                        staleSourceService.clearMeasurement(existing.getId());
                        existing.setStaleReason(null);
                    }
                    // 控制计划是规格设计的来源：同步时用 CP 的数值覆盖监控项，
                    // 不改变已经采集的子组数据，只影响后续 Cp/Cpk 的计算。
                    if (cpTarget != null && !sameValue(cpTarget, existing.getTarget())) {
                        existing.setTarget(cpTarget);
                        changed = true;
                    }
                    if (cpLsl != null && !sameValue(cpLsl, existing.getLsl())) {
                        existing.setLsl(cpLsl);
                        changed = true;
                    }
                    if (cpUsl != null && !sameValue(cpUsl, existing.getUsl())) {
                        existing.setUsl(cpUsl);
                        changed = true;
                    }
                    if (changed) {
                        measurementMapper.updateById(existing);
                        updated++;
                    } else {
                        skipped.add(code + " " + row.getProcessChar());
                    }
                    if (missingLimits(existing, type)) {
                        missingLimitItems.add(code + " " + row.getProcessChar());
                    }
                    continue;
                }
                SpcMeasurement measurement = new SpcMeasurement();
                measurement.setProjectId(projectId);
                measurement.setCpRowId(row.getId());
                measurement.setCode(code);
                measurement.setName(row.getProcessChar());
                measurement.setChartType(type);
                measurement.setUnit(null);
                measurement.setTarget(cpTarget);
                measurement.setLsl(cpLsl);
                measurement.setUsl(cpUsl);
                measurement.setSubgroupSize(5);
                measurement.setCpkTarget(new BigDecimal("1.33"));
                measurement.setBeforeSort(1);
                measurementMapper.insert(measurement);
                inserted++;
                if (missingLimits(measurement, type)) {
                    missingLimitItems.add(code + " " + row.getProcessChar());
                }
            }
        }
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("plans", published.size());
        result.put("inserted", inserted);
        result.put("updated", updated);
        result.put("skipped", skipped.size());
        result.put("skippedNoSpc", skippedNoSpc);
        result.put("skippedItems", skipped);
        result.put("missingLimits", missingLimitItems.size());
        result.put("missingLimitItems", missingLimitItems);
        return result;
    }

    /** 计量型监控项没有 LSL 也没有 USL 时，Cpk 无法计算。 */
    private boolean missingLimits(SpcMeasurement measurement, String type) {
        return !isAttribute(type) && measurement.getLsl() == null && measurement.getUsl() == null;
    }

    private boolean sameValue(BigDecimal left, BigDecimal right) {
        return left != null && right != null && left.compareTo(right) == 0;
    }

    private SpcMeasurement requireMeasurementForWrite(Long id) {
        SpcMeasurement measurement = measurement(id);
        projectLifecycleService.beginBusinessWrite(measurement.getProjectId());
        return measurement(id);
    }

    private void validateControlPlanProject(Long projectId, Long cpRowId) {
        if (cpRowId == null) return;
        CpRow row = cpRowMapper.selectById(cpRowId);
        ControlPlan plan = row == null ? null : planMapper.selectById(row.getCpId());
        if (plan == null || !projectId.equals(plan.getProjectId())) {
            throw new BizException("控制计划行不存在或属于其他项目");
        }
    }

    /** 看板汇总用：按监控项返回 Cpk 与判异数。 */
    public List<Map<String, Object>> summary(Long projectId) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (SpcMeasurement measurement : measurements(projectId)) {
            Map<String, Object> item = new java.util.LinkedHashMap<>();
            item.put("id", measurement.getId());
            item.put("code", measurement.getCode());
            item.put("name", measurement.getName());
            item.put("chartType", measurement.getChartType());
            item.put("cpkTarget", measurement.getCpkTarget());
            // 来源控制计划被改过时前端要给「请重新确认」提示，而不是当成正常结论展示
            item.put("staleReason", measurement.getStaleReason());
            item.put("updatedAt", measurement.getUpdatedAt());
            try {
                if (isAttribute(measurement.getChartType())) {
                    AttributeCalculator.Result computed = computeAttribute(measurement.getId());
                    item.put("cp", null);
                    item.put("cpk", null);
                    item.put("ppk", null);
                    item.put("sigmaWithin", null);
                    item.put("subgroupCount", computed.subgroupCount());
                    item.put("violations", computed.violations().size());
                    item.put("verdict", computed.verdict()
                            + "；平均不合格率 " + AttributeCalculator.percentText(computed.averageRate()));
                    result.add(item);
                    continue;
                }
                SpcCalculator.Result computed = compute(measurement.getId());
                item.put("cp", computed.cp());
                item.put("cpk", computed.cpk());
                item.put("ppk", computed.ppk());
                item.put("sigmaWithin", computed.sigmaWithin());
                item.put("subgroupCount", computed.subgroupCount());
                // 看板上的「判异数」是主图 + 副图的合计，页面里分两组展示
                item.put("violations", computed.violations().size()
                        + computed.secondaryViolations().size());
                item.put("verdict", computed.capabilityVerdict());
            } catch (BizException exception) {
                item.put("cpk", null);
                item.put("verdict", exception.getMessage());
                item.put("violations", 0);
                item.put("subgroupCount", subgroups(measurement.getId()).size());
            }
            result.add(item);
        }
        return result;
    }
}
