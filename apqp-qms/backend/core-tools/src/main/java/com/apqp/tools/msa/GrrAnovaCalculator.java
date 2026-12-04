package com.apqp.tools.msa;

import com.apqp.common.util.BigDecimals;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * GR&amp;R 的 ANOVA 法（AIAG MSA 第 4 版，两因素交叉）。
 *
 * <p>模型：Y<sub>ijk</sub> = μ + 零件<sub>i</sub> + 评价人<sub>j</sub> + 交互<sub>ij</sub> + 误差<sub>ijk</sub>，
 * 全部因子为随机效应。平方和按平衡交叉设计的标准公式计算：</p>
 * <pre>
 *   SS_Parts  = b·n·Σ(Ȳi.. − Ȳ...)²
 *   SS_Oper   = a·n·Σ(Ȳ.j. − Ȳ...)²
 *   SS_Inter  = n·Σ(Ȳij. − Ȳi.. − Ȳ.j. + Ȳ...)²
 *   SS_Error  = Σ(Yijk − Ȳij.)²
 *   SS_Total  = SS_Parts + SS_Oper + SS_Inter + SS_Error
 * </pre>
 * <p>均方 = SS / df，方差分量由均方反解，负值按 AIAG 惯例截断为 0。</p>
 */
@Component
public class GrrAnovaCalculator {

    private static final MathContext MC = new MathContext(20, RoundingMode.HALF_UP);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public record Result(
            BigDecimal ssParts, BigDecimal ssOper, BigDecimal ssInter, BigDecimal ssError,
            BigDecimal dfParts, BigDecimal dfOper, BigDecimal dfInter, BigDecimal dfError,
            BigDecimal msParts, BigDecimal msOper, BigDecimal msInter, BigDecimal msError,
            BigDecimal fValue, BigDecimal pValue,
            BigDecimal ev, BigDecimal av, BigDecimal inter,
            BigDecimal grr, BigDecimal pv, BigDecimal tv, BigDecimal repeatability,
            BigDecimal pctEv, BigDecimal pctAv, BigDecimal pctInter, BigDecimal pctGrr,
            BigDecimal pctTol, BigDecimal pctOverall,
            int ndc, String judgment, String reason, List<String> warnings
    ) {
    }

    /**
     * @param data data[operator][trial][part]
     */
    public Result compute(GrrCalculator.Input input) {
        int parts = input.parts();
        int operators = input.operators();
        int trials = input.trials();
        validate(input);

        BigDecimal grand = grandMean(input);
        int total = parts * operators * trials;

        // 零件 / 评价人 / 交互 / 误差 平方和
        BigDecimal ssParts = BigDecimal.ZERO;
        for (int part = 0; part < parts; part++) {
            BigDecimal diff = cellMean(input, -1, part, -1).subtract(grand);
            ssParts = ssParts.add(diff.pow(2));
        }
        ssParts = ssParts.multiply(BigDecimal.valueOf((long) operators * trials));

        BigDecimal ssOper = BigDecimal.ZERO;
        for (int operator = 0; operator < operators; operator++) {
            BigDecimal diff = cellMean(input, operator, -1, -1).subtract(grand);
            ssOper = ssOper.add(diff.pow(2));
        }
        ssOper = ssOper.multiply(BigDecimal.valueOf((long) parts * trials));

        BigDecimal ssInter = BigDecimal.ZERO;
        BigDecimal ssError = BigDecimal.ZERO;
        for (int operator = 0; operator < operators; operator++) {
            for (int part = 0; part < parts; part++) {
                BigDecimal cell = cellMean(input, operator, part, -1);
                BigDecimal inter = cell.subtract(cellMean(input, operator, -1, -1))
                        .subtract(cellMean(input, -1, part, -1))
                        .add(grand);
                ssInter = ssInter.add(inter.pow(2));
                for (int trial = 0; trial < trials; trial++) {
                    BigDecimal diff = input.data().get(operator).get(trial).get(part).subtract(cell);
                    ssError = ssError.add(diff.pow(2));
                }
            }
        }
        ssInter = ssInter.multiply(BigDecimal.valueOf(trials));

        BigDecimal dfParts = BigDecimal.valueOf(parts - 1L);
        BigDecimal dfOper = BigDecimal.valueOf(operators - 1L);
        BigDecimal dfInter = BigDecimal.valueOf((long) (parts - 1) * (operators - 1));
        BigDecimal dfError = BigDecimal.valueOf((long) parts * operators * (trials - 1));

        BigDecimal msParts = divide(ssParts, dfParts);
        BigDecimal msOper = divide(ssOper, dfOper);
        BigDecimal msInter = divide(ssInter, dfInter);
        BigDecimal msError = divide(ssError, dfError);

        // 方差分量（随机效应模型）
        BigDecimal varRepeat = msError;
        BigDecimal varInter = divide(msInter.subtract(msError), BigDecimal.valueOf(trials));
        if (varInter.signum() < 0) {
            varInter = BigDecimal.ZERO;
        }
        BigDecimal varOper = divide(msOper.subtract(msInter), BigDecimal.valueOf((long) parts * trials));
        if (varOper.signum() < 0) {
            varOper = BigDecimal.ZERO;
        }
        BigDecimal varParts = divide(msParts.subtract(msInter), BigDecimal.valueOf((long) operators * trials));
        if (varParts.signum() < 0) {
            varParts = BigDecimal.ZERO;
        }

        BigDecimal ev = varRepeat.sqrt(MC);
        BigDecimal av = varOper.sqrt(MC);
        BigDecimal inter = varInter.sqrt(MC);
        BigDecimal grr = varRepeat.add(varOper).add(varInter).sqrt(MC);
        BigDecimal pv = varParts.sqrt(MC);
        BigDecimal tv = grr.pow(2).add(pv.pow(2)).sqrt(MC);

        BigDecimal pctEv = percent(ev, tv);
        BigDecimal pctAv = percent(av, tv);
        BigDecimal pctInter = percent(inter, tv);
        BigDecimal pctGrr = percent(grr, tv);
        BigDecimal tolerance = input.tolerance();
        BigDecimal pctTol = tolerance != null && tolerance.signum() > 0
                ? grr.multiply(BigDecimal.valueOf(6)).divide(tolerance, MC).multiply(HUNDRED)
                : BigDecimal.ZERO;
        BigDecimal pctOverall = pctGrr.max(pctTol);

        int ndc = grr.signum() > 0
                ? Math.min(99, new BigDecimal("1.41").multiply(pv).divide(grr, 0, RoundingMode.FLOOR).intValue())
                : 0;

        // 检验零件效应：F = MS零件 / MS误差，分母自由度是误差项的 po(t−1)。
        // 之前传的是 (p−1)(o−1)(t−1)（交互项的自由度），F 与 df 不配对，p 值偏大或偏小，
        // 不能用来判读零件效应显著性。检验交互项时才该用 (p−1)(o−1)。
        BigDecimal fValue = msError.signum() > 0 ? divide(msParts, msError) : BigDecimal.ZERO;
        BigDecimal pValue = fDistributionP(fValue, parts - 1, parts * operators * (trials - 1));

        List<String> warnings = new ArrayList<>();
        if (parts < 10) {
            warnings.add("零件数 " + parts + " 低于 AIAG 建议的 10 件，样本代表性不足");
        }
        if (operators < 2) {
            warnings.add("评价人数 " + operators + " 低于 AIAG 建议的 2 人，再现性无法评估");
        }
        if (varInter.signum() == 0 && msInter.compareTo(msError) < 0) {
            warnings.add("评价人与零件交互作用不显著（MS交互 < MS误差），已按 0 处理");
        }
        if (varOper.signum() == 0 && msOper.compareTo(msInter) < 0) {
            warnings.add("评价人效应不显著（MS评价人 < MS交互），已按 0 处理");
        }

        String judgment;
        String reason;
        // 与均值-极差法同一口径：%综合 = max(%GRR, %公差)，数字先取 4 位再拼字符串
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
                BigDecimals.of(ssParts), BigDecimals.of(ssOper), BigDecimals.of(ssInter), BigDecimals.of(ssError),
                BigDecimals.of(dfParts), BigDecimals.of(dfOper), BigDecimals.of(dfInter), BigDecimals.of(dfError),
                BigDecimals.of(msParts), BigDecimals.of(msOper), BigDecimals.of(msInter), BigDecimals.of(msError),
                BigDecimals.of(fValue), BigDecimals.of(pValue),
                BigDecimals.of(ev), BigDecimals.of(av), BigDecimals.of(inter),
                BigDecimals.of(grr), BigDecimals.of(pv), BigDecimals.of(tv), BigDecimals.of(varRepeat),
                BigDecimals.of(pctEv), BigDecimals.of(pctAv), BigDecimals.of(pctInter), BigDecimals.of(pctGrr),
                BigDecimals.of(pctTol), BigDecimals.of(pctOverall),
                ndc, judgment, reason, warnings);
    }

    /**
     * F 分布的右尾概率近似（Abramowitz &amp; Stegun 26.6.2 的正则化不完全 Beta 函数）。
     * P = I<sub>d2/(d2+d1F)</sub>(d2/2, d1/2)
     */
    private BigDecimal fDistributionP(BigDecimal f, int df1, int df2) {
        if (f.signum() <= 0) {
            return BigDecimal.ONE;
        }
        double d1 = df1;
        double d2 = df2;
        double fv = f.doubleValue();
        double x = d2 / (d2 + d1 * fv);
        double p = regularizedIncompleteBeta(x, d2 / 2.0, d1 / 2.0);
        return BigDecimal.valueOf(p).setScale(6, RoundingMode.HALF_UP);
    }

    private double regularizedIncompleteBeta(double x, double a, double b) {
        if (x <= 0) {
            return 0;
        }
        if (x >= 1) {
            return 1;
        }
        double ln = logGamma(a + b) - logGamma(a) - logGamma(b)
                + a * Math.log(x) + b * Math.log(1 - x);
        double front = Math.exp(ln);
        // 连分式（Lentz 法），在第 200 项或收敛时停止
        double epsilon = 1e-12;
        double tiny = 1e-30;
        double f = 1;
        double c = 1;
        double d = 0;
        for (int i = 0; i <= 200; i++) {
            int m = i / 2;
            double numerator;
            if (i == 0) {
                numerator = 1;
            } else if (i % 2 == 0) {
                numerator = m * (b - m) * x / ((a + 2 * m - 1) * (a + 2 * m));
            } else {
                numerator = -(a + m) * (a + b + m) * x / ((a + 2 * m) * (a + 2 * m + 1));
            }
            d = 1 + numerator * d;
            if (Math.abs(d) < tiny) {
                d = tiny;
            }
            d = 1 / d;
            c = 1 + numerator / c;
            if (Math.abs(c) < tiny) {
                c = tiny;
            }
            double delta = c * d;
            f *= delta;
            if (Math.abs(1 - delta) < epsilon) {
                break;
            }
        }
        double result = front * f / a;
        return x < (a + 1) / (a + b + 2) ? result : 1 - result;
    }

    private double logGamma(double value) {
        double[] coefficients = {
                676.5203681218851, -1259.1392167224028, 771.32342877765313,
                -176.61502916214059, 12.507343278686905, -0.13857109526572012,
                9.9843695780195716e-6, 1.5056327351493116e-7};
        if (value < 0.5) {
            return Math.log(Math.PI / Math.sin(Math.PI * value)) - logGamma(1 - value);
        }
        double z = value - 1;
        double sum = 0.99999999999980993;
        for (int i = 0; i < coefficients.length; i++) {
            sum += coefficients[i] / (z + i + 1);
        }
        double t = z + coefficients.length - 0.5;
        return 0.5 * Math.log(2 * Math.PI) + (z + 0.5) * Math.log(t) - t + Math.log(sum);
    }

    private BigDecimal grandMean(GrrCalculator.Input input) {
        BigDecimal sum = BigDecimal.ZERO;
        int count = 0;
        for (List<List<BigDecimal>> operatorData : input.data()) {
            for (List<BigDecimal> trialData : operatorData) {
                for (BigDecimal value : trialData) {
                    sum = sum.add(value);
                    count++;
                }
            }
        }
        return count == 0 ? BigDecimal.ZERO : sum.divide(BigDecimal.valueOf(count), MC);
    }

    /** operator=-1 表示对全部评价人取平均；part=-1 同理；trial 固定传 -1。 */
    private BigDecimal cellMean(GrrCalculator.Input input, int operator, int part, int trial) {
        BigDecimal sum = BigDecimal.ZERO;
        int count = 0;
        int operatorFrom = operator < 0 ? 0 : operator;
        int operatorTo = operator < 0 ? input.operators() - 1 : operator;
        for (int o = operatorFrom; o <= operatorTo; o++) {
            for (int t = 0; t < input.trials(); t++) {
                int partFrom = part < 0 ? 0 : part;
                int partTo = part < 0 ? input.parts() - 1 : part;
                for (int p = partFrom; p <= partTo; p++) {
                    sum = sum.add(input.data().get(o).get(t).get(p));
                    count++;
                }
            }
        }
        return count == 0 ? BigDecimal.ZERO : sum.divide(BigDecimal.valueOf(count), MC);
    }

    private BigDecimal percent(BigDecimal value, BigDecimal total) {
        return total.signum() > 0 ? divide(value, total).multiply(HUNDRED) : BigDecimal.ZERO;
    }

    private BigDecimal divide(BigDecimal dividend, BigDecimal divisor) {
        if (divisor == null || divisor.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return dividend.divide(divisor, MC);
    }

    private void validate(GrrCalculator.Input input) {
        if (input.parts() < 2 || input.parts() > 20) {
            throw new IllegalArgumentException("零件数需在 2-20 之间");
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
}
