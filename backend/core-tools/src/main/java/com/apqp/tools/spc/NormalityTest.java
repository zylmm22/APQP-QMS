package com.apqp.tools.spc;

import org.apache.commons.math3.distribution.NormalDistribution;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 正态性检验：Anderson–Darling（参数由样本估计）。
 *
 * <p>为什么 SPC 要报这个：Cp / Cpk / Pp / Ppk 的公式都假设数据近似正态，
 * 判异规则里的 ±1σ / ±2σ 区间也是按正态算出来的。数据明显偏离正态时，
 * 这些指数只能当参考，不能拿去做接收判定。所以控制图旁边必须能一眼看到正态性结论。</p>
 *
 * <p>用途有两个：① 校验「生成模拟数据」确实生成的是正态数据；
 * ② 对真实数据给出可信度提示。</p>
 */
public final class NormalityTest {

    /** 样本少于这个数时 AD 检验不可靠，直接给「样本不足」。 */
    private static final int MIN_SAMPLE = 8;

    private NormalityTest() {
    }

    /**
     * @param statistic AD 统计量 A²（越小越接近正态）
     * @param pValue    近似 p 值
     */
    public record Result(int sampleSize, double statistic, double pValue, String verdict,
                         boolean normal) {
    }

    public static Result of(List<BigDecimal> values) {
        if (values == null || values.size() < MIN_SAMPLE) {
            return new Result(values == null ? 0 : values.size(), Double.NaN, Double.NaN,
                    "样本不足（至少 " + MIN_SAMPLE + " 个观测值）", true);
        }
        List<Double> sorted = new ArrayList<>(values.size());
        for (BigDecimal value : values) {
            sorted.add(value == null ? 0.0 : value.doubleValue());
        }
        Collections.sort(sorted);
        int n = sorted.size();
        double mean = sorted.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double variance = 0;
        for (double value : sorted) {
            variance += (value - mean) * (value - mean);
        }
        variance = n > 1 ? variance / (n - 1) : 0;
        double sd = Math.sqrt(variance);
        if (sd <= 0) {
            return new Result(n, Double.NaN, Double.NaN, "所有观测值相同，无法检验", true);
        }

        NormalDistribution normal = new NormalDistribution(mean, sd);
        double sum = 0;
        for (int i = 0; i < n; i++) {
            double lower = clampProbability(normal.cumulativeProbability(sorted.get(i)));
            double upper = clampProbability(
                    normal.cumulativeProbability(sorted.get(n - 1 - i)));
            // A² = −n − (1/n) Σ (2i−1)[ln F(x_i) + ln(1 − F(x_{n+1−i}))]
            sum += (2.0 * (i + 1) - 1) * (Math.log(lower) + Math.log(1 - upper));
        }
        double statistic = -n - sum / n;
        if (statistic < 0) {
            // 数值误差兜底：理论上 A² 恒为正
            statistic = 0;
        }
        double p = pValue(statistic);
        String verdict;
        boolean normalOk;
        if (p >= 0.05) {
            verdict = "符合正态（p=" + round(p) + "）";
            normalOk = true;
        } else if (p >= 0.01) {
            verdict = "轻度偏离正态（p=" + round(p) + "）";
            normalOk = false;
        } else {
            verdict = "明显偏离正态（p=" + round(p) + "）";
            normalOk = false;
        }
        return new Result(n, round(statistic), round(p), verdict, normalOk);
    }

    /**
     * D'Agostino &amp; Stephens 的近似 p 值（参数由样本估计的情形）。
     * 分四段，覆盖到 A² &gt; 10 的极端情况。
     */
    private static double pValue(double a2) {
        double p;
        // D'Agostino & Stephens 的四段式近似，二次项（不是四次）——
        // 写成 A⁴ 会算出一堆 0，正常数据被误判成「明显偏离正态」。
        double square = a2 * a2;
        if (a2 < 0.2) {
            p = 1 - Math.exp(-13.436 + 101.14 * a2 - 223.73 * square);
        } else if (a2 < 0.34) {
            p = 1 - Math.exp(-8.318 + 42.796 * a2 - 59.938 * square);
        } else if (a2 < 0.6) {
            p = Math.exp(0.9177 - 4.279 * a2 - 1.38 * square);
        } else if (a2 < 10) {
            p = Math.exp(1.2937 - 5.709 * a2 + 0.0186 * square);
        } else {
            p = 0;
        }
        return Math.max(0, Math.min(1, p));
    }

    /** 累积概率夹在 (0,1) 开区间内，避免 ln(0) */
    private static double clampProbability(double value) {
        return Math.max(1e-300, Math.min(1 - 1e-16, value));
    }

    private static double round(double value) {
        return Math.round(value * 1_000_000d) / 1_000_000d;
    }
}
