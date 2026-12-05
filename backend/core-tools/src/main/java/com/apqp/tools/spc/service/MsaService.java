package com.apqp.tools.spc.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.project.service.ProjectLifecycleService;
import com.apqp.tools.apqp.sync.DeliverableSyncService;
import com.apqp.tools.msa.GrrAnovaCalculator;
import com.apqp.tools.msa.GrrCalculator;
import com.apqp.tools.msa.entity.MsaPlan;
import com.apqp.tools.msa.service.MsaPlanService;
import com.apqp.tools.spc.entity.MsaStudy;
import com.apqp.tools.spc.mapper.MsaStudyMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class MsaService {

    private final MsaStudyMapper studyMapper;
    private final GrrCalculator calculator;
    private final GrrAnovaCalculator anovaCalculator;
    private final ObjectMapper objectMapper;
    private final MsaPlanService msaPlanService;
    private final DeliverableSyncService deliverableSyncService;
    private final ProjectLifecycleService projectLifecycleService;
    private final ProjectAccessService projectAccessService;

    public List<MsaStudy> studies(Long projectId) {
        projectAccessService.requireMember(projectId);
        return studyMapper.selectList(Wrappers.<MsaStudy>lambdaQuery()
                .eq(MsaStudy::getProjectId, projectId)
                .orderByDesc(MsaStudy::getStudiedAt));
    }

    public MsaStudy study(Long id) {
        MsaStudy study = studyMapper.selectById(id);
        if (study == null) {
            throw new BizException(404, "MSA 研究不存在");
        }
        projectAccessService.requireMember(study.getProjectId());
        return study;
    }

    /**
     * 执行 GR&amp;R 研究并落库。
     *
     * @param data data[operator][trial][part]
     */
    @Transactional
    public MsaStudy runGrr(Long projectId, String code, String gaugeName, String gaugeCode,
                           String charName, BigDecimal tolerance, Long gaugeId, String method,
                           List<List<List<BigDecimal>>> data, String operator) {
        if (data == null || data.isEmpty()) {
            throw new BizException("测量数据为空");
        }
        projectLifecycleService.beginBusinessWrite(projectId);
        Long existing = studyMapper.selectCount(Wrappers.<MsaStudy>lambdaQuery()
                .eq(MsaStudy::getProjectId, projectId)
                .eq(MsaStudy::getCode, code));
        if (existing != null && existing > 0) {
            throw new BizException("研究编号已存在：" + code);
        }
        int operators = data.size();
        int trials = data.get(0).size();
        int parts = data.get(0).get(0).size();

        GrrCalculator.Input input = new GrrCalculator.Input(parts, operators, trials, tolerance, data);
        GrrCalculator.Result result;
        String anovaJson = null;
        String useMethod = "ANOVA".equalsIgnoreCase(method) ? "ANOVA" : "XR";
        try {
            if ("ANOVA".equals(useMethod)) {
                // ANOVA 法的主结果沿用同一结果结构：EV/AV/GRR/PV/TV 与判定规则一致
                GrrAnovaCalculator.Result anova = anovaCalculator.compute(input);
                result = new GrrCalculator.Result(anova.ev(), anova.av(), anova.grr(), anova.pv(), anova.tv(),
                        anova.pctEv(), anova.pctAv(), anova.pctGrr(), anova.pctTol(), anova.pctOverall(),
                        anova.ndc(), anova.judgment(), anova.reason(), anova.warnings());
                anovaJson = toJson(anova);
            } else {
                result = calculator.compute(input);
            }
        } catch (IllegalArgumentException exception) {
            throw new BizException(exception.getMessage());
        }

        MsaStudy study = new MsaStudy();
        study.setProjectId(projectId);
        study.setCode(code);
        study.setGaugeName(gaugeName);
        study.setGaugeCode(gaugeCode);
        study.setCharName(charName);
        study.setStudyType("GRR");
        study.setGaugeId(gaugeId);
        study.setGrrMethod(useMethod);
        study.setAnovaJson(anovaJson);
        study.setParts(parts);
        study.setOperators(operators);
        study.setTrials(trials);
        study.setTolerance(tolerance);
        study.setDataJson(toJson(data));
        study.setEvValue(result.ev());
        study.setAvValue(result.av());
        study.setGrrValue(result.grr());
        study.setPvValue(result.pv());
        study.setTvValue(result.tv());
        study.setPctEv(result.pctEv());
        study.setPctAv(result.pctAv());
        study.setPctGrr(result.pctGrr());
        study.setPctTol(result.pctTol());
        study.setPctOverall(result.pctOverall());
        study.setNdc(result.ndc());
        study.setJudgment(result.judgment());
        study.setJudgmentReason(result.reason()
                + (result.warnings().isEmpty() ? "" : "；" + String.join("；", result.warnings())));
        study.setStudiedBy(operator);
        study.setStudiedAt(LocalDateTime.now());
        studyMapper.insert(study);
        // 项目研究完成后回写公司级 MSA 计划（认领台账下发的同一量具 + 特性）
        MsaPlan plan = msaPlanService.completeFromStudy(study, operator);
        // 若该计划来自 P3-09，再把状态回填到交付物
        deliverableSyncService.writeBackMsaStatus(plan, "已完成");
        return study;
    }

    @Transactional
    public void delete(Long id) {
        MsaStudy study = study(id);
        projectLifecycleService.beginBusinessWrite(study.getProjectId());
        study(id);
        MsaPlan plan = msaPlanService.reopenByStudy(id);
        studyMapper.deleteById(id);
        deliverableSyncService.writeBackMsaStatus(plan, "未开始");
    }

    /** 只算不落库，供前端预览。 */
    public GrrCalculator.Result runPreview(List<List<List<BigDecimal>>> data, BigDecimal tolerance) {
        if (data == null || data.isEmpty()) {
            throw new BizException("测量数据为空");
        }
        int operators = data.size();
        int trials = data.get(0).size();
        int parts = data.get(0).get(0).size();
        try {
            return calculator.compute(new GrrCalculator.Input(parts, operators, trials, tolerance, data));
        } catch (IllegalArgumentException exception) {
            throw new BizException(exception.getMessage());
        }
    }

    /** ANOVA 法预览：不落库，返回完整方差分析表。 */
    public GrrAnovaCalculator.Result previewAnova(List<List<List<BigDecimal>>> data, BigDecimal tolerance) {
        if (data == null || data.isEmpty()) {
            throw new BizException("测量数据为空");
        }
        int operators = data.size();
        int trials = data.get(0).size();
        int parts = data.get(0).get(0).size();
        try {
            return anovaCalculator.compute(new GrrCalculator.Input(parts, operators, trials, tolerance, data));
        } catch (IllegalArgumentException exception) {
            throw new BizException(exception.getMessage());
        }
    }

    /** 重新计算（数据未变时的回归校验）。ANOVA 研究必须仍按 ANOVA 重算。 */
    public GrrCalculator.Result recompute(Long id) {
        MsaStudy study = study(id);
        List<List<List<BigDecimal>>> data = fromJson(study.getDataJson());
        GrrCalculator.Input input = new GrrCalculator.Input(
                study.getParts(), study.getOperators(), study.getTrials(),
                study.getTolerance(), data);
        if ("ANOVA".equalsIgnoreCase(study.getGrrMethod())) {
            GrrAnovaCalculator.Result anova = anovaCalculator.compute(input);
            return new GrrCalculator.Result(anova.ev(), anova.av(), anova.grr(), anova.pv(), anova.tv(),
                    anova.pctEv(), anova.pctAv(), anova.pctGrr(), anova.pctTol(), anova.pctOverall(),
                    anova.ndc(), anova.judgment(), anova.reason(), anova.warnings());
        }
        return calculator.compute(input);
    }

    /**
     * 按「零件基准值 + 公差 + 目标 %GRR」生成演示数据。
     *
     * <p>判定取 %GRR 与 %公差 的较大值（pctOverall），而两者都约等于 6σ_grr / 公差，
     * 所以直接把测量变差定到目标的 0.75 倍：σ_grr = 0.75 × T% × 公差 / 6，
     * 剩下的变差归零件（σ_total = 公差 / 6）。留 25% 余量是因为 AV 的估计式会放大一点，
     * 满打满算填到目标值，抽样后很容易顶到目标之上变成「条件接受」。
     * 正态抽样后按 tol/1000 取整。</p>
     *
     * @param targetPctGrr 目标 %GRR（10 表示 10%）
     */
    public List<List<List<BigDecimal>>> demoBySpec(double partBase, double tolerance,
                                                   double targetPctGrr, int parts, int operators,
                                                   int trials, long seed) {
        if (tolerance <= 0) {
            throw new BizException("公差必须大于 0 才能按目标 %GRR 生成数据");
        }
        if (targetPctGrr <= 0 || targetPctGrr >= 100) {
            throw new BizException("%GRR 目标需在 0–100 之间");
        }
        double target = Math.min(30.0, targetPctGrr);
        // 公差带对应的总变差是 tol/6；测量系统占目标的 0.75，其余是零件间变差
        double sigmaTotal = tolerance / 6.0;
        double sigmaGrr = 0.75 * target / 100.0 * sigmaTotal;
        // 重复性占 70%、再现性占 30%（方差相加）
        double sigmaRepeat = Math.sqrt(0.7) * sigmaGrr;
        double sigmaRepro = Math.sqrt(0.3) * sigmaGrr;
        double sigmaPart = Math.sqrt(Math.max(1e-12, sigmaTotal * sigmaTotal - sigmaGrr * sigmaGrr));

        java.util.Random random = new java.util.Random(seed);
        double[] partOffsets = new double[parts];
        for (int part = 0; part < parts; part++) {
            partOffsets[part] = random.nextGaussian() * sigmaPart;
        }
        double[] operatorBias = new double[operators];
        for (int operator = 0; operator < operators; operator++) {
            operatorBias[operator] = random.nextGaussian() * sigmaRepro;
        }
        BigDecimal step = BigDecimal.valueOf(tolerance / 1000.0);

        List<List<List<BigDecimal>>> data = new ArrayList<>();
        for (int operator = 0; operator < operators; operator++) {
            List<List<BigDecimal>> operatorTrials = new ArrayList<>();
            for (int trial = 0; trial < trials; trial++) {
                List<BigDecimal> values = new ArrayList<>();
                for (int part = 0; part < parts; part++) {
                    double value = partBase + partOffsets[part] + operatorBias[operator]
                            + random.nextGaussian() * sigmaRepeat;
                    BigDecimal raw = BigDecimal.valueOf(value);
                    BigDecimal snapped = raw.divide(step, 0, java.math.RoundingMode.HALF_UP)
                            .multiply(step)
                            .setScale(4, java.math.RoundingMode.HALF_UP);
                    values.add(snapped);
                }
                operatorTrials.add(values);
            }
            data.add(operatorTrials);
        }
        return data;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new BizException("测量数据序列化失败");
        }
    }

    private List<List<List<BigDecimal>>> fromJson(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception exception) {
            throw new BizException("测量数据解析失败");
        }
    }

    /**
     * 生成一套 10 件 × 3 人 × 3 次的演示数据（可重复，便于回归）。
     *
     * @param partBase   零件基准值
     * @param partSd     零件间标准差
     * @param measSd     测量误差标准差
     */
    public List<List<List<BigDecimal>>> demoData(double partBase, double partSd, double measSd, long seed) {
        java.util.Random random = new java.util.Random(seed);
        double[] partOffsets = new double[10];
        for (int part = 0; part < 10; part++) {
            partOffsets[part] = random.nextGaussian() * partSd;
        }
        double[] operatorBias = {0.0, random.nextGaussian() * measSd * 0.4,
                random.nextGaussian() * measSd * 0.4};
        List<List<List<BigDecimal>>> data = new ArrayList<>();
        for (int operator = 0; operator < 3; operator++) {
            List<List<BigDecimal>> trials = new ArrayList<>();
            for (int trial = 0; trial < 3; trial++) {
                List<BigDecimal> parts = new ArrayList<>();
                for (int part = 0; part < 10; part++) {
                    double value = partBase + partOffsets[part] + operatorBias[operator]
                            + random.nextGaussian() * measSd;
                    parts.add(BigDecimal.valueOf(value).setScale(4, java.math.RoundingMode.HALF_UP));
                }
                trials.add(parts);
            }
            data.add(trials);
        }
        return data;
    }
}
