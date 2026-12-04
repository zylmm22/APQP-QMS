package com.apqp.tools.spc;

import com.apqp.common.util.BigDecimals;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * SPC 计算引擎（全部 BigDecimal，保留 4 位小数）。
 *
 * <p>实现 X̄-R 与 X̄-S 两种控制图，输出：</p>
 * <ul>
 *   <li>控制限 UCL / CL / LCL（主机与子图）</li>
 *   <li>组内 σ（R̄/d2 或 S̄/c4）与总体 σ</li>
 *   <li>Cp / Cpk（组内 σ）与 Pp / Ppk（总体 σ）</li>
 *   <li>西屋判异结果</li>
 * </ul>
 */
@Component
public class SpcCalculator {

    private static final MathContext MC = new MathContext(20, RoundingMode.HALF_UP);

    public record Subgroup(String label, List<BigDecimal> values) {
    }

    public record Point(int index, String label, BigDecimal value, boolean violated, String reason) {
    }

    public record ChartSeries(
            String title,
            List<String> labels,
            List<Point> points,
            BigDecimal center,
            BigDecimal ucl,
            BigDecimal lcl
    ) {
    }

    public record Result(
            String chartType,
            int subgroupSize,
            int subgroupCount,
            ChartSeries xbarChart,
            ChartSeries secondaryChart,
            BigDecimal sigmaWithin,
            BigDecimal sigmaOverall,
            BigDecimal cp,
            BigDecimal cpk,
            BigDecimal pp,
            BigDecimal ppk,
            BigDecimal cpkTarget,
            String capabilityVerdict,
            List<WecoRules.Violation> violations,
            /** 副图（R / S / MR）的判异：副图只判超限，与主图分开统计 */
            List<WecoRules.Violation> secondaryViolations,
            List<String> diagnostics,
            /** 图表与数值统一显示到几位小数（由设备分辨率推导或人工指定） */
            int decimals,
            /** 正态性检验：Cpk / 判异规则的前提是否成立 */
            NormalityTest.Result normality
    ) {
    }

    public Result compute(String chartType, List<Subgroup> subgroups, BigDecimal lsl,
                          BigDecimal usl, BigDecimal cpkTarget) {
        return compute(chartType, subgroups, lsl, usl, cpkTarget, null, WecoRules.ALL_RULES);
    }

    public Result compute(String chartType, List<Subgroup> subgroups, BigDecimal lsl,
                          BigDecimal usl, BigDecimal cpkTarget, Integer decimalsOverride) {
        return compute(chartType, subgroups, lsl, usl, cpkTarget, decimalsOverride, WecoRules.ALL_RULES);
    }

    /**
     * @param enabledRules 启用的判异规则（1–8）；为 null 或空时八条全开
     */
    public Result compute(String chartType, List<Subgroup> subgroups, BigDecimal lsl,
                          BigDecimal usl, BigDecimal cpkTarget, Integer decimalsOverride,
                          java.util.Set<Integer> enabledRules) {
        if (subgroups == null || subgroups.size() < 2) {
            throw new IllegalArgumentException("至少需要 2 个子组才能计算控制图");
        }
        int decimals = resolveDecimals(subgroups, decimalsOverride);
        boolean useMr = "X-MR".equalsIgnoreCase(chartType);
        if (useMr) {
            return computeIndividuals(subgroups, lsl, usl, cpkTarget, decimals, enabledRules);
        }
        int n = subgroups.get(0).values().size();
        if (n < 2 || n > 10) {
            throw new IllegalArgumentException("子组容量需在 2-10 之间（当前 " + n + "）");
        }
        for (Subgroup subgroup : subgroups) {
            if (subgroup.values().size() != n) {
                throw new IllegalArgumentException("所有子组的观测值个数必须一致（期望 " + n + "）");
            }
        }

        boolean useS = "XBAR-S".equalsIgnoreCase(chartType);
        List<BigDecimal> means = new ArrayList<>();
        List<BigDecimal> secondary = new ArrayList<>();
        for (Subgroup subgroup : subgroups) {
            means.add(mean(subgroup.values()));
            secondary.add(useS ? sampleStdDev(subgroup.values()) : range(subgroup.values()));
        }

        BigDecimal xbBar = mean(means);
        BigDecimal secondaryBar = mean(secondary);
        BigDecimal sigmaWithin = useS
                ? divide(secondaryBar, ControlChartConstants.c4(n))
                : divide(secondaryBar, ControlChartConstants.d2(n));

        List<BigDecimal> all = new ArrayList<>();
        subgroups.forEach(subgroup -> all.addAll(subgroup.values()));
        BigDecimal sigmaOverall = sampleStdDev(all);

        BigDecimal uclX = xbBar.add(useS
                ? ControlChartConstants.a3(n).multiply(secondaryBar)
                : ControlChartConstants.a2(n).multiply(secondaryBar));
        BigDecimal lclX = xbBar.subtract(useS
                ? ControlChartConstants.a3(n).multiply(secondaryBar)
                : ControlChartConstants.a2(n).multiply(secondaryBar));

        BigDecimal uclSecondary = useS
                ? ControlChartConstants.b4(n).multiply(secondaryBar)
                : ControlChartConstants.d4(n).multiply(secondaryBar);
        BigDecimal lclSecondary = useS
                ? ControlChartConstants.b3(n).multiply(secondaryBar)
                : ControlChartConstants.d3(n).multiply(secondaryBar);

        BigDecimal sigmaX = divide(sigmaWithin, sqrt(BigDecimal.valueOf(n)));
        List<WecoRules.Violation> violations = new ArrayList<>(
                WecoRules.check(means, xbBar, sigmaX, "子组均值", enabledRules));
        // 副图只判超限：R / S 的分布右偏，八条规则里的 ±σ 分区与连续点规则不适用。
        // 注意 S 图自身的 σ 是 σ·√(1−c4²)，不是个体 σ —— 之前误传个体 σ，
        // ±1σ 带被放大近三倍，连续 15 点几乎必然「落在带内」，规则 7 每次刷屏。
        List<WecoRules.Violation> secondaryViolations = new ArrayList<>(
                WecoRules.checkLimits(secondary, uclSecondary, lclSecondary, useS ? "S" : "R"));

        List<Point> xbarPoints = new ArrayList<>();
        for (int i = 0; i < means.size(); i++) {
            long index = i;
            // 一段连续点整段标红（startIndex..index），不只标最后一个点
            WecoRules.Violation violation = violations.stream()
                    .filter(item -> index >= item.startIndex() && index <= item.index())
                    .findFirst().orElse(null);
            xbarPoints.add(new Point(i, subgroups.get(i).label(),
                    BigDecimals.of(means.get(i)),
                    violation != null,
                    violation == null ? null : violation.type()));
        }

        List<Point> secondaryPoints = new ArrayList<>();
        for (int i = 0; i < secondary.size(); i++) {
            BigDecimal value = secondary.get(i);
            boolean violated = (uclSecondary.signum() > 0 && value.compareTo(uclSecondary) >= 0)
                    || (lclSecondary.signum() > 0 && value.compareTo(lclSecondary) <= 0);
            secondaryPoints.add(new Point(i, subgroups.get(i).label(),
                    BigDecimals.of(value), violated,
                    violated ? (useS ? "S 点超出控制限" : "R 点超出控制限") : null));
        }

        BigDecimal cp = (lsl != null && usl != null && sigmaWithin.signum() > 0)
                ? divide(usl.subtract(lsl), sigmaWithin.multiply(BigDecimal.valueOf(6)))
                : null;
        BigDecimal cpk = capabilityIndex(xbBar, lsl, usl, sigmaWithin);
        BigDecimal pp = (lsl != null && usl != null && sigmaOverall.signum() > 0)
                ? divide(usl.subtract(lsl), sigmaOverall.multiply(BigDecimal.valueOf(6)))
                : null;
        BigDecimal ppk = capabilityIndex(xbBar, lsl, usl, sigmaOverall);

        BigDecimal target = cpkTarget == null ? new BigDecimal("1.33") : cpkTarget;
        List<String> diagnostics = new ArrayList<>();
        if (cpk != null && cpk.compareTo(target) < 0) {
            diagnostics.add("Cpk=" + cpk + " 低于目标 " + target + "，过程能力不足");
        }
        if (lsl != null && usl != null && xbBar.compareTo(lsl) > 0 && xbBar.compareTo(usl) < 0) {
            BigDecimal center = lsl.add(usl).divide(BigDecimal.valueOf(2), 6, RoundingMode.HALF_UP);
            BigDecimal tolerance = usl.subtract(lsl);
            if (xbBar.subtract(center).abs().compareTo(
                    tolerance.multiply(new BigDecimal("0.25"))) > 0) {
                diagnostics.add("过程均值偏离规格中心超过公差带的 25%，应关注中心调整");
            }
        }
        if (!violations.isEmpty()) {
            diagnostics.add("均值图存在 " + violations.size() + " 处判异，过程不稳定，能力指数仅供参考");
        }
        if (!secondaryViolations.isEmpty()) {
            diagnostics.add((useS ? "S" : "R") + " 图存在 " + secondaryViolations.size()
                    + " 处超限，过程变差不受控");
        }
        // Cp/Cpk 与 ±1σ/±2σ 判异区间都以正态为前提，偏离时必须明说
        NormalityTest.Result normality = NormalityTest.of(all);
        if (!normality.normal() && normality.sampleSize() >= 8) {
            diagnostics.add("过程数据" + normality.verdict()
                    + "，Cpk / Ppk 与判异区间按正态推导，结论仅供参考");
        }

        String verdict = cpk == null ? "无法判定（缺少规格限或零变差）"
                : cpk.compareTo(target) >= 0 ? "能力达标"
                : cpk.compareTo(new BigDecimal("1.00")) >= 0 ? "能力不足（勉强可用）"
                : "能力严重不足";

        return new Result(
                useS ? "Xbar-S" : "Xbar-R",
                n,
                subgroups.size(),
                new ChartSeries(useS ? "X̄ 图" : "X̄ 图", labels(subgroups), xbarPoints,
                        BigDecimals.of(xbBar), BigDecimals.of(uclX), BigDecimals.of(lclX)),
                new ChartSeries(useS ? "S 图" : "R 图", labels(subgroups), secondaryPoints,
                        BigDecimals.of(secondaryBar), BigDecimals.of(uclSecondary),
                        BigDecimals.of(lclSecondary)),
                BigDecimals.of(sigmaWithin),
                BigDecimals.of(sigmaOverall),
                BigDecimals.of(cp), BigDecimals.of(cpk),
                BigDecimals.of(pp), BigDecimals.of(ppk),
                BigDecimals.of(target),
                verdict,
                violations,
                secondaryViolations,
                diagnostics,
                decimals,
                normality);
    }

    /**
     * 显示位数：人工指定优先；否则按数据本身的最大小数位，夹在 0–6 之间。
     * 设备分辨率由调用方（SpcService）换算成位数后作为 override 传进来。
     */
    private int resolveDecimals(List<Subgroup> subgroups, Integer override) {
        if (override != null) {
            return Math.max(0, Math.min(6, override));
        }
        int decimals = 0;
        for (Subgroup subgroup : subgroups) {
            for (BigDecimal value : subgroup.values()) {
                if (value != null) {
                    decimals = Math.max(decimals, Math.max(0, value.stripTrailingZeros().scale()));
                }
            }
        }
        return Math.min(6, decimals);
    }

    /**
     * 单值-移动极差图（X-MR）。
     *
     * <p>每个子组取第一个观测值作为单值（子组容量为 1 时即为批检值）。
     * 控制限按 AIAG：X 图 CL = X̄，UCL/LCL = X̄ ± 2.66·MR̄；MR 图 CL = MR̄，
     * UCL = 3.267·MR̄，LCL = 0。σ̂ = MR̄ / d2(2) = MR̄ / 1.128。</p>
     */
    private Result computeIndividuals(List<Subgroup> subgroups, BigDecimal lsl, BigDecimal usl,
                                      BigDecimal cpkTarget, int decimals,
                                      java.util.Set<Integer> enabledRules) {
        List<BigDecimal> values = new ArrayList<>();
        for (Subgroup subgroup : subgroups) {
            if (subgroup.values().isEmpty()) {
                throw new IllegalArgumentException("X-MR 图要求每个子组至少有一个观测值");
            }
            values.add(subgroup.values().get(0));
        }
        int n = values.size();
        if (n < 2) {
            throw new IllegalArgumentException("X-MR 图至少需要 2 个数据点");
        }

        BigDecimal meanValue = mean(values);
        List<BigDecimal> movingRanges = new ArrayList<>();
        for (int i = 1; i < n; i++) {
            movingRanges.add(values.get(i).subtract(values.get(i - 1)).abs());
        }
        BigDecimal mrBar = mean(movingRanges);
        BigDecimal sigmaWithin = divide(mrBar, ControlChartConstants.d2(2));
        BigDecimal sigmaOverall = sampleStdDev(values);

        BigDecimal uclX = meanValue.add(new BigDecimal("2.66").multiply(mrBar));
        BigDecimal lclX = meanValue.subtract(new BigDecimal("2.66").multiply(mrBar));
        BigDecimal uclMr = new BigDecimal("3.267").multiply(mrBar);

        List<WecoRules.Violation> violations = new ArrayList<>(
                WecoRules.check(values, meanValue, sigmaWithin, "单值", enabledRules));
        // MR 图的下标要和点位对齐：第 i 个移动极差画在点位 i+1 上（点位 0 是空占位，
        // 因为第一个单值没有「前一个值」）。
        // checkLimits 拿到的数组下标是 0..n-2，直接用它会让判异指向错开一格的点。
        List<WecoRules.Violation> secondaryViolations = new ArrayList<>();
        for (WecoRules.Violation violation :
                WecoRules.checkLimits(movingRanges, uclMr, null, "MR")) {
            secondaryViolations.add(new WecoRules.Violation(
                    violation.index() + 1, violation.startIndex() + 1,
                    violation.type(), violation.value()));
        }

        List<Point> xPoints = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            long index = i;
            WecoRules.Violation violation = violations.stream()
                    .filter(item -> index >= item.startIndex() && index <= item.index())
                    .findFirst().orElse(null);
            xPoints.add(new Point(i, subgroups.get(i).label(), BigDecimals.of(values.get(i)),
                    violation != null, violation == null ? null : violation.type()));
        }
        List<Point> mrPoints = new ArrayList<>();
        mrPoints.add(new Point(0, subgroups.get(0).label(), null, false, null));
        for (int i = 0; i < movingRanges.size(); i++) {
            BigDecimal value = movingRanges.get(i);
            boolean violated = value.compareTo(uclMr) >= 0;
            mrPoints.add(new Point(i + 1, subgroups.get(i + 1).label(), BigDecimals.of(value),
                    violated, violated ? "MR：达到/超出 UCL" : null));
        }

        BigDecimal cp = (lsl != null && usl != null && sigmaWithin.signum() > 0)
                ? divide(usl.subtract(lsl), sigmaWithin.multiply(BigDecimal.valueOf(6))) : null;
        BigDecimal cpk = capabilityIndex(meanValue, lsl, usl, sigmaWithin);
        BigDecimal pp = (lsl != null && usl != null && sigmaOverall.signum() > 0)
                ? divide(usl.subtract(lsl), sigmaOverall.multiply(BigDecimal.valueOf(6))) : null;
        BigDecimal ppk = capabilityIndex(meanValue, lsl, usl, sigmaOverall);

        BigDecimal target = cpkTarget == null ? new BigDecimal("1.33") : cpkTarget;
        List<String> diagnostics = new ArrayList<>();
        if (cpk != null && cpk.compareTo(target) < 0) {
            diagnostics.add("Cpk=" + cpk + " 低于目标 " + target + "，过程能力不足");
        }
        if (!violations.isEmpty()) {
            diagnostics.add("单值图存在 " + violations.size() + " 处判异，过程不稳定，能力指数仅供参考");
        }
        if (!secondaryViolations.isEmpty()) {
            diagnostics.add("MR 图存在 " + secondaryViolations.size() + " 处超限，过程变差不受控");
        }
        NormalityTest.Result normality = NormalityTest.of(values);
        if (!normality.normal() && normality.sampleSize() >= 8) {
            diagnostics.add("过程数据" + normality.verdict()
                    + "，Cpk / Ppk 与判异区间按正态推导，结论仅供参考");
        }
        String verdict = cpk == null ? "无法判定（缺少规格限或零变差）"
                : cpk.compareTo(target) >= 0 ? "能力达标"
                : cpk.compareTo(new BigDecimal("1.00")) >= 0 ? "能力不足（勉强可用）"
                : "能力严重不足";

        return new Result("X-MR", 1, n,
                new ChartSeries("单值 X 图", labels(subgroups), xPoints,
                        BigDecimals.of(meanValue), BigDecimals.of(uclX), BigDecimals.of(lclX)),
                new ChartSeries("移动极差 MR 图", labels(subgroups), mrPoints,
                        BigDecimals.of(mrBar), BigDecimals.of(uclMr), BigDecimal.ZERO),
                BigDecimals.of(sigmaWithin), BigDecimals.of(sigmaOverall),
                BigDecimals.of(cp), BigDecimals.of(cpk), BigDecimals.of(pp), BigDecimals.of(ppk),
                BigDecimals.of(target), verdict, violations, secondaryViolations,
                diagnostics, decimals, normality);
    }

    private BigDecimal capabilityIndex(BigDecimal mean, BigDecimal lsl, BigDecimal usl,
                                       BigDecimal sigma) {
        if ((lsl == null && usl == null) || sigma == null || sigma.signum() == 0) {
            return null;
        }
        BigDecimal upper = usl == null ? null
                : divide(usl.subtract(mean), sigma.multiply(BigDecimal.valueOf(3)));
        BigDecimal lower = lsl == null ? null
                : divide(mean.subtract(lsl), sigma.multiply(BigDecimal.valueOf(3)));
        if (upper == null) {
            return lower;
        }
        if (lower == null) {
            return upper;
        }
        return upper.min(lower);
    }

    private List<String> labels(List<Subgroup> subgroups) {
        return subgroups.stream().map(Subgroup::label).toList();
    }

    private BigDecimal range(List<BigDecimal> values) {
        BigDecimal max = values.stream().max(BigDecimal::compareTo).orElseThrow();
        BigDecimal min = values.stream().min(BigDecimal::compareTo).orElseThrow();
        return max.subtract(min);
    }

    /** 样本标准差（n-1），全程 BigDecimal。 */
    /** 内部均值：保留 20 位精度，不提前取整（提前取整会让 Cpk 偏移千分之几）。 */
    private BigDecimal mean(List<BigDecimal> values) {
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), MC);
    }

    /** 内部除法：保留 20 位精度。 */
    private BigDecimal divide(BigDecimal dividend, BigDecimal divisor) {
        if (divisor == null || divisor.signum() == 0) {
            return null;
        }
        return dividend.divide(divisor, MC);
    }

    private BigDecimal sqrt(BigDecimal value) {
        return value.signum() <= 0 ? BigDecimal.ZERO : value.sqrt(MC);
    }

    private BigDecimal sampleStdDev(List<BigDecimal> values) {
        BigDecimal mean = mean(values);
        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal value : values) {
            sum = sum.add(value.subtract(mean).pow(2));
        }
        BigDecimal variance = sum.divide(BigDecimal.valueOf(values.size() - 1L), MC);
        return variance.signum() <= 0 ? BigDecimal.ZERO : variance.sqrt(MC);
    }
}
