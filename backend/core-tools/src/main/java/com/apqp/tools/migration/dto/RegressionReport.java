package com.apqp.tools.migration.dto;

import java.util.List;

/**
 * 精度回归：新引擎（BigDecimal）与旧引擎（JS double）的对照。
 */
public record RegressionReport(
        boolean passed,
        String spcComparison,
        String msaComparison,
        List<String> diffs
) {
}
