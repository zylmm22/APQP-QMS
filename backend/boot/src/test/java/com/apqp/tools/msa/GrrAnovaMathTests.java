package com.apqp.tools.msa;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 审计回归：ANOVA 的 F 右尾概率必须与已知临界值一致。
 *
 * <p>旧的手写不完全 Beta 实现会把真实 p=0.05（F=2.0401, df=9/60）算成 0.0579，
 * 导致“显著”被显示成“不显著”。</p>
 */
class GrrAnovaMathTests {

    @Test
    void fRightTailMatchesCriticalValues() {
        // F(0.05; 9, 60) = 2.0401
        assertEquals(0.05, GrrAnovaCalculator.fDistributionP(
                new BigDecimal("2.0401"), 9, 60).doubleValue(), 0.0005);

        // F(1,1) 的中位数是 1，右尾恰好 0.5
        assertEquals(0.5, GrrAnovaCalculator.fDistributionP(
                BigDecimal.ONE, 1, 1).doubleValue(), 1e-9);

        // F=0 时右尾为 1
        assertEquals(1.0, GrrAnovaCalculator.fDistributionP(
                BigDecimal.ZERO, 9, 60).doubleValue(), 1e-12);
    }
}
