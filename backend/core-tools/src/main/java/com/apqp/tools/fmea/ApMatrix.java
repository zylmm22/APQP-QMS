package com.apqp.tools.fmea;

import java.util.List;

/**
 * AIAG-VDA FMEA 行动优先级（AP）查表规则。
 *
 * <p>AP 由 S（严重度）/ O（频度）/ D（探测度）三者<b>查表</b>得出，不是相乘。
 * 规则与旧系统 `lib/db.js` 的 `AP_BANDS` 同源，先按 S 档、再按 O 档，最后看 D 上限。</p>
 *
 * <p><b>正式使用前必须按 AIAG-VDA 手册原表逐格核对</b>；本矩阵按公开资料整理。</p>
 */
public final class ApMatrix {

    /** {sMin, sMax, oMin, oMax, {dMax, ap}...} */
    private record Band(int sMin, int sMax, int oMin, int oMax, int[][] dRules) {
        boolean matches(int s, int o) {
            return s >= sMin && s <= sMax && o >= oMin && o <= oMax;
        }

        String apOf(int d) {
            for (int[] rule : dRules) {
                if (d <= rule[0]) {
                    return rule[1] == 1 ? "H" : rule[1] == 2 ? "M" : "L";
                }
            }
            return "?";
        }
    }

    private static final List<Band> BANDS = List.of(
            new Band(9, 10, 6, 10, new int[][]{{10, 1}}),
            new Band(9, 10, 4, 5, new int[][]{{10, 1}}),
            new Band(9, 10, 2, 3, new int[][]{{3, 2}, {6, 2}, {10, 1}}),
            new Band(9, 10, 1, 1, new int[][]{{3, 3}, {6, 2}, {10, 1}}),
            new Band(7, 8, 8, 10, new int[][]{{10, 1}}),
            new Band(7, 8, 6, 7, new int[][]{{7, 2}, {10, 1}}),
            new Band(7, 8, 4, 5, new int[][]{{4, 1}, {7, 2}, {10, 1}}),
            new Band(7, 8, 2, 3, new int[][]{{7, 3}, {10, 2}}),
            new Band(7, 8, 1, 1, new int[][]{{10, 3}}),
            new Band(5, 6, 8, 10, new int[][]{{4, 2}, {7, 2}, {10, 1}}),
            new Band(5, 6, 5, 7, new int[][]{{7, 2}, {10, 2}}),
            new Band(5, 6, 3, 4, new int[][]{{7, 3}, {10, 2}}),
            new Band(5, 6, 1, 2, new int[][]{{10, 3}}),
            new Band(1, 4, 8, 10, new int[][]{{7, 3}, {10, 2}}),
            new Band(1, 4, 1, 7, new int[][]{{10, 3}})
    );

    private ApMatrix() {
    }

    /** 按内置规则查表，返回 H / M / L。 */
    public static String lookup(int severity, int occurrence, int detection) {
        int s = clamp(severity);
        int o = clamp(occurrence);
        int d = clamp(detection);
        for (Band band : BANDS) {
            if (band.matches(s, o)) {
                return band.apOf(d);
            }
        }
        return "L";
    }

    public static ApLevel level(int severity, int occurrence, int detection) {
        return switch (lookup(severity, occurrence, detection)) {
            case "H" -> ApLevel.HIGH;
            case "M" -> ApLevel.MEDIUM;
            default -> ApLevel.LOW;
        };
    }

    private static int clamp(int value) {
        return Math.max(1, Math.min(10, value));
    }
}
