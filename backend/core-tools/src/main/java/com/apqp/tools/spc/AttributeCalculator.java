package com.apqp.tools.spc;

import com.apqp.common.util.BigDecimals;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * 计数型控制图（AIAG SPC 第 2 版）。
 *
 * <ul>
 *   <li><b>P</b> 不合格品率：CL = p̄，控制限按各点样本量 n<sub>i</sub> 逐点计算
 *       p̄ ± 3√(p̄(1−p̄)/n<sub>i</sub>)；样本量不等时控制限是阶梯形的</li>
 *   <li><b>NP</b> 不合格品数：要求样本量恒定，CL = np̄，UCL/LCL = np̄ ± 3√(np̄(1−p̄))</li>
 *   <li><b>C</b> 缺陷数：样本单位恒定，CL = c̄，控制限 c̄ ± 3√c̄，LCL 取 0</li>
 *   <li><b>U</b> 单位缺陷数：CL = ū，控制限 ū ± 3√(ū/n<sub>i</sub>)</li>
 * </ul>
 *
 * <p>输入一条记录 = 一个子组：defects（不合格数或缺陷数）+ sampleSize（检验数或单位数）。
 * 计数型不做 Cp/Cpk——能力用过程平均不合格率与目标比较表达。</p>
 */
@Component
public class AttributeCalculator {

    private static final MathContext MC = new MathContext(20, RoundingMode.HALF_UP);
    private static final BigDecimal THREE = BigDecimal.valueOf(3);

    public record Sample(String label, long defects, long sampleSize) {
    }

    public record Point(int index, String label, BigDecimal value, boolean violated, String reason) {
    }

    public record ChartSeries(String title, List<Point> points,
                              BigDecimal center, BigDecimal ucl, BigDecimal lcl) {
    }

    public record Result(
            String chartType,
            int subgroupCount,
            ChartSeries chart,
            BigDecimal averageRate,
            BigDecimal targetRate,
            String verdict,
            List<String> violations,
            List<String> diagnostics
    ) {
    }

    /**
     * @param chartType P / NP / C / U
     * @param targetRate 目标不合格率（可选，如 0.005 表示 0.5%），仅 P/NP 使用
     */
    public Result compute(String chartType, List<Sample> samples, BigDecimal targetRate) {
        String type = chartType == null ? "P" : chartType.toUpperCase();
        if (!List.of("P", "NP", "C", "U").contains(type)) {
            throw new IllegalArgumentException("计数型控制图只支持 P / NP / C / U");
        }
        if (samples == null || samples.size() < 2) {
            throw new IllegalArgumentException("至少需要 2 个子组才能计算控制图");
        }
        for (Sample sample : samples) {
            if (sample.sampleSize() <= 0) {
                throw new IllegalArgumentException("子组「" + sample.label() + "」的样本量必须大于 0");
            }
            if (sample.defects() < 0 || sample.defects() > sample.sampleSize()
                    && ("P".equals(type) || "NP".equals(type))) {
                throw new IllegalArgumentException("子组「" + sample.label()
                        + "」的不合格数不能为负，且不能超过检验数");
            }
        }

        long totalDefects = samples.stream().mapToLong(Sample::defects).sum();
        long totalUnits = samples.stream().mapToLong(Sample::sampleSize).sum();

        List<Point> points = new ArrayList<>();
        List<String> violations = new ArrayList<>();
        List<String> diagnostics = new ArrayList<>();
        List<BigDecimal> uclList = new ArrayList<>();
        List<BigDecimal> lclList = new ArrayList<>();

        BigDecimal center;
        BigDecimal rate;
        switch (type) {
            case "P" -> {
                rate = divide(BigDecimal.valueOf(totalDefects), BigDecimal.valueOf(totalUnits));
                center = rate;
                BigDecimal sigmaBase = rate.multiply(BigDecimal.ONE.subtract(rate), MC);
                for (int i = 0; i < samples.size(); i++) {
                    Sample sample = samples.get(i);
                    BigDecimal value = divide(BigDecimal.valueOf(sample.defects()),
                            BigDecimal.valueOf(sample.sampleSize()));
                    BigDecimal sigma = sqrt(divide(sigmaBase, BigDecimal.valueOf(sample.sampleSize())));
                    BigDecimal ucl = center.add(THREE.multiply(sigma, MC));
                    BigDecimal lcl = center.subtract(THREE.multiply(sigma, MC)).max(BigDecimal.ZERO);
                    uclList.add(ucl);
                    lclList.add(lcl);
                    points.add(point(i, sample.label(), value, ucl, lcl, violations));
                }
            }
            case "NP" -> {
                long constantSize = samples.get(0).sampleSize();
                for (Sample sample : samples) {
                    if (sample.sampleSize() != constantSize) {
                        throw new IllegalArgumentException("NP 图要求样本量恒定，第「"
                                + sample.label() + "」组样本量为 " + sample.sampleSize());
                    }
                }
                rate = divide(BigDecimal.valueOf(totalDefects), BigDecimal.valueOf(totalUnits));
                center = rate.multiply(BigDecimal.valueOf(constantSize), MC);
                BigDecimal sigma = sqrt(center.multiply(BigDecimal.ONE.subtract(rate), MC));
                BigDecimal ucl = center.add(THREE.multiply(sigma, MC));
                BigDecimal lcl = center.subtract(THREE.multiply(sigma, MC)).max(BigDecimal.ZERO);
                for (int i = 0; i < samples.size(); i++) {
                    uclList.add(ucl);
                    lclList.add(lcl);
                    points.add(point(i, samples.get(i).label(),
                            BigDecimal.valueOf(samples.get(i).defects()), ucl, lcl, violations));
                }
            }
            case "C" -> {
                long constantSize = samples.get(0).sampleSize();
                for (Sample sample : samples) {
                    if (sample.sampleSize() != constantSize) {
                        throw new IllegalArgumentException("C 图要求样本单位恒定，第「"
                                + sample.label() + "」组样本单位为 " + sample.sampleSize());
                    }
                }
                center = divide(BigDecimal.valueOf(totalDefects), BigDecimal.valueOf(samples.size()));
                rate = divide(center, BigDecimal.valueOf(constantSize));
                BigDecimal sigma = sqrt(center);
                BigDecimal ucl = center.add(THREE.multiply(sigma, MC));
                BigDecimal lcl = center.subtract(THREE.multiply(sigma, MC)).max(BigDecimal.ZERO);
                for (int i = 0; i < samples.size(); i++) {
                    uclList.add(ucl);
                    lclList.add(lcl);
                    points.add(point(i, samples.get(i).label(),
                            BigDecimal.valueOf(samples.get(i).defects()), ucl, lcl, violations));
                }
            }
            default -> {
                rate = divide(BigDecimal.valueOf(totalDefects), BigDecimal.valueOf(totalUnits));
                center = rate;
                for (int i = 0; i < samples.size(); i++) {
                    Sample sample = samples.get(i);
                    BigDecimal value = divide(BigDecimal.valueOf(sample.defects()),
                            BigDecimal.valueOf(sample.sampleSize()));
                    BigDecimal sigma = sqrt(divide(center, BigDecimal.valueOf(sample.sampleSize())));
                    BigDecimal ucl = center.add(THREE.multiply(sigma, MC));
                    BigDecimal lcl = center.subtract(THREE.multiply(sigma, MC)).max(BigDecimal.ZERO);
                    uclList.add(ucl);
                    lclList.add(lcl);
                    points.add(point(i, sample.label(), value, ucl, lcl, violations));
                }
            }
        }

        if (samples.size() < 25) {
            diagnostics.add("子组数 " + samples.size() + " 少于 25 组，控制限的估计不确定度较大");
        }
        if (violations.isEmpty()) {
            diagnostics.add("所有点落在控制限内，过程处于统计受控状态");
        } else {
            diagnostics.add("存在 " + violations.size() + " 个超出控制限的点，先查特殊原因再谈能力");
        }

        BigDecimal target = targetRate;
        String verdict;
        if (target == null || target.signum() <= 0) {
            verdict = violations.isEmpty() ? "过程受控（未设目标不合格率，无法判定能力）"
                    : "过程失控";
        } else if (!violations.isEmpty()) {
            verdict = "过程失控";
        } else {
            verdict = rate.compareTo(target) <= 0 ? "过程受控且合格率达标" : "过程受控但合格率未达标";
        }

        BigDecimal ucl = mean(uclList);
        BigDecimal lcl = mean(lclList);
        return new Result(type, samples.size(),
                new ChartSeries(titleOf(type), points, BigDecimals.of(center),
                        BigDecimals.of(ucl), BigDecimals.of(lcl)),
                BigDecimals.of(rate), BigDecimals.of(target), verdict, violations, diagnostics);
    }

    /** 控制限随样本量逐点变化时，图上画的是平均样本量对应的限；判定仍用各点自己的限。 */
    private BigDecimal mean(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return BigDecimal.ZERO;
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), MC);
    }

    private String titleOf(String type) {
        return switch (type) {
            case "P" -> "P 图（不合格品率）";
            case "NP" -> "NP 图（不合格品数）";
            case "C" -> "C 图（缺陷数）";
            default -> "U 图（单位缺陷数）";
        };
    }

    private Point point(int index, String label, BigDecimal value, BigDecimal ucl,
                        BigDecimal lcl, List<String> violations) {
        boolean violated = value.compareTo(ucl) > 0 || value.compareTo(lcl) < 0;
        String reason = null;
        if (violated) {
            reason = value.compareTo(ucl) > 0 ? "超出 UCL（" + BigDecimals.of(ucl) + "）"
                    : "低于 LCL（" + BigDecimals.of(lcl) + "）";
            violations.add("第 " + (index + 1) + " 点「" + label + "」" + reason);
        }
        return new Point(index, label, BigDecimals.of(value), violated, reason);
    }

    private BigDecimal divide(BigDecimal dividend, BigDecimal divisor) {
        if (divisor == null || divisor.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return dividend.divide(divisor, MC);
    }

    private BigDecimal sqrt(BigDecimal value) {
        return value.signum() <= 0 ? BigDecimal.ZERO : value.sqrt(MC);
    }

    /**
     * 计数型没有 Cp/Cpk，用过程平均不合格率与目标比较表达能力。
     *
     * <p>{@code averageRate} 是<b>比率</b>（5% 存成 0.05），不是百分数。
     * 所有面向人的地方都要经这里转成百分数再拼「%」——直接 {@code averageRate + "%"}
     * 会把 5% 显示成 0.05%。</p>
     */
    public static String percentText(BigDecimal rate) {
        if (rate == null) {
            return "-";
        }
        return BigDecimals.of(rate.multiply(BigDecimal.valueOf(100))).toPlainString() + "%";
    }

    public static BigDecimal rateOf(long defects, long units) {
        if (units <= 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(defects).divide(BigDecimal.valueOf(units), MC)
                .multiply(BigDecimal.valueOf(100));
    }
}
