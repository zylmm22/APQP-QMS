package com.apqp.common.util;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Collection;

/**
 * 统计与质量计算统一精度工具。
 *
 * <p>技术约束：所有质量指标（SPC / MSA 等）必须使用 {@link BigDecimal}，
 * 保留 4 位小数、HALF_UP，严禁 float/double 参与最终计算。</p>
 */
public final class BigDecimals {

    /** 质量指标统一小数位。 */
    public static final int SCALE = 4;

    /** 统一舍入模式。 */
    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

    private BigDecimals() {
    }

    public static BigDecimal of(BigDecimal value) {
        return value == null ? null : value.setScale(SCALE, ROUNDING);
    }

    public static BigDecimal of(double value) {
        return BigDecimal.valueOf(value).setScale(SCALE, ROUNDING);
    }

    public static BigDecimal divide(BigDecimal dividend, BigDecimal divisor) {
        if (divisor == null || divisor.signum() == 0) {
            return null;
        }
        return dividend.divide(divisor, SCALE, ROUNDING);
    }

    public static BigDecimal mean(Collection<BigDecimal> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), SCALE, ROUNDING);
    }

    /** 样本标准差（n-1）。 */
    public static BigDecimal sampleStdDev(Collection<BigDecimal> values) {
        if (values == null || values.size() < 2) {
            return null;
        }
        BigDecimal mean = mean(values);
        BigDecimal squared = values.stream()
                .map(v -> v.subtract(mean).pow(2))
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(values.size() - 1L), SCALE + 4, ROUNDING);
        return sqrt(squared);
    }

    public static BigDecimal sqrt(BigDecimal value) {
        if (value == null || value.signum() < 0) {
            return null;
        }
        return value.sqrt(new MathContext(SCALE + 8, ROUNDING)).setScale(SCALE, ROUNDING);
    }
}
