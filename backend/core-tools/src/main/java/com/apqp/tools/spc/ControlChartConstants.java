package com.apqp.tools.spc;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Map;

/**
 * X̄-R / X̄-S 控制图常数（n = 2…10）。
 *
 * <p>数值取自 AIAG SPC 手册附表；全部用 {@link BigDecimal} 表示，
 * 避免 double 常量在多次运算后累积尾差。c4 同时提供公式计算，用于 n &gt; 10。</p>
 */
public final class ControlChartConstants {

    public static final int MAX_TABLE_N = 10;

    private static final Map<Integer, String> D2 = Map.of(
            2, "1.128", 3, "1.693", 4, "2.059", 5, "2.326", 6, "2.534",
            7, "2.704", 8, "2.847", 9, "2.970", 10, "3.078");

    private static final Map<Integer, String> A2 = Map.of(
            2, "1.880", 3, "1.023", 4, "0.729", 5, "0.577", 6, "0.483",
            7, "0.419", 8, "0.373", 9, "0.337", 10, "0.308");

    private static final Map<Integer, String> D3 = Map.of(
            2, "0", 3, "0", 4, "0", 5, "0", 6, "0",
            7, "0.076", 8, "0.136", 9, "0.184", 10, "0.223");

    private static final Map<Integer, String> D4 = Map.of(
            2, "3.267", 3, "2.574", 4, "2.282", 5, "2.114", 6, "2.004",
            7, "1.924", 8, "1.864", 9, "1.816", 10, "1.777");

    private static final Map<Integer, String> A3 = Map.of(
            2, "2.659", 3, "1.954", 4, "1.628", 5, "1.427", 6, "1.287",
            7, "1.182", 8, "1.099", 9, "1.032", 10, "0.975");

    private static final Map<Integer, String> B3 = Map.of(
            2, "0", 3, "0", 4, "0", 5, "0", 6, "0.030",
            7, "0.118", 8, "0.185", 9, "0.239", 10, "0.284");

    private static final Map<Integer, String> B4 = Map.of(
            2, "3.267", 3, "2.568", 4, "2.266", 5, "2.089", 6, "1.970",
            7, "1.882", 8, "1.815", 9, "1.761", 10, "1.716");

    private ControlChartConstants() {
    }

    public static BigDecimal d2(int n) {
        return new BigDecimal(D2.getOrDefault(n, "3.078"));
    }

    public static BigDecimal a2(int n) {
        return new BigDecimal(A2.getOrDefault(n, "0.308"));
    }

    public static BigDecimal d3(int n) {
        return new BigDecimal(D3.getOrDefault(n, "0.223"));
    }

    public static BigDecimal d4(int n) {
        return new BigDecimal(D4.getOrDefault(n, "1.777"));
    }

    public static BigDecimal a3(int n) {
        return new BigDecimal(A3.getOrDefault(n, "0.975"));
    }

    public static BigDecimal b3(int n) {
        return new BigDecimal(B3.getOrDefault(n, "0.284"));
    }

    public static BigDecimal b4(int n) {
        return new BigDecimal(B4.getOrDefault(n, "1.716"));
    }

    private static final Map<Integer, String> C4 = Map.of(
            2, "0.7979", 3, "0.8862", 4, "0.9213", 5, "0.9400",
            6, "0.9515", 7, "0.9594", 8, "0.9650", 9, "0.9693", 10, "0.9727");

    /**
     * c4 常数：n ≤ 10 用手册查表值；更大子组用近似式 4(n-1)/(4n-3)。
     */
    public static BigDecimal c4(int n) {
        if (n < 2) {
            throw new IllegalArgumentException("子组容量至少为 2");
        }
        String table = C4.get(n);
        if (table != null) {
            return new BigDecimal(table);
        }
        MathContext mc = new MathContext(20, RoundingMode.HALF_UP);
        BigDecimal nMinus1 = BigDecimal.valueOf(n - 1L);
        BigDecimal denominator = BigDecimal.valueOf(4L * n - 3L);
        return BigDecimal.valueOf(4L).multiply(nMinus1, mc)
                .divide(denominator, mc)
                .setScale(8, RoundingMode.HALF_UP);
    }
}
