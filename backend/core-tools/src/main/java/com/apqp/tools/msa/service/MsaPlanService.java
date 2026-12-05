package com.apqp.tools.msa.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.project.service.ProjectLifecycleService;
import com.apqp.tools.apqp.mapper.ApqpDeliverableMapper;
import com.apqp.tools.msa.entity.MsaGauge;
import com.apqp.tools.msa.entity.MsaPlan;
import com.apqp.tools.msa.mapper.MsaGaugeMapper;
import com.apqp.tools.msa.mapper.MsaPlanMapper;
import com.apqp.tools.project.entity.ApqpProject;
import com.apqp.tools.project.mapper.ApqpProjectMapper;
import com.apqp.tools.spc.entity.MsaStudy;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Year;
import java.util.List;
import java.util.Set;

/**
 * 公司级 MSA 计划。
 *
 * <p>两条入口：</p>
 * <ol>
 *   <li>量具台账点「加入 MSA 计划」→ 生成待研究项（source=台账，status=计划）；</li>
 *   <li>项目里保存 MSA 研究 → 回写结论（source=项目，status=已完成）。</li>
 * </ol>
 * <p>回写时优先认领同一台量具 + 同一特性的待研究计划，这样台账下发的任务会自然闭环，
 * 而不是每次研究都在公司层面多出一条重复记录。</p>
 */
@Service
@RequiredArgsConstructor
public class MsaPlanService {

    private static final Set<String> STATUSES = Set.of("计划", "进行中", "已完成");

    private final MsaPlanMapper planMapper;
    private final MsaGaugeMapper gaugeMapper;
    private final ApqpProjectMapper projectMapper;
    private final ApqpDeliverableMapper deliverableMapper;
    private final ProjectLifecycleService lifecycleService;
    private final ProjectAccessService projectAccessService;

    public List<MsaPlan> list(String status, Long projectId) {
        Set<Long> visible = null;
        if (projectId != null) {
            projectAccessService.requireMember(projectId);
        } else if (projectAccessService.requiresAccessEnforcement()) {
            visible = projectAccessService.visibleProjectIds();
        }
        List<MsaPlan> plans = planMapper.selectList(Wrappers.<MsaPlan>lambdaQuery()
                .eq(StringUtils.hasText(status), MsaPlan::getStatus, status)
                .eq(projectId != null, MsaPlan::getProjectId, projectId)
                .orderByAsc(MsaPlan::getStatus)
                .orderByAsc(MsaPlan::getPlannedDate)
                .orderByDesc(MsaPlan::getId));
        if (visible == null) {
            return plans;
        }
        Set<Long> allowed = visible;
        return plans.stream()
                .filter(plan -> plan.getProjectId() == null || allowed.contains(plan.getProjectId()))
                .toList();
    }

    /** 从量具台账下发一条计划。 */
    @Transactional
    public Long addFromGauge(Long gaugeId, String charName, BigDecimal tolerance,
                             LocalDate plannedDate, String owner, String remark) {
        MsaGauge gauge = gaugeMapper.selectById(gaugeId);
        if (gauge == null) {
            throw new BizException(404, "量具不存在：" + gaugeId);
        }
        if ("报废".equals(gauge.getStatus())) {
            throw new BizException("量具 " + gauge.getCode() + " 已报废，不能加入 MSA 计划");
        }
        if (!StringUtils.hasText(charName)) {
            throw new BizException("被测量特性不能为空");
        }
        MsaPlan plan = new MsaPlan();
        plan.setGaugeId(gauge.getId());
        plan.setGaugeCode(gauge.getCode());
        plan.setGaugeName(gauge.getName());
        plan.setCharName(charName.trim());
        plan.setTolerance(tolerance);
        plan.setStudyType("GRR");
        plan.setStatus("计划");
        plan.setSource("台账");
        plan.setPlannedDate(plannedDate == null ? LocalDate.now().plusDays(30) : plannedDate);
        plan.setOwner(StringUtils.hasText(owner) ? owner : gauge.getOwner());
        plan.setRemark(remark);
        insertWithNextCode(plan);
        return plan.getId();
    }

    /**
     * 交付物 P3-09 下发计划：按「交付物 + 行键」幂等。
     *
     * <p>已认领研究（studyId 有值）的计划不再覆盖，避免把已完成的结论改回「计划」；
     * 其余字段以交付物为准，人工在 MSA 工作台改过的状态保持不变。</p>
     */
    @Transactional
    public DeliverableUpsert upsertFromDeliverable(Long deliverableId, String rowKey, Long projectId,
                                                   String projectName, Long gaugeId, String gaugeCode,
                                                   String gaugeName, String charName, String studyType,
                                                   BigDecimal tolerance, LocalDate plannedDate,
                                                   String owner, String remark) {
        lifecycleService.beginBusinessWrite(projectId);
        var origin = deliverableMapper.selectById(deliverableId);
        if (origin == null || !projectId.equals(origin.getProjectId())) {
            throw new BizException("来源交付物不存在或属于其他项目");
        }
        MsaPlan plan = planMapper.selectOne(Wrappers.<MsaPlan>lambdaQuery()
                .eq(MsaPlan::getOriginDeliverableId, deliverableId)
                .eq(MsaPlan::getOriginRowKey, rowKey)
                .last("LIMIT 1"));
        boolean created = false;
        if (plan == null) {
            plan = new MsaPlan();
            plan.setSource("交付物");
            plan.setOriginDeliverableId(deliverableId);
            plan.setOriginRowKey(rowKey);
            plan.setStatus("计划");
            created = true;
        }
        if (plan.getStudyId() != null) {
            return new DeliverableUpsert(plan, false);
        }
        plan.setGaugeId(gaugeId);
        plan.setGaugeCode(gaugeCode);
        plan.setGaugeName(gaugeName);
        plan.setCharName(charName);
        plan.setStudyType(studyType);
        plan.setTolerance(tolerance);
        plan.setPlannedDate(plannedDate == null ? LocalDate.now().plusDays(30) : plannedDate);
        plan.setOwner(StringUtils.hasText(owner) ? owner : plan.getOwner());
        if (StringUtils.hasText(remark)) {
            plan.setRemark(remark);
        }
        plan.setProjectId(projectId);
        plan.setProjectName(projectName);
        if (created) {
            insertWithNextCode(plan);
        } else {
            planMapper.updateById(plan);
        }
        return new DeliverableUpsert(plan, created);
    }

    /** 一次取回某交付物的全部来源计划，避免回填状态时逐行查询。 */
    public List<MsaPlan> plansByOrigin(Long deliverableId) {
        return planMapper.selectList(Wrappers.<MsaPlan>lambdaQuery()
                .eq(MsaPlan::getOriginDeliverableId, deliverableId));
    }

    /** 把旧行键（表格 no / 下标）迁移到稳定行键，重新下发时保持关联。 */
    @Transactional
    public void rekeyOrigin(Long planId, String newKey) {
        MsaPlan plan = planMapper.selectById(planId);
        if (plan == null) {
            return;
        }
        if (plan.getProjectId() != null) {
            lifecycleService.beginBusinessWrite(plan.getProjectId());
            plan = planMapper.selectById(planId);
        }
        if (plan == null || newKey.equals(plan.getOriginRowKey())) {
            return;
        }
        plan.setOriginRowKey(newKey);
        planMapper.updateById(plan);
    }

    public MsaPlan findByOrigin(Long deliverableId, String rowKey) {
        return planMapper.selectOne(Wrappers.<MsaPlan>lambdaQuery()
                .eq(MsaPlan::getOriginDeliverableId, deliverableId)
                .eq(MsaPlan::getOriginRowKey, rowKey)
                .last("LIMIT 1"));
    }

    public record DeliverableUpsert(MsaPlan plan, boolean created) {
    }

    @Transactional
    public void updateStatus(Long id, String status) {
        if (!STATUSES.contains(status)) {
            throw new BizException("计划状态只能是 计划 / 进行中 / 已完成");
        }
        MsaPlan plan = require(id);
        lockProject(plan);
        // 加锁后重新读：等锁期间别的请求可能已改过状态，不能拿加锁前的快照回写。
        plan = planMapper.selectById(id);
        if (plan == null) {
            throw new BizException(404, "MSA 计划不存在");
        }
        plan.setStatus(status);
        if ("已完成".equals(status) && plan.getCompletedAt() == null) {
            plan.setCompletedAt(LocalDateTime.now());
        }
        planMapper.updateById(plan);
    }

    @Transactional
    public void delete(Long id) {
        lockProject(require(id));
        planMapper.deleteById(id);
    }

    /**
     * 项目研究保存后回写公司级计划。
     *
     * <p>先按 studyId 找（重复保存），再按「量具 + 特性」认领待研究计划，最后才新建。</p>
     */
    @Transactional
    public MsaPlan completeFromStudy(MsaStudy study, String operator) {
        lifecycleService.beginBusinessWrite(study.getProjectId());
        MsaPlan plan = planMapper.selectOne(Wrappers.<MsaPlan>lambdaQuery()
                .eq(MsaPlan::getStudyId, study.getId()));
        // 量具可能只填了编号（台账里没登记），所以按「id 或编号」都能认领
        if (plan == null && (study.getGaugeId() != null || StringUtils.hasText(study.getGaugeCode()))) {
            // 先在同项目内认领，再认领带交付物来源的空挂计划，最后才是任意未完成计划：
            // 否则同一量具可能被别的项目的计划抢走，P3-09 永远等不到回填。
            plan = claim(study, true, true);
            if (plan == null) {
                plan = claim(study, false, true);
            }
            if (plan == null) {
                plan = claim(study, false, false);
            }
        }
        if (plan == null) {
            plan = new MsaPlan();
            plan.setStudyType("GRR");
            plan.setSource("项目");
            plan.setGaugeId(study.getGaugeId());
            plan.setGaugeCode(study.getGaugeCode());
            plan.setGaugeName(study.getGaugeName());
            plan.setCharName(study.getCharName());
            plan.setOwner(operator);
        }
        if (plan.getProjectId() != null && !study.getProjectId().equals(plan.getProjectId())) {
            throw new BizException("MSA 计划属于其他项目");
        }
        lockProject(plan);
        plan.setStatus("已完成");
        plan.setStudyId(study.getId());
        plan.setTolerance(study.getTolerance());
        plan.setProjectId(study.getProjectId());
        plan.setProjectName(projectName(study.getProjectId()));
        plan.setCompletedAt(study.getStudiedAt() == null ? LocalDateTime.now() : study.getStudiedAt());
        plan.setRemark(plan.getRemark() == null
                ? study.getCode() + " " + study.getJudgment()
                : plan.getRemark() + "；" + study.getCode() + " " + study.getJudgment());
        if (plan.getId() == null) {
            insertWithNextCode(plan);
        } else {
            planMapper.updateById(plan);
        }
        return plan;
    }

    /**
     * 编号生成与插入放在一起，撞号时重试。
     *
     * <p>“查最大号 +1”在并发下必然可能撞上已存在的编号；code 上有唯一索引，
     * 这里把唯一键冲突转成下一次尝试，避免直接把 500 抛给前端。</p>
     */
    private void insertWithNextCode(MsaPlan plan) {
        // PostgreSQL 在语句失败后会中止整个事务，直接重试只会得到
        // “current transaction is aborted”。每次尝试包在 savepoint 里，失败先回滚到它。
        TransactionStatus status = TransactionAspectSupport.currentTransactionStatus();
        for (int attempt = 1; attempt <= 3; attempt++) {
            plan.setCode(nextCode());
            Object savepoint = status.createSavepoint();
            try {
                planMapper.insert(plan);
                status.releaseSavepoint(savepoint);
                return;
            } catch (DuplicateKeyException exception) {
                status.rollbackToSavepoint(savepoint);
                if (attempt == 3) {
                    throw new BizException(409, "MSA 计划编号生成冲突，请重试");
                }
                plan.setId(null);
            }
        }
    }

    /**
     * 研究被删除时，把对应计划退回「计划」状态，避免台账里留下挂空的已完成项。
     *
     * <p>必须用 UpdateWrapper 显式 set null：MyBatis-Plus 的 updateById 默认跳过 null 字段，
     * 只改 status 会把 studyId 留在原处，计划看起来已完成但其实研究已经删了。</p>
     */
    @Transactional
    public MsaPlan reopenByStudy(Long studyId) {
        MsaPlan plan = planMapper.selectOne(Wrappers.<MsaPlan>lambdaQuery()
                .eq(MsaPlan::getStudyId, studyId));
        if (plan == null) {
            return null;
        }
        lockProject(plan);
        planMapper.update(null, Wrappers.<MsaPlan>lambdaUpdate()
                .eq(MsaPlan::getId, plan.getId())
                .set(MsaPlan::getStudyId, null)
                .set(MsaPlan::getStatus, "计划")
                .set(MsaPlan::getCompletedAt, null));
        plan.setStudyId(null);
        plan.setStatus("计划");
        plan.setCompletedAt(null);
        return plan;
    }

    /**
     * 认领一条待完成的计划。
     *
     * @param sameProject true 时只认同项目的计划
     * @param preferOrigin true 时带交付物来源的计划优先（P3-09 下发的那条）
     */
    private MsaPlan claim(MsaStudy study, boolean sameProject, boolean preferOrigin) {
        var query = Wrappers.<MsaPlan>lambdaQuery()
                .eq(MsaPlan::getCharName, study.getCharName())
                .ne(MsaPlan::getStatus, "已完成")
                .eq(sameProject, MsaPlan::getProjectId, study.getProjectId())
                .isNull(!sameProject, MsaPlan::getProjectId)
                .isNull(!sameProject, MsaPlan::getOriginDeliverableId);
        if (study.getGaugeId() != null) {
            query.eq(MsaPlan::getGaugeId, study.getGaugeId());
        } else {
            query.eq(MsaPlan::getGaugeCode, study.getGaugeCode());
        }
        if (preferOrigin) {
            // H2 / MySQL 的 DESC 都把 NULL 排在最后，带来源的计划自然排在前面
            query.orderByDesc(MsaPlan::getOriginDeliverableId);
        }
        query.orderByAsc(MsaPlan::getId).last("LIMIT 1");
        return planMapper.selectOne(query);
    }

    private String projectName(Long projectId) {
        if (projectId == null) {
            return null;
        }
        ApqpProject project = projectMapper.selectById(projectId);
        return project == null ? null : project.getCode() + " " + project.getName();
    }

    /**
     * 生成下一个计划编号。
     *
     * <p>必须按「含已删除行」的最大号 +1：逻辑删除的编号仍然占着唯一索引，
     * 按未删除行数去推号会撞上被删掉的编号。</p>
     */
    private String nextCode() {
        String prefix = "MP-" + Year.now().getValue() + "-";
        String max = planMapper.maxCodeIncludingDeleted(prefix);
        int next = 1;
        if (max != null && max.length() > prefix.length()) {
            try {
                next = Integer.parseInt(max.substring(prefix.length())) + 1;
            } catch (NumberFormatException ignored) {
                next = 1;
            }
        }
        return prefix + String.format("%03d", next);
    }

    private void lockProject(MsaPlan plan) {
        Long projectId = plan.getProjectId();
        if (plan.getOriginDeliverableId() != null) {
            var origin = deliverableMapper.selectById(plan.getOriginDeliverableId());
            if (origin == null || (projectId != null && !projectId.equals(origin.getProjectId()))) {
                throw new BizException("MSA 计划的来源项目不存在或不一致");
            }
            projectId = origin.getProjectId();
        }
        if (projectId != null) lifecycleService.beginBusinessWrite(projectId);
    }

    private MsaPlan require(Long id) {
        MsaPlan plan = planMapper.selectById(id);
        if (plan == null) {
            throw new BizException(404, "MSA 计划不存在");
        }
        return plan;
    }
}
