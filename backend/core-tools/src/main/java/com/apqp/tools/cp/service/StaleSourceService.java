package com.apqp.tools.cp.service;

import com.apqp.tools.cp.entity.ControlPlan;
import com.apqp.tools.cp.entity.CpRow;
import com.apqp.tools.cp.mapper.CpRowMapper;
import com.apqp.tools.project.service.ProjectLifecycleService;
import org.springframework.transaction.annotation.Transactional;
import com.apqp.tools.cp.mapper.ControlPlanMapper;
import com.apqp.tools.spc.entity.SpcMeasurement;
import com.apqp.tools.spc.mapper.SpcMeasurementMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 上游数据变更后，给下游已批准的结论打「来源已变更」标记。
 *
 * <p><b>为什么是标记而不是自动退回草稿</b>：自动改状态会把 {@code approved_by} /
 * {@code approved_at} 冲掉，而审批记录本身是质量体系要留档的证据。标记保留历史，
 * 只是告诉看报告的人「这份结论的前提已经变了，请重新确认」。</p>
 *
 * <p><b>只标已批准的</b>：草稿本来就没定稿，无需提示；已退回的等重新提交时自然会重算。</p>
 *
 * <p>标记只增不减，由人处理：重新批准控制计划会清掉它的标记，重新同步监控项会清掉监控项的。</p>
 */
@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class StaleSourceService {

    private final ControlPlanMapper planMapper;
    private final SpcMeasurementMapper measurementMapper;
    private final CpRowMapper rowMapper;
    private final ProjectLifecycleService lifecycleService;

    /** PFMEA / PFD 改动后调用：把该项目所有已批准的控制计划标为待复核。 */
    public int markControlPlans(Long projectId, String reason) {
        if (projectId == null) {
            return 0;
        }
        lifecycleService.beginBusinessWrite(projectId);
        List<ControlPlan> plans = planMapper.selectList(Wrappers.<ControlPlan>lambdaQuery()
                .eq(ControlPlan::getProjectId, projectId)
                .eq(ControlPlan::getStatus, "已批准"));
        int marked = 0;
        for (ControlPlan plan : plans) {
            if (reason == null || reason.equals(plan.getStaleReason())) {
                continue;
            }
            plan.setStaleReason(reason);
            planMapper.updateById(plan);
            marked++;
        }
        // 沿链路继续往下标：监控项是从控制计划同步出来的，控制计划的依据变了，
        // 用这份依据算出来的控制图结论也就没了依据。只标 CP 不标监控项，
        // SPC 页面会继续显示「一切正常」，而它引用的前提已经改了。
        markMeasurementsOfProject(projectId, reason);
        return marked;
    }

    /** 控制计划改动后调用：把从它同步出来的监控项标为待复核。 */
    public int markMeasurementsOfPlan(Long cpId, String reason) {
        if (cpId == null) {
            return 0;
        }
        ControlPlan plan = planMapper.selectById(cpId);
        if (plan == null) return 0;
        lifecycleService.beginBusinessWrite(plan.getProjectId());
        List<Long> rowIds = rowMapper.selectList(Wrappers.<CpRow>lambdaQuery().eq(CpRow::getCpId, cpId))
                .stream().map(CpRow::getId).toList();
        if (rowIds.isEmpty()) return 0;
        List<SpcMeasurement> measurements = measurementMapper.selectList(
                Wrappers.<SpcMeasurement>lambdaQuery()
                        .eq(SpcMeasurement::getProjectId, plan.getProjectId())
                        .in(SpcMeasurement::getCpRowId, rowIds));
        return markMeasurements(measurements, reason);
    }

    /** 按项目标记所有来自控制计划的监控项（同步时用）。 */
    public int markMeasurementsOfProject(Long projectId, String reason) {
        if (projectId == null) {
            return 0;
        }
        lifecycleService.beginBusinessWrite(projectId);
        List<SpcMeasurement> measurements = measurementMapper.selectList(
                Wrappers.<SpcMeasurement>lambdaQuery()
                        .eq(SpcMeasurement::getProjectId, projectId)
                        .isNotNull(SpcMeasurement::getCpRowId));
        return markMeasurements(measurements, reason);
    }

    private int markMeasurements(List<SpcMeasurement> measurements, String reason) {
        int marked = 0;
        for (SpcMeasurement measurement : measurements) {
            if (reason == null || reason.equals(measurement.getStaleReason())) {
                continue;
            }
            measurement.setStaleReason(reason);
            measurementMapper.updateById(measurement);
            marked++;
        }
        return marked;
    }

    /**
     * 监控项重新同步后清掉标记。
     *
     * <p>同 {@link #clearPlan}：{@code updateById} 跳过 null，必须显式 set。</p>
     */
    public void clearMeasurement(Long measurementId) {
        if (measurementId == null) {
            return;
        }
        SpcMeasurement measurement = measurementMapper.selectById(measurementId);
        if (measurement == null) return;
        lifecycleService.beginBusinessWrite(measurement.getProjectId());
        measurementMapper.update(null, Wrappers.<SpcMeasurement>lambdaUpdate()
                .eq(SpcMeasurement::getId, measurementId)
                .set(SpcMeasurement::getStaleReason, null));
    }

    /**
     * 控制计划重新批准：前提已被人重新确认过，清掉标记。
     *
     * <p>必须用 UpdateWrapper 显式 set null：MyBatis-Plus 的 {@code updateById}
     * 默认跳过 null 字段，只把实体里的 staleReason 置空是写不进库的——
     * 标记会一直留着，用户重新批准了也还是显示「来源已变更」。</p>
     */
    public void clearPlan(ControlPlan plan) {
        if (plan == null || plan.getStaleReason() == null) {
            return;
        }
        lifecycleService.beginBusinessWrite(plan.getProjectId());
        planMapper.update(null, Wrappers.<ControlPlan>lambdaUpdate()
                .eq(ControlPlan::getId, plan.getId())
                .set(ControlPlan::getStaleReason, null));
        // 与 markControlPlans 对称：标记是沿链路往下打的，清除也要一起清，
        // 否则 CP 显示已复核、SPC 还挂着「来源已变更」。
        measurementMapper.update(null, Wrappers.<SpcMeasurement>lambdaUpdate()
                .eq(SpcMeasurement::getProjectId, plan.getProjectId())
                .isNotNull(SpcMeasurement::getCpRowId)
                .set(SpcMeasurement::getStaleReason, null));
        plan.setStaleReason(null);
    }
}
