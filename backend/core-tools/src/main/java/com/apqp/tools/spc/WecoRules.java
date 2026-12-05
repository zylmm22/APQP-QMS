package com.apqp.tools.spc;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 控制图判异规则，口径取 AIAG《SPC 手册》第二版的八条判异准则。
 *
 * <ol>
 *   <li>1 点超出 ±3σ</li>
 *   <li>连续 7 点在中心线同一侧</li>
 *   <li>连续 7 点递增或递减</li>
 *   <li>连续 14 点上下交替</li>
 *   <li>3 点中有 2 点落在同侧 2σ 以外</li>
 *   <li>5 点中有 4 点落在同侧 1σ 以外</li>
 *   <li>连续 15 点落在中心线 ±1σ 以内（分层，变差被压得过小）</li>
 *   <li>连续 8 点落在中心线 1σ 以外（两侧均可，混合型）</li>
 * </ol>
 *
 * <p><b>按事件上报</b>：一段连续点只报一次，记录起点与终点，报完跳过错开，
 * 而不是每个滑动窗口都报一遍 —— 否则一段 15 点的分层会被报成十几条，
 * 判异数量统计随之失真。全部比较使用 BigDecimal，边界点按闭区间判异（等号计入）。</p>
 *
 * <p><b>可按监控项开关</b>：规则编号 1–8，掩码 bit0 对规则 1；不勾选的规则不参与判定。
 * 消息统一带图名前缀（「子组均值：…」「S：…」），避免副图的判异被误读成均值图报警。</p>
 */
public final class WecoRules {

    public static final int RULE_1_BEYOND_3_SIGMA = 1;
    public static final int RULE_2_SAME_SIDE = 2;
    public static final int RULE_3_TREND = 3;
    public static final int RULE_4_ALTERNATING = 4;
    public static final int RULE_5_TWO_OF_THREE = 5;
    public static final int RULE_6_FOUR_OF_FIVE = 6;
    public static final int RULE_7_STRATIFICATION = 7;
    public static final int RULE_8_MIXTURE = 8;

    /** 八条全开，掩码 255。 */
    public static final int ALL_RULES_MASK = 0xFF;

    public static final Set<Integer> ALL_RULES = Set.of(1, 2, 3, 4, 5, 6, 7, 8);

    /** 规则中文名，页面勾选框与报告说明共用。 */
    public static final String[] RULE_LABELS = {
            "1 点超出 ±3σ",
            "连续 7 点位于中心线同一侧",
            "连续 7 点递增或递减",
            "连续 14 点上下交替",
            "3 点中 2 点超出同侧 2σ",
            "5 点中 4 点超出同侧 1σ",
            "连续 15 点位于 ±1σ 以内",
            "连续 8 点位于 ±1σ 以外",
    };

    private static final int RUN_SAME_SIDE = 7;
    private static final int RUN_TREND = 7;
    private static final int RUN_ALTERNATING = 14;

    private WecoRules() {
    }

    /**
     * @param index     触发点（一段连续点的末点）
     * @param startIndex 该段连续点的首点；单点规则时与 index 相同
     */
    public record Violation(int index, int startIndex, String type, BigDecimal value) {
    }

    /** 掩码 → 启用规则集合；掩码为空按全开处理。 */
    public static Set<Integer> rulesOf(Integer mask) {
        if (mask == null) {
            return ALL_RULES;
        }
        Set<Integer> rules = new LinkedHashSet<>();
        for (int rule = 1; rule <= 8; rule++) {
            if ((mask & (1 << (rule - 1))) != 0) {
                rules.add(rule);
            }
        }
        return rules;
    }

    /** 启用规则集合 → 掩码。 */
    public static int maskOf(Set<Integer> rules) {
        int mask = 0;
        if (rules != null) {
            for (Integer rule : rules) {
                if (rule != null && rule >= 1 && rule <= 8) {
                    mask |= 1 << (rule - 1);
                }
            }
        }
        return mask;
    }

    /** 八条全开。 */
    public static List<Violation> check(List<BigDecimal> values, BigDecimal center,
                                        BigDecimal sigma, String label) {
        return check(values, center, sigma, label, ALL_RULES);
    }

    public static List<Violation> check(List<BigDecimal> values, BigDecimal center,
                                        BigDecimal sigma, String label, Set<Integer> enabled) {
        List<Violation> violations = new ArrayList<>();
        if (values == null || values.isEmpty() || center == null) {
            return violations;
        }
        Set<Integer> rules = enabled == null || enabled.isEmpty() ? ALL_RULES : enabled;
        String prefix = label == null || label.isBlank() ? "" : label + "：";
        BigDecimal s = sigma == null ? BigDecimal.ZERO : sigma;
        BigDecimal threeSigma = s.multiply(BigDecimal.valueOf(3));
        BigDecimal ucl = center.add(threeSigma);
        BigDecimal lcl = center.subtract(threeSigma);

        // 规则 1：超出 ±3σ（零变差时上下限重合，无控制意义，不判）
        if (rules.contains(RULE_1_BEYOND_3_SIGMA) && threeSigma.signum() > 0) {
            for (int i = 0; i < values.size(); i++) {
                BigDecimal value = values.get(i);
                if (value.compareTo(ucl) >= 0) {
                    violations.add(new Violation(i, i, prefix + "达到/超出 UCL（规则 1）", value));
                } else if (value.compareTo(lcl) <= 0) {
                    violations.add(new Violation(i, i, prefix + "达到/低于 LCL（规则 1）", value));
                }
            }
        }

        // 规则 2：连续 RUN_SAME_SIDE 点同侧。报完重置，一段只报一次
        if (rules.contains(RULE_2_SAME_SIDE)) {
            int run = 0;
            int runSide = 0;
            int runStart = 0;
            for (int i = 0; i < values.size(); i++) {
                int side = values.get(i).compareTo(center);
                if (side == 0) {
                    run = 0;
                    runSide = 0;
                    continue;
                }
                if (side == runSide) {
                    run++;
                } else {
                    runSide = side;
                    run = 1;
                    runStart = i;
                }
                if (run >= RUN_SAME_SIDE) {
                    violations.add(new Violation(i, runStart,
                            prefix + "连续 " + RUN_SAME_SIDE + " 点位于中心线同一侧（规则 2）",
                            values.get(i)));
                    run = 0;
                    runSide = 0;
                }
            }
        }

        // 规则 3：连续 RUN_TREND 点递增 / 递减；报完跳过整段
        if (rules.contains(RULE_3_TREND)) {
            int i = RUN_TREND - 1;
            while (i < values.size()) {
                boolean increasing = true;
                boolean decreasing = true;
                for (int k = i - RUN_TREND + 2; k <= i; k++) {
                    int cmp = values.get(k).compareTo(values.get(k - 1));
                    increasing &= cmp > 0;
                    decreasing &= cmp < 0;
                }
                if (increasing || decreasing) {
                    violations.add(new Violation(i, i - RUN_TREND + 1,
                            prefix + "连续 " + RUN_TREND + " 点" + (increasing ? "递增" : "递减")
                                    + "（规则 3）", values.get(i)));
                    i += RUN_TREND;
                } else {
                    i++;
                }
            }
        }

        // 规则 4：连续 14 点上下交替；窗口 [i-13, i]，含 13 个相邻差值
        if (rules.contains(RULE_4_ALTERNATING)) {
            int i = RUN_ALTERNATING - 1;
            while (i < values.size()) {
                boolean alternating = true;
                int previousSign = 0;
                for (int k = i - RUN_ALTERNATING + 2; k <= i; k++) {
                    int sign = values.get(k).compareTo(values.get(k - 1));
                    if (sign == 0 || sign == previousSign) {
                        alternating = false;
                        break;
                    }
                    previousSign = sign;
                }
                if (alternating) {
                    violations.add(new Violation(i, i - RUN_ALTERNATING + 1,
                            prefix + "连续 " + RUN_ALTERNATING + " 点上下交替（规则 4）",
                            values.get(i)));
                    i += RUN_ALTERNATING;
                } else {
                    i++;
                }
            }
        }

        if (s.signum() > 0) {
            BigDecimal oneSigma = s;
            BigDecimal twoSigma = s.multiply(BigDecimal.valueOf(2));
            BigDecimal upper1 = center.add(oneSigma);
            BigDecimal lower1 = center.subtract(oneSigma);
            BigDecimal upper2 = center.add(twoSigma);
            BigDecimal lower2 = center.subtract(twoSigma);

            // 规则 5：3 点中 2 点同侧 2σ 以外
            if (rules.contains(RULE_5_TWO_OF_THREE)) {
                int idx = 2;
                while (idx < values.size()) {
                    int above = 0;
                    int below = 0;
                    for (int k = idx - 2; k <= idx; k++) {
                        BigDecimal value = values.get(k);
                        if (value.compareTo(upper2) > 0) {
                            above++;
                        } else if (value.compareTo(lower2) < 0) {
                            below++;
                        }
                    }
                    if (above >= 2 || below >= 2) {
                        violations.add(new Violation(idx, idx - 2,
                                prefix + "3 点中有 2 点超出同侧 2σ（规则 5）", values.get(idx)));
                        idx += 3;
                    } else {
                        idx++;
                    }
                }
            }

            // 规则 6：5 点中 4 点同侧 1σ 以外
            if (rules.contains(RULE_6_FOUR_OF_FIVE)) {
                int idx = 4;
                while (idx < values.size()) {
                    int above = 0;
                    int below = 0;
                    for (int k = idx - 4; k <= idx; k++) {
                        BigDecimal value = values.get(k);
                        if (value.compareTo(upper1) > 0) {
                            above++;
                        } else if (value.compareTo(lower1) < 0) {
                            below++;
                        }
                    }
                    if (above >= 4 || below >= 4) {
                        violations.add(new Violation(idx, idx - 4,
                                prefix + "5 点中有 4 点超出同侧 1σ（规则 6）", values.get(idx)));
                        idx += 5;
                    } else {
                        idx++;
                    }
                }
            }

            // 规则 7：连续 15 点在 ±1σ 内（分层）。这是「变差被压得过小」的信号，
            // 一段只报一次；之前每个滑动窗口都报，一段 15 点会被报成十几条。
            if (rules.contains(RULE_7_STRATIFICATION)) {
                int idx = 14;
                while (idx < values.size()) {
                    boolean inside = true;
                    for (int k = idx - 14; k <= idx; k++) {
                        BigDecimal deviation = values.get(k).subtract(center).abs();
                        if (deviation.compareTo(oneSigma) > 0) {
                            inside = false;
                            break;
                        }
                    }
                    if (inside) {
                        violations.add(new Violation(idx, idx - 14,
                                prefix + "连续 15 点位于 ±1σ 以内（规则 7）", values.get(idx)));
                        idx += 15;
                    } else {
                        idx++;
                    }
                }
            }

            // 规则 8：连续 8 点都在 1σ 以外（两侧均可，混合型）
            if (rules.contains(RULE_8_MIXTURE)) {
                int idx = 7;
                while (idx < values.size()) {
                    boolean outside = true;
                    for (int k = idx - 7; k <= idx; k++) {
                        BigDecimal deviation = values.get(k).subtract(center).abs();
                        if (deviation.compareTo(oneSigma) < 0) {
                            outside = false;
                            break;
                        }
                    }
                    if (outside) {
                        violations.add(new Violation(idx, idx - 7,
                                prefix + "连续 8 点位于 ±1σ 以外（规则 8）", values.get(idx)));
                        idx += 8;
                    } else {
                        idx++;
                    }
                }
            }
        }

        return violations;
    }

    /**
     * 副图（R / S / MR）只判「点超出控制限」这一条。
     *
     * <p>R 与 S 的分布右偏，±1σ/±2σ 分区与「连续点」类规则在它们身上不成立；
     * 之前把个体 σ 当 S 图的 σ 传进来，导致 ±1σ 带比实际宽三倍，
     * 连续 15 点几乎必然「落在带内」，规则 7 每次刷屏。现在直接用 B3/B4、D3/D4 限判超限。</p>
     */
    public static List<Violation> checkLimits(List<BigDecimal> values, BigDecimal ucl, BigDecimal lcl,
                                              String label) {
        List<Violation> violations = new ArrayList<>();
        if (values == null || values.isEmpty()) {
            return violations;
        }
        String prefix = label == null || label.isBlank() ? "" : label + "：";
        for (int i = 0; i < values.size(); i++) {
            BigDecimal value = values.get(i);
            if (value == null) {
                continue;
            }
            if (ucl != null && ucl.signum() > 0 && value.compareTo(ucl) >= 0) {
                violations.add(new Violation(i, i, prefix + "达到/超出 UCL", value));
            } else if (lcl != null && lcl.signum() > 0 && value.compareTo(lcl) <= 0) {
                violations.add(new Violation(i, i, prefix + "达到/低于 LCL", value));
            }
        }
        return violations;
    }
}
