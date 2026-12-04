package com.apqp.tools.msa;

import com.apqp.common.util.BigDecimals;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * 计量型量具的重复性和再现性研究（GR&amp;R），均值-极差法。
 *
 * <p>按 AIAG MSA 第 4 版口径：</p>
 * <ul>
 *   <li>EV = R̄ / d2*（K1 倒数，试次 2/3 次对应 1.128 / 1.693）</li>
 *   <li>AV = √((X̄diff / d2o)² − EV²/(零件数×试次))</li>
 *   <li>PV = Rp / d2p（零件数对应的 K3 倒数）</li>
 *   <li>GRR = √(EV² + AV²)，TV = √(GRR² + PV²)</li>
 *   <li>ndc = 1.41 × PV / GRR，向下取整</li>
 * </ul>
 *
 * <p>全部使用 BigDecimal（10 位中间精度，结果 4 位小数）。</p>
 */
@Component
public class GrrCalculator {

    private static final MathContext MC = new MathContext(20, RoundingMode.HALF_UP);

    /** 试次数对应的 K1 倒数（d2*）。 */
    private static final BigDecimal[] D2_TRIALS = {
            null, null,
            new BigDecimal("1.128"), new BigDecimal("1.693"),
            new BigDecimal("2.059"), new BigDecimal("2.481")
    };

    /** 评价人数对应的 d2。 */
    private static final BigDecimal[] D2_OPERATORS = {
            null, null,
            new BigDecimal("1.41"), new BigDecimal("1.91"),
            new BigDecimal("2.24"), new BigDecimal("2.48")
    };

    /** 零件数对应的 K3 倒数。 */
    private static final BigDecimal[] D2_PARTS = {
            null, null,
            new BigDecimal("1.414"), new BigDecimal("1.912"), new BigDecimal("2.239"),
            new BigDecimal("2.481"), new BigDecimal("2.672"), new BigDecimal("2.830"),
            new BigDecimal("2.963"), new BigDecimal("3.078"), new BigDecimal("3.179")
    };

    public record Input(int parts, int operators, int trials, BigDecimal tolerance,
                        List<List<List<BigDecimal>>> data) {
    }

    public record Result(
            BigDecimal ev,
            BigDecimal av,
            BigDecimal grr,
            BigDecimal pv,
            BigDecimal tv,
            BigDecimal pctEv,
            BigDecimal pctAv,
            BigDecimal pctGrr,
            BigDecimal pctTol,
            BigDecimal pctOverall,
            int ndc,
            String judgment,
            String reason,
            List<String> warnings
    ) {
    }

    /**
     * @param input data[operator][trial][part]
     */
    public Result compute(Input input) {
        int parts = input.parts();
        int operators = input.operators();
        int trials = input.trials();
        validate(input);

        // 重复性 EV：同一评价人对同一零件多次测量极差的平均
        List<BigDecimal> ranges = new ArrayList<>();
        for (int operator = 0; operator < operators; operator++) {
            for (int part = 0; part < parts; part++) {
                List<BigDecimal> values = new ArrayList<>();
                for (int trial = 0; trial < trials; trial++) {
                    values.add(input.data().get(operator).get(trial).get(part));
                }
                ranges.add(max(values).subtract(min(values)));
            }
        }
        BigDecimal rBar = mean(ranges);
        BigDecimal ev = divide(rBar, d2Trials(trials));

        // 再现性 AV：评价人均值之间的极差
        List<BigDecimal> operatorMeans = new ArrayList<>();
        for (int operator = 0; operator < operators; operator++) {
            List<BigDecimal> partMeans = new ArrayList<>();
            for (int part = 0; part < parts; part++) {
                List<BigDecimal> values = new ArrayList<>();
                for (int trial = 0; trial < trials; trial++) {
                    values.add(input.data().get(operator).get(trial).get(part));
                }
                partMeans.add(mean(values));
            }
            operatorMeans.add(mean(partMeans));
        }
        BigDecimal r0 = max(operatorMeans).subtract(min(operatorMeans));
        BigDecimal avSquared = divide(r0, d2Operators(operators)).pow(2)
                .subtract(ev.pow(2).divide(BigDecimal.valueOf((long) parts * trials), MC));
        BigDecimal av = avSquared.signum() <= 0 ? BigDecimal.ZERO : avSquared.sqrt(MC);

        // 零件变差 PV
        List<BigDecimal> partMeans = new ArrayList<>();
        for (int part = 0; part < parts; part++) {
            List<BigDecimal> values = new ArrayList<>();
            for (int operator = 0; operator < operators; operator++) {
                for (int trial = 0; trial < trials; trial++) {
                    values.add(input.data().get(operator).get(trial).get(part));
                }
            }
            partMeans.add(mean(values));
        }
        BigDecimal rp = max(partMeans).subtract(min(partMeans));
        BigDecimal pv = divide(rp, d2Parts(parts));

        BigDecimal grr = ev.pow(2).add(av.pow(2)).sqrt(MC);
        BigDecimal tv = grr.pow(2).add(pv.pow(2)).sqrt(MC);

        BigDecimal pctGrr = tv.signum() > 0 ? divide(grr, tv).multiply(BigDecimal.valueOf(100)) : BigDecimal.ZERO;
        BigDecimal pctEv = tv.signum() > 0 ? divide(ev, tv).multiply(BigDecimal.valueOf(100)) : BigDecimal.ZERO;
        BigDecimal pctAv = tv.signum() > 0 ? divide(av, tv).multiply(BigDecimal.valueOf(100)) : BigDecimal.ZERO;

        BigDecimal tolerance = input.tolerance();
        BigDecimal pctTol = tolerance != null && tolerance.signum() > 0
                ? grr.multiply(BigDecimal.valueOf(6)).divide(tolerance, MC)
                .multiply(BigDecimal.valueOf(100))
                : BigDecimal.ZERO;

        BigDecimal pctOverall = pctGrr.max(pctTol);
        int ndc = grr.signum() > 0
                ? Math.min(99, new BigDecimal("1.41").multiply(pv).divide(grr, 0, RoundingMode.FLOOR).intValue())
                : 0;

        List<String> warnings = new ArrayList<>();
        if (parts < 10) {
            warnings.add("零件数 " + parts + " 低于 AIAG 建议的 10 件，样本代表性不足");
        }
        if (operators < 2) {
            warnings.add("评价人数 " + operators + " 低于 AIAG 建议的 2 人，再现性无法评估");
        }

        String judgment;
        String reason;
        // 判定口径：%综合 = max(%GRR, %公差)，即「按变差与按公差两条口径取更严者」。
        // 文案里的数字要先取 4 位再拼字符串 —— 直接 toPlainString() 会带出 20 位小数。
        String overall = BigDecimals.of(pctOverall).toPlainString();
        if (grr.signum() <= 0) {
            judgment = "接受";
            reason = "测量系统未观测到变差（GRR=0）";
        } else if (ndc < 5) {
            judgment = "不接受";
            reason = "可区分类别数 ndc=" + ndc + "（<5），不足以用于过程控制";
        } else if (pctOverall.compareTo(BigDecimal.TEN) < 0) {
            judgment = "接受";
            reason = "判定口径取 %GRR 与 %公差中较大者 " + overall + "%（<10%），ndc=" + ndc;
        } else if (pctOverall.compareTo(BigDecimal.valueOf(30)) <= 0) {
            judgment = "条件接受";
            reason = "判定口径取 %GRR 与 %公差中较大者 " + overall + "%（10%–30%），需书面条件接受批准";
        } else {
            judgment = "不接受";
            reason = "判定口径取 %GRR 与 %公差中较大者 " + overall + "%（>30%）";
        }

        return new Result(
                BigDecimals.of(ev), BigDecimals.of(av), BigDecimals.of(grr),
                BigDecimals.of(pv), BigDecimals.of(tv),
                BigDecimals.of(pctEv), BigDecimals.of(pctAv), BigDecimals.of(pctGrr),
                BigDecimals.of(pctTol), BigDecimals.of(pctOverall),
                ndc, judgment, reason, warnings);
    }

    private void validate(Input input) {
        if (input.parts() < 2 || input.parts() > 10) {
            throw new IllegalArgumentException("零件数需在 2-10 之间");
        }
        if (input.operators() < 2 || input.operators() > 5) {
            throw new IllegalArgumentException("评价人数需在 2-5 之间");
        }
        if (input.trials() < 2 || input.trials() > 5) {
            throw new IllegalArgumentException("试验次数需在 2-5 之间");
        }
        if (input.data() == null || input.data().size() != input.operators()) {
            throw new IllegalArgumentException("测量数据与评价人数不一致");
        }
        for (List<List<BigDecimal>> operatorData : input.data()) {
            if (operatorData.size() != input.trials()) {
                throw new IllegalArgumentException("测量数据与试验次数不一致");
            }
            for (List<BigDecimal> trialData : operatorData) {
                if (trialData.size() != input.parts()) {
                    throw new IllegalArgumentException("测量数据与零件数不一致");
                }
                for (BigDecimal value : trialData) {
                    if (value == null) {
                        throw new IllegalArgumentException("测量数据不能有空值");
                    }
                }
            }
        }
    }

    /** 内部除法：保留 20 位精度，只在输出时取 4 位（提前取整会让 %GRR 偏移 0.07、ndc 差 1）。 */
    private BigDecimal divide(BigDecimal dividend, BigDecimal divisor) {
        if (divisor == null || divisor.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return dividend.divide(divisor, MC);
    }

    private BigDecimal mean(List<BigDecimal> values) {
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), MC);
    }

    private BigDecimal max(List<BigDecimal> values) {
        return values.stream().max(BigDecimal::compareTo).orElseThrow();
    }

    private BigDecimal min(List<BigDecimal> values) {
        return values.stream().min(BigDecimal::compareTo).orElseThrow();
    }

    private BigDecimal d2Trials(int trials) {
        if (trials < D2_TRIALS.length && D2_TRIALS[trials] != null) {
            return D2_TRIALS[trials];
        }
        return new BigDecimal("1.693");
    }

    private BigDecimal d2Operators(int operators) {
        if (operators < D2_OPERATORS.length && D2_OPERATORS[operators] != null) {
            return D2_OPERATORS[operators];
        }
        return new BigDecimal("1.91");
    }

    private BigDecimal d2Parts(int parts) {
        if (parts < D2_PARTS.length && D2_PARTS[parts] != null) {
            return D2_PARTS[parts];
        }
        return new BigDecimal("3.179");
    }
}
