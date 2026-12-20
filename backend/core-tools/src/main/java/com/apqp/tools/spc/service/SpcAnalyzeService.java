package com.apqp.tools.spc.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.spc.AttributeCalculator;
import com.apqp.tools.spc.SpcCalculator;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * SPC 临时分析：上传 Excel，直接出控制图与能力指数，<b>不落库</b>。
 *
 * <p>用于来料检验、试产批次这类「先看看过程稳不稳」的场合——不值得建监控项、
 * 也不需要长期保留数据。表格约定：</p>
 * <ul>
 *   <li>计量型（X̄-R / X̄-S / X-MR）：每行一个子组，第一列可放批次号，其余列为观测值；</li>
 *   <li>计数型（P / NP / C / U）：每行为「不合格数, 样本量」；只给一列时按参数里的固定样本量补齐。</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class SpcAnalyzeService {

    private static final Set<String> VARIABLE_TYPES = Set.of("XBAR-R", "XBAR-S", "X-MR");
    private static final Set<String> ATTRIBUTE_TYPES = Set.of("P", "NP", "C", "U");
    private static final int PREVIEW_ROWS = 8;
    /** 临时分析只用于看过程稳定与否；上万行已足够，再多会把整本 Excel 和响应同时放大到内存里。 */
    private static final int MAX_ROWS = 10_000;

    private final SpcCalculator calculator;
    private final AttributeCalculator attributeCalculator;

    /** 解析出来的一行：可选批次号 + 数值。 */
    private record ParsedRow(String label, List<BigDecimal> values) {
    }

    public record Result(
            String chartType,
            boolean attribute,
            int rowCount,
            int columnCount,
            List<String> headers,
            List<List<String>> preview,
            /** 全部子组数据（首列为批次号），供「不落库导出报告」原样带回后端 */
            List<List<String>> dataRows,
            SpcCalculator.Result variable,
            AttributeCalculator.Result attributeResult,
            List<String> notes,
            /** UPLOAD：用户上传文件；SIMULATED：系统生成、未保存、仅用于演示计算 */
            String source
    ) {
    }

    /** 临时模拟参数：不接收监控项 ID，避免误写入正式 SPC 记录。 */
    public record SimulateRequest(
            String chartType,
            BigDecimal lsl,
            BigDecimal usl,
            BigDecimal cpkTarget,
            BigDecimal resolution,
            Integer subgroupCount,
            Integer subgroupSize,
            Integer anomalies,
            Long seed,
            /** IID（平稳）/ STRATIFY（分层）/ TREND（趋势）/ SHIFT（漂移） */
            String pattern,
            /** UP / DOWN / ALTERNATE：判异点往哪个方向越限 */
            String anomalyDirection,
            Integer ruleMask,
            /** 计数型：每组的检验数（单位数） */
            Integer sampleSize,
            /** 计数型：目标不合格率（或单位缺陷率） */
            BigDecimal targetRate
    ) {
    }

    public Result analyze(MultipartFile file, String chartType, boolean hasHeader,
                          BigDecimal lsl, BigDecimal usl, BigDecimal cpkTarget,
                          Integer sampleSize, BigDecimal targetRate) {
        return analyze(file, chartType, hasHeader, lsl, usl, cpkTarget, sampleSize, targetRate, null);
    }

    /**
     * @param ruleMask 判异规则掩码（bit0=规则 1）；为空按八条全开
     */
    public Result analyze(MultipartFile file, String chartType, boolean hasHeader,
                          BigDecimal lsl, BigDecimal usl, BigDecimal cpkTarget,
                          Integer sampleSize, BigDecimal targetRate, Integer ruleMask) {
        if (file == null || file.isEmpty()) {
            throw new BizException("请上传 Excel 文件");
        }
        String type = chartType == null || chartType.isBlank() ? "XBAR-R" : chartType.trim().toUpperCase();
        boolean isAttribute = ATTRIBUTE_TYPES.contains(type);
        if (!isAttribute && !VARIABLE_TYPES.contains(type)) {
            throw new BizException("不支持的控制图类型：" + chartType
                    + "（可选 XBAR-R / XBAR-S / X-MR / P / NP / C / U）");
        }

        ParsedSheet sheet = parse(file, hasHeader);
        if (sheet.rows.size() > MAX_ROWS) {
            throw new BizException("数据行过多（上限 " + MAX_ROWS + " 行），请拆分后再分析");
        }
        if (sheet.rows.size() < 2) {
            throw new BizException("有效数据不足 2 行（当前 " + sheet.rows.size() + " 行）");
        }

        List<String> notes = new ArrayList<>(sheet.notes);
        if (isAttribute) {
            List<AttributeCalculator.Sample> samples = new ArrayList<>();
            for (ParsedRow row : sheet.rows) {
                if (row.values().size() >= 2) {
                    samples.add(new AttributeCalculator.Sample(row.label(),
                            row.values().get(0).longValue(), row.values().get(1).longValue()));
                } else if (sampleSize != null && sampleSize > 0) {
                    samples.add(new AttributeCalculator.Sample(row.label(),
                            row.values().get(0).longValue(), sampleSize));
                } else {
                    throw new BizException("计数型数据需要「不合格数 + 样本量」两列，或在参数里填固定样本量");
                }
            }
            AttributeCalculator.Result result;
            try {
                result = attributeCalculator.compute(type, samples, targetRate);
            } catch (IllegalArgumentException exception) {
                throw new BizException(exception.getMessage());
            }
            return new Result(result.chartType(), true, samples.size(), sheet.columnCount,
                    sheet.headers, preview(sheet.rows), attributeRows(samples),
                    null, result, notes, "UPLOAD");
        }

        int n = sheet.rows.get(0).values().size();
        String useType = type;
        if (n == 1 && !"X-MR".equals(useType)) {
            useType = "X-MR";
            notes.add("每行只有 1 个观测值，已按 X-MR（单值-移动极差）计算");
        }
        if (n > 1 && "X-MR".equals(useType)) {
            notes.add("X-MR 取每行第一个观测值作为单值");
        }
        List<SpcCalculator.Subgroup> subgroups = new ArrayList<>();
        for (ParsedRow row : sheet.rows) {
            subgroups.add(new SpcCalculator.Subgroup(row.label(), row.values()));
        }
        SpcCalculator.Result result;
        try {
            result = calculator.compute(useType, subgroups, lsl, usl, cpkTarget, null,
                    com.apqp.tools.spc.WecoRules.rulesOf(ruleMask));
        } catch (IllegalArgumentException exception) {
            throw new BizException(exception.getMessage());
        }
        return new Result(result.chartType(), false, subgroups.size(), sheet.columnCount,
                sheet.headers, preview(sheet.rows), variableRows(sheet.rows),
                result, null, notes, "UPLOAD");
    }

    /**
     * 生成一组模拟数据并直接计算，<b>不写数据库</b>。
     *
     * <p>只把生成样本交给与上传文件相同的计算器，结果标记 {@code source=SIMULATED}。
     * 这条路径不注入任何 Mapper，正式监控项的数据不会因模拟而改变。</p>
     */
    public Result simulate(SimulateRequest request) {
        if (request == null) {
            throw new BizException("缺少模拟参数");
        }
        String type = request.chartType() == null || request.chartType().isBlank()
                ? "XBAR-R" : request.chartType().trim().toUpperCase();
        boolean isAttribute = ATTRIBUTE_TYPES.contains(type);
        if (!isAttribute && !VARIABLE_TYPES.contains(type)) {
            throw new BizException("不支持的控制图类型：" + request.chartType()
                    + "（可选 XBAR-R / XBAR-S / X-MR / P / NP / C / U）");
        }
        int subgroupCount = request.subgroupCount() == null ? 25 : request.subgroupCount();
        if (subgroupCount < 5 || subgroupCount > 200) {
            throw new BizException("子组数需在 5–200 之间");
        }
        int anomalies = request.anomalies() == null ? 0 : request.anomalies();
        if (anomalies < 0 || anomalies > Math.min(10, subgroupCount / 3)) {
            throw new BizException("判异点数量过多");
        }
        Random random = new Random(request.seed() == null ? System.nanoTime() : request.seed());
        if (isAttribute) {
            return simulateAttribute(type, request, subgroupCount, random);
        }
        return simulateVariable(type, request, subgroupCount, anomalies, random);
    }

    private Result simulateVariable(String type, SimulateRequest request, int subgroupCount,
                                    int anomalies, Random random) {
        BigDecimal lsl = request.lsl();
        BigDecimal usl = request.usl();
        if (lsl == null || usl == null || lsl.compareTo(usl) >= 0) {
            throw new BizException("请设置有效的规格上下限（LSL < USL）");
        }
        BigDecimal cpkTarget = request.cpkTarget() == null ? new BigDecimal("1.33") : request.cpkTarget();
        if (cpkTarget.signum() <= 0) {
            throw new BizException("目标 Cpk 必须大于 0");
        }
        BigDecimal resolution = request.resolution() == null ? new BigDecimal("0.01") : request.resolution();
        if (resolution.signum() <= 0) {
            throw new BizException("分辨率必须大于 0");
        }
        int subgroupSize = "X-MR".equals(type) ? 1
                : request.subgroupSize() == null ? 5 : request.subgroupSize();
        if (subgroupSize < 1 || subgroupSize > 10) {
            throw new BizException("子组大小需在 1–10 之间（X-MR 固定 1）");
        }
        String pattern = request.pattern() == null ? "IID" : request.pattern().trim().toUpperCase();
        if (!Set.of("IID", "STRATIFY", "TREND", "SHIFT").contains(pattern)) {
            throw new BizException("模拟模式只能是 IID / STRATIFY / TREND / SHIFT");
        }
        String anomalyDirection = request.anomalyDirection() == null
                ? "UP" : request.anomalyDirection().trim().toUpperCase();
        if (!Set.of("UP", "DOWN", "ALTERNATE").contains(anomalyDirection)) {
            throw new BizException("判异点方向只能是 UP / DOWN / ALTERNATE");
        }

        BigDecimal center = lsl.add(usl).divide(BigDecimal.valueOf(2), 10, RoundingMode.HALF_UP);
        // 目标 Cpk = (USL − μ) / 3σ，双侧对称时 σ = 公差带 / (6 × Cpk)
        BigDecimal sigma = usl.subtract(lsl)
                .divide(BigDecimal.valueOf(6).multiply(cpkTarget), 10, RoundingMode.HALF_UP);
        Set<Integer> flagged = new HashSet<>();
        while (flagged.size() < anomalies) {
            flagged.add(random.nextInt(subgroupCount));
        }

        List<String> notes = new ArrayList<>();
        notes.add("模拟数据由系统生成，未保存，仅用于演示计算");
        if (anomalies > 0) {
            notes.add("已插入 " + anomalies + " 个判异点");
        }
        List<String> headers = new ArrayList<>();
        headers.add("批次");
        for (int j = 1; j <= subgroupSize; j++) {
            headers.add("观测" + j);
        }
        List<List<String>> rows = new ArrayList<>();
        List<List<String>> dataRows = new ArrayList<>();
        List<SpcCalculator.Subgroup> subgroups = new ArrayList<>();
        for (int i = 0; i < subgroupCount; i++) {
            double progress = subgroupCount <= 1 ? 0 : (double) i / (subgroupCount - 1);
            double groupCenter = center.doubleValue();
            double groupSigma = sigma.doubleValue();
            switch (pattern) {
                case "STRATIFY" -> groupSigma = sigma.doubleValue() * 0.25;
                case "TREND" -> groupCenter = center.doubleValue() + sigma.doubleValue() * 3.0 * progress;
                case "SHIFT" -> {
                    if (progress >= 0.5) {
                        groupCenter = center.doubleValue() + sigma.doubleValue() * 1.5;
                    }
                }
                default -> {
                }
            }
            List<BigDecimal> values = new ArrayList<>();
            List<String> fullLine = new ArrayList<>();
            String label = "S" + (i + 1);
            fullLine.add(label);
            for (int j = 0; j < subgroupSize; j++) {
                double raw = groupCenter + random.nextGaussian() * groupSigma;
                if ("STRATIFY".equals(pattern)) {
                    raw += (j % 2 == 0 ? 1 : -1) * sigma.doubleValue() * 0.8;
                }
                if (flagged.contains(i)) {
                    double sign = switch (anomalyDirection) {
                        case "DOWN" -> -1;
                        case "ALTERNATE" -> i % 2 == 0 ? 1 : -1;
                        default -> 1;
                    };
                    raw += sign * sigma.doubleValue() * 4;
                }
                BigDecimal value = roundTo(raw, resolution);
                values.add(value);
                fullLine.add(value.stripTrailingZeros().toPlainString());
            }
            subgroups.add(new SpcCalculator.Subgroup(label, values));
            dataRows.add(fullLine);
            if (i < PREVIEW_ROWS) {
                rows.add(fullLine);
            }
        }
        SpcCalculator.Result result;
        try {
            result = calculator.compute(type, subgroups, lsl, usl, cpkTarget, null,
                    com.apqp.tools.spc.WecoRules.rulesOf(request.ruleMask()));
        } catch (IllegalArgumentException exception) {
            throw new BizException(exception.getMessage());
        }
        return new Result(result.chartType(), false, subgroups.size(), subgroupSize,
                headers, rows, dataRows, result, null, notes, "SIMULATED");
    }

    private Result simulateAttribute(String type, SimulateRequest request, int subgroupCount, Random random) {
        int sampleSize = request.sampleSize() == null ? 100 : request.sampleSize();
        if (sampleSize < 1 || sampleSize > 10000) {
            throw new BizException("样本量需在 1–10000 之间");
        }
        BigDecimal targetRate = request.targetRate() == null ? new BigDecimal("0.005") : request.targetRate();
        if (targetRate.signum() <= 0 || targetRate.compareTo(BigDecimal.ONE) > 0) {
            throw new BizException("目标不合格率需大于 0 且不超过 1");
        }
        double rate = targetRate.doubleValue();
        boolean defectCount = "P".equals(type) || "NP".equals(type);
        List<AttributeCalculator.Sample> samples = new ArrayList<>();
        List<List<String>> rows = new ArrayList<>();
        List<List<String>> dataRows = new ArrayList<>();
        List<String> headers = List.of("批次", defectCount ? "不合格数" : "缺陷数", defectCount ? "样本量" : "单位数");
        for (int i = 0; i < subgroupCount; i++) {
            String label = "S" + (i + 1);
            long defects = defectCount
                    ? binomial(sampleSize, rate, random)
                    : poisson(rate * sampleSize, random);
            samples.add(new AttributeCalculator.Sample(label, defects, sampleSize));
            List<String> line = List.of(label, String.valueOf(defects), String.valueOf(sampleSize));
            dataRows.add(line);
            if (i < PREVIEW_ROWS) {
                rows.add(line);
            }
        }
        AttributeCalculator.Result result;
        try {
            result = attributeCalculator.compute(type, samples, targetRate);
        } catch (IllegalArgumentException exception) {
            throw new BizException(exception.getMessage());
        }
        List<String> notes = new ArrayList<>();
        notes.add("模拟数据由系统生成，未保存，仅用于演示计算");
        notes.add("按目标" + (defectCount ? "不合格率 " : "单位缺陷率 ") + targetRate.stripTrailingZeros().toPlainString()
                + "、" + (defectCount ? "样本量 " : "单位数 ") + sampleSize + " 生成");
        return new Result(result.chartType(), true, samples.size(), 2,
                headers, rows, dataRows, null, result, notes, "SIMULATED");
    }

    /** 二项随机数：P / NP 每组的缺陷数不超过样本量。 */
    private long binomial(int sampleSize, double rate, Random random) {
        long defects = 0;
        for (int i = 0; i < sampleSize; i++) {
            if (random.nextDouble() < rate) {
                defects++;
            }
        }
        return defects;
    }

    /** 泊松随机数：C / U 的缺陷数；λ 较大时用正态近似，避免循环过久。 */
    private long poisson(double lambda, Random random) {
        if (lambda <= 0) {
            return 0;
        }
        if (lambda > 30) {
            return Math.max(0, Math.round(lambda + Math.sqrt(lambda) * random.nextGaussian()));
        }
        double limit = Math.exp(-lambda);
        double product = 1.0;
        long count = 0;
        do {
            count++;
            product *= random.nextDouble();
        } while (product > limit);
        return count - 1;
    }

    /** 按分辨率取整：0.01 的分辨率出两位小数，0.5 的只到 0.5。 */
    private BigDecimal roundTo(double raw, BigDecimal resolution) {
        int scale = Math.max(0, Math.min(6, resolution.stripTrailingZeros().scale()));
        BigDecimal steps = BigDecimal.valueOf(raw).divide(resolution, 0, RoundingMode.HALF_UP);
        return steps.multiply(resolution).setScale(scale, RoundingMode.HALF_UP);
    }

    /* ------------------------------ 解析 ------------------------------ */

    private record ParsedSheet(List<String> headers, List<List<String>> raw,
                               List<ParsedRow> rows, int columnCount, List<String> notes) {
    }

    private ParsedSheet parse(MultipartFile file, boolean hasHeader) {
        String filename = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        if (filename.endsWith(".csv") || filename.endsWith(".txt")) {
            // 现场导出的数据大多先落成 CSV，Excel 能直接打开，这里一并支持
            return parseCsv(file, hasHeader);
        }
        List<String> headers = new ArrayList<>();
        List<List<String>> raw = new ArrayList<>();
        List<ParsedRow> rows = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        int columnCount = 0;
        boolean labelColumn = false;
        try (Workbook workbook = WorkbookFactory.create(file.getInputStream())) {
            Sheet sheet = workbook.getSheetAt(0);
            boolean headerRead = false;
            for (int r = sheet.getFirstRowNum(); r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                int last = row.getLastCellNum();
                if (last <= 0) {
                    continue;
                }
                List<String> texts = new ArrayList<>();
                for (int c = 0; c < last; c++) {
                    Cell cell = row.getCell(c);
                    BigDecimal value = numeric(cell);
                    texts.add(value != null ? value.stripTrailingZeros().toPlainString()
                            : cell == null ? "" : textOf(cell));
                }
                // 第一格是文本且有数字时，视为批次号列
                Cell firstCell = row.getCell(0);
                BigDecimal firstNumber = numeric(firstCell);
                boolean hasLabel = firstNumber == null && firstCell != null
                        && !textOf(firstCell).isBlank();

                if (!headerRead && hasHeader) {
                    headers.addAll(texts);
                    headerRead = true;
                    labelColumn = hasLabel;
                    continue;
                }
                if (hasLabel) {
                    labelColumn = true;
                }

                List<BigDecimal> numbers = new ArrayList<>();
                int start = hasLabel ? 1 : 0;
                for (int c = start; c < last; c++) {
                    BigDecimal value = numeric(row.getCell(c));
                    if (value != null) {
                        numbers.add(value);
                    }
                }
                if (numbers.isEmpty()) {
                    continue;
                }
                String label = hasLabel ? textOf(firstCell) : "S" + (rows.size() + 1);
                raw.add(texts);
                rows.add(new ParsedRow(label, numbers));
                columnCount = Math.max(columnCount, numbers.size());
            }
        } catch (BizException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BizException("Excel 解析失败：" + exception.getMessage());
        }
        if (headers.isEmpty()) {
            for (int i = 0; i < columnCount; i++) {
                headers.add("第 " + (i + 1) + " 列");
            }
        }
        if (labelColumn) {
            notes.add("第 1 列按批次号处理，不参与计算");
        }
        return new ParsedSheet(headers, raw, rows, columnCount, notes);
    }

    /** CSV：逗号分隔，忽略空行；第一列是文本时当批次号。 */
    private ParsedSheet parseCsv(MultipartFile file, boolean hasHeader) {
        List<String> headers = new ArrayList<>();
        List<List<String>> raw = new ArrayList<>();
        List<ParsedRow> rows = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        int columnCount = 0;
        boolean labelColumn = false;
        try {
            String content = new String(file.getBytes(), java.nio.charset.StandardCharsets.UTF_8);
            if (content.startsWith("﻿")) {
                content = content.substring(1);
            }
            String[] lines = content.split("\\r?\\n");
            boolean headerRead = false;
            for (String line : lines) {
                if (line == null || line.isBlank()) {
                    continue;
                }
                String[] cells = line.split(",", -1);
                List<String> texts = new ArrayList<>();
                for (String cell : cells) {
                    texts.add(cell.trim());
                }
                boolean hasLabel = !texts.get(0).isEmpty() && !isNumber(texts.get(0));
                if (!headerRead && hasHeader) {
                    headers.addAll(texts);
                    headerRead = true;
                    labelColumn = hasLabel;
                    continue;
                }
                if (hasLabel) {
                    labelColumn = true;
                }
                List<BigDecimal> numbers = new ArrayList<>();
                for (int c = hasLabel ? 1 : 0; c < texts.size(); c++) {
                    if (isNumber(texts.get(c))) {
                        numbers.add(new BigDecimal(texts.get(c)));
                    }
                }
                if (numbers.isEmpty()) {
                    continue;
                }
                String label = hasLabel ? texts.get(0) : "S" + (rows.size() + 1);
                raw.add(texts);
                rows.add(new ParsedRow(label, numbers));
                columnCount = Math.max(columnCount, numbers.size());
            }
        } catch (Exception exception) {
            throw new BizException("CSV 解析失败：" + exception.getMessage());
        }
        if (headers.isEmpty()) {
            for (int i = 0; i < columnCount; i++) {
                headers.add("第 " + (i + 1) + " 列");
            }
        }
        if (labelColumn) {
            notes.add("第 1 列按批次号处理，不参与计算");
        }
        return new ParsedSheet(headers, raw, rows, columnCount, notes);
    }

    private boolean isNumber(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        try {
            new BigDecimal(text.trim());
            return true;
        } catch (NumberFormatException exception) {
            return false;
        }
    }

    private String textOf(Cell cell) {
        return switch (cell.getCellType()) {
            case STRING -> cell.getStringCellValue().trim();
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case NUMERIC -> BigDecimal.valueOf(cell.getNumericCellValue())
                    .stripTrailingZeros().toPlainString();
            default -> "";
        };
    }

    private BigDecimal numeric(Cell cell) {
        if (cell == null) {
            return null;
        }
        CellType type = cell.getCellType();
        if (type == CellType.NUMERIC) {
            return BigDecimal.valueOf(cell.getNumericCellValue());
        }
        if (type == CellType.FORMULA) {
            try {
                return BigDecimal.valueOf(cell.getNumericCellValue());
            } catch (Exception ignored) {
                return null;
            }
        }
        if (type == CellType.STRING) {
            String text = cell.getStringCellValue().trim();
            if (text.isEmpty()) {
                return null;
            }
            try {
                return new BigDecimal(text);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private List<List<String>> preview(List<ParsedRow> rows) {
        List<List<String>> result = new ArrayList<>();
        for (int i = 0; i < Math.min(rows.size(), PREVIEW_ROWS); i++) {
            List<String> line = new ArrayList<>();
            line.add(rows.get(i).label());
            rows.get(i).values().forEach(value -> line.add(value.stripTrailingZeros().toPlainString()));
            result.add(line);
        }
        return result;
    }

    /** 全量计量型子组（批次号 + 全部观测值），供不落库导出报告原样带回后端。 */
    private List<List<String>> variableRows(List<ParsedRow> rows) {
        List<List<String>> result = new ArrayList<>();
        for (ParsedRow row : rows) {
            List<String> line = new ArrayList<>();
            line.add(row.label());
            row.values().forEach(value -> line.add(value.stripTrailingZeros().toPlainString()));
            result.add(line);
        }
        return result;
    }

    /** 全量计数型子组（批次号 + 不合格数 + 样本量），样本量按解析时补齐后的值。 */
    private List<List<String>> attributeRows(List<AttributeCalculator.Sample> samples) {
        List<List<String>> result = new ArrayList<>();
        for (AttributeCalculator.Sample sample : samples) {
            result.add(List.of(sample.label(), String.valueOf(sample.defects()),
                    String.valueOf(sample.sampleSize())));
        }
        return result;
    }
}
