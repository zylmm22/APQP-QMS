package com.apqp.tools.spc.export;

import com.apqp.common.exception.BizException;
import com.apqp.tools.export.ExportKit;
import com.apqp.tools.spc.AttributeCalculator;
import com.apqp.tools.spc.SpcCalculator;
import com.apqp.tools.spc.WecoRules;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFClientAnchor;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFDrawing;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;

/**
 * SPC 临时分析报告导出：<b>不落库</b>。
 *
 * <p>临时分析的结果只存在浏览器内存里，后端没有可以按 ID 查询的记录。因此前端把
 * 当前分析用的参数、原始子组、以及 ECharts 控制图截图（base64 PNG）一起 POST 过来，
 * 这里用与 {@link SpcAnalyzeService} 相同的计算器重算一遍后直接生成 xlsx 流式返回，
 * 全程不写数据库。</p>
 *
 * <p>报告抬头固定标注“未落库”，并写明数据来源：模拟演示数据要标出数据模式，
 * 上传文件要标出原文件名，避免被误当成正式 SPC 记录或审核证据。</p>
 */
@Service
@RequiredArgsConstructor
public class SpcAnalyzeExportService {

    private static final Set<String> VARIABLE_TYPES = Set.of("XBAR-R", "XBAR-S", "X-MR");
    private static final Set<String> ATTRIBUTE_TYPES = Set.of("P", "NP", "C", "U");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    /** 警示配色：与页面上的「不落库」徽章一致 */
    private static final byte[] WARN_INK = {(byte) 0xC2, (byte) 0x41, (byte) 0x0C};
    private static final byte[] WARN_BG = {(byte) 0xFF, (byte) 0xF7, (byte) 0xED};

    private final SpcCalculator calculator;
    private final AttributeCalculator attributeCalculator;

    /**
     * 前端提交的导出内容。
     *
     * @param source    UPLOAD / SIMULATED
     * @param fileName  上传文件的原文件名（UPLOAD 时必填）
     * @param pattern   模拟数据模式 IID / STRATIFY / TREND / SHIFT（SIMULATED 时填写）
     * @param rows      全量子组：[批次号, 观测值...]；计数型为 [批次号, 不合格数, 样本量]
     * @param images    控制图 ECharts 截图（data:image/png;base64,...），按主图、副图顺序
     */
    public record Request(
            String chartType,
            String source,
            String fileName,
            String pattern,
            List<String> headers,
            List<List<String>> rows,
            BigDecimal lsl,
            BigDecimal usl,
            BigDecimal cpkTarget,
            Integer sampleSize,
            BigDecimal targetRate,
            Integer ruleMask,
            List<String> images
    ) {
    }

    /** 解析后的全量数据：批次号 + 数值列。 */
    private record ParsedData(List<String> labels, List<List<BigDecimal>> values) {
        int maxColumns() {
            int max = 0;
            for (List<BigDecimal> row : values) {
                max = Math.max(max, row.size());
            }
            return max;
        }
    }

    public SpcExportService.ExportedFile export(Request request) {
        if (request == null || request.rows() == null || request.rows().size() < 2) {
            throw new BizException("没有可导出的分析数据（至少需要 2 组）");
        }
        if (request.rows().size() > 10_000) {
            throw new BizException("数据行过多（上限 10000 行），请拆分后再导出");
        }
        String type = normalizeType(request.chartType());
        boolean attribute = ATTRIBUTE_TYPES.contains(type);
        ParsedData data = parseRows(request.rows());
        if (data.labels().size() < 2) {
            throw new BizException("没有可导出的分析数据（至少需要 2 组有效数值）");
        }

        SpcCalculator.Result variable = null;
        AttributeCalculator.Result attributeResult = null;
        if (attribute) {
            attributeResult = computeAttribute(type, data, request.sampleSize(), request.targetRate());
        } else {
            variable = computeVariable(type, data, request);
        }

        byte[] bytes = toXlsx(request, type, data, variable, attributeResult);
        String filename = "SPC临时分析报告_" + LocalDateTime.now().format(FILE_STAMP) + ".xlsx";
        return new SpcExportService.ExportedFile(filename,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", bytes);
    }

    private SpcCalculator.Result computeVariable(String type, ParsedData data, Request request) {
        List<SpcCalculator.Subgroup> subgroups = new ArrayList<>();
        for (int i = 0; i < data.labels().size(); i++) {
            subgroups.add(new SpcCalculator.Subgroup(data.labels().get(i), data.values().get(i)));
        }
        try {
            return calculator.compute(type, subgroups, request.lsl(), request.usl(),
                    request.cpkTarget(), null, WecoRules.rulesOf(request.ruleMask()));
        } catch (IllegalArgumentException exception) {
            throw new BizException(exception.getMessage());
        }
    }

    private AttributeCalculator.Result computeAttribute(String type, ParsedData data,
                                                        Integer fallbackSampleSize,
                                                        BigDecimal targetRate) {
        List<AttributeCalculator.Sample> samples = new ArrayList<>();
        for (int i = 0; i < data.labels().size(); i++) {
            List<BigDecimal> row = data.values().get(i);
            BigDecimal defects = row.get(0);
            BigDecimal size = row.size() > 1
                    ? row.get(1)
                    : fallbackSampleSize == null ? null : BigDecimal.valueOf(fallbackSampleSize);
            if (size == null || size.signum() <= 0) {
                throw new BizException("计数型数据缺少样本量，请补全后再导出");
            }
            samples.add(new AttributeCalculator.Sample(data.labels().get(i),
                    defects.longValue(), size.longValue()));
        }
        try {
            return attributeCalculator.compute(type, samples, targetRate);
        } catch (IllegalArgumentException exception) {
            throw new BizException(exception.getMessage());
        }
    }

    private byte[] toXlsx(Request request, String type, ParsedData data,
                          SpcCalculator.Result variable, AttributeCalculator.Result attribute) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XSSFSheet sheet = workbook.createSheet("SPC 临时分析报告");
            boolean attributeChart = attribute != null;
            int observed = attributeChart ? 0 : Math.min(data.maxColumns(), 10);
            int columns = attributeChart ? 5 : observed + 4;
            int lastColumn = columns - 1;

            CellStyle headStyle = ExportKit.head(workbook);
            CellStyle bodyStyle = ExportKit.body(workbook);
            CellStyle keyStyle = ExportKit.keyCell(workbook);
            CellStyle sourceStyle = bannerStyle(workbook, WARN_INK, WARN_BG);
            CellStyle noticeStyle = bannerStyle(workbook, ExportKit.DANGER, null);
            int decimals = variable != null ? variable.decimals() : 4;
            CellStyle numberStyle = ExportKit.number(workbook, decimals);
            CellStyle integerStyle = ExportKit.number(workbook, 0);

            int r = 0;
            ExportKit.titleRow(sheet, r++, lastColumn, "SPC 临时分析报告（未落库，关闭页面即丢弃）");
            mergedRow(sheet, r++, lastColumn, sourceText(request), sourceStyle);
            mergedRow(sheet, r++, lastColumn,
                    "临时性质声明：本报告未写入数据库，关闭页面即丢弃，不能作为正式 SPC 记录或审核证据。",
                    noticeStyle);
            mergedRow(sheet, r++, lastColumn, "分析时间：" + LocalDateTime.now().format(STAMP), bodyStyle);

            ExportKit.sectionRow(sheet, r++, lastColumn, "一、分析参数");
            r = kv(sheet, r, "控制图类型", chartName(type), keyStyle, bodyStyle, lastColumn);
            r = kv(sheet, r, "数据来源", sourceText(request), keyStyle, bodyStyle, lastColumn);
            r = kv(sheet, r, "子组数 / 数值列",
                    data.labels().size() + " / " + (attributeChart ? 2 : data.maxColumns()),
                    keyStyle, bodyStyle, lastColumn);
            r = kv(sheet, r, "规格下限 / 上限",
                    plain(request.lsl()) + " / " + plain(request.usl()), keyStyle, bodyStyle, lastColumn);
            r = kv(sheet, r, "目标 Cpk", plain(request.cpkTarget()), keyStyle, bodyStyle, lastColumn);
            if (attributeChart) {
                r = kv(sheet, r, "固定样本量 / 目标不合格率",
                        plain(request.sampleSize()) + " / "
                                + (request.targetRate() == null ? "—"
                                : AttributeCalculator.percentText(request.targetRate())),
                        keyStyle, bodyStyle, lastColumn);
            }
            if (attributeChart) {
                r = kv(sheet, r, "判异方式", "超出控制限（计数型不适用西屋规则）",
                        keyStyle, bodyStyle, lastColumn);
            } else {
                r = kv(sheet, r, "判异规则口径", ruleMaskText(request.ruleMask()),
                        keyStyle, bodyStyle, lastColumn);
            }

            ExportKit.sectionRow(sheet, r++, lastColumn, "二、控制图参数");
            Row paramHead = sheet.createRow(r++);
            String[] paramNames = {"控制图", "中心线 CL", "控制上限 UCL", "控制下限 LCL"};
            for (int i = 0; i < paramNames.length; i++) {
                Cell cell = paramHead.createCell(i);
                cell.setCellValue(paramNames[i]);
                cell.setCellStyle(headStyle);
            }
            if (variable != null) {
                r = paramRow(sheet, r, variable.xbarChart().title(), variable.xbarChart(), bodyStyle);
                r = paramRow(sheet, r, variable.secondaryChart().title(),
                        variable.secondaryChart(), bodyStyle);
            } else {
                r = paramRow(sheet, r, attribute.chart().title(),
                        plain(attribute.chart().center()), plain(attribute.chart().ucl()),
                        plain(attribute.chart().lcl()), bodyStyle);
            }

            ExportKit.sectionRow(sheet, r++, lastColumn, "三、控制图");
            List<String> images = request.images() == null ? List.of() : request.images();
            if (images.isEmpty()) {
                r = kv(sheet, r, "说明", "未提供控制图截图，本节略过", keyStyle, bodyStyle, lastColumn);
            } else {
                r = insertImages(workbook, sheet, images, r, Math.max(lastColumn, 7));
            }

            ExportKit.sectionRow(sheet, r++, lastColumn, "四、过程能力与判定");
            if (variable != null) {
                r = kv(sheet, r, "Cp / Cpk",
                        plain(variable.cp()) + " / " + plain(variable.cpk()),
                        keyStyle, bodyStyle, lastColumn);
                r = kv(sheet, r, "Pp / Ppk",
                        plain(variable.pp()) + " / " + plain(variable.ppk()),
                        keyStyle, bodyStyle, lastColumn);
                r = kv(sheet, r, "组内 σ / 总体 σ",
                        plain(variable.sigmaWithin()) + " / " + plain(variable.sigmaOverall()),
                        keyStyle, bodyStyle, lastColumn);
                r = kv(sheet, r, "判定结论", variable.capabilityVerdict(),
                        keyStyle, bodyStyle, lastColumn);
                r = kv(sheet, r, "正态性检验",
                        variable.normality() == null ? "—" : variable.normality().verdict(),
                        keyStyle, bodyStyle, lastColumn);
                r = kv(sheet, r, "判异点数", String.valueOf(variable.violations().size()
                        + variable.secondaryViolations().size()), keyStyle, bodyStyle, lastColumn);
            } else {
                r = kv(sheet, r, "平均不合格率",
                        AttributeCalculator.percentText(attribute.averageRate()),
                        keyStyle, bodyStyle, lastColumn);
                r = kv(sheet, r, "判定结论", attribute.verdict(), keyStyle, bodyStyle, lastColumn);
                r = kv(sheet, r, "判异点数", String.valueOf(attribute.violations().size()),
                        keyStyle, bodyStyle, lastColumn);
            }

            ExportKit.sectionRow(sheet, r++, lastColumn, "五、判异与诊断");
            int issueCount = 0;
            if (variable != null) {
                for (String text : variable.diagnostics()) {
                    r = kv(sheet, r, "诊断", text, keyStyle, bodyStyle, lastColumn);
                }
                for (WecoRules.Violation item : variable.violations()) {
                    r = kv(sheet, r, "判异", rangeText(item) + "：" + item.type()
                            + "（值 " + plain(item.value()) + "）", keyStyle, bodyStyle, lastColumn);
                    issueCount++;
                }
                for (WecoRules.Violation item : variable.secondaryViolations()) {
                    r = kv(sheet, r, "副图判异", rangeText(item) + "：" + item.type()
                            + "（值 " + plain(item.value()) + "）", keyStyle, bodyStyle, lastColumn);
                    issueCount++;
                }
                if (issueCount == 0 && variable.diagnostics().isEmpty()) {
                    r = kv(sheet, r, "结论", "无判异，过程处于统计受控状态。",
                            keyStyle, bodyStyle, lastColumn);
                }
            } else {
                for (String text : attribute.diagnostics()) {
                    r = kv(sheet, r, "诊断", text, keyStyle, bodyStyle, lastColumn);
                }
                for (String text : attribute.violations()) {
                    r = kv(sheet, r, "判异", text, keyStyle, bodyStyle, lastColumn);
                }
                if (attribute.violations().isEmpty() && attribute.diagnostics().isEmpty()) {
                    r = kv(sheet, r, "结论", "无判异，过程处于统计受控状态。",
                            keyStyle, bodyStyle, lastColumn);
                }
            }

            ExportKit.sectionRow(sheet, r++, lastColumn, "六、子组明细");
            List<String> header = new ArrayList<>(List.of("序号"));
            List<String> sourceHeaders = request.headers() == null ? List.of() : request.headers();
            int expectedHeaders = attributeChart ? 3 : observed + 1;
            if (sourceHeaders.size() == expectedHeaders && !sourceHeaders.isEmpty()) {
                // 原文件带表头时沿用原列名（批次 + 观测列）
                header.addAll(sourceHeaders);
            } else {
                header.add("批次");
                if (attributeChart) {
                    header.addAll(List.of("不合格数", "样本量"));
                } else {
                    for (int i = 0; i < observed; i++) {
                        header.add("观测 " + (i + 1));
                    }
                }
            }
            header.add(attributeChart ? "不合格率 %" : "均值");
            if (!attributeChart) {
                header.add("极差");
            }
            Row headRow = sheet.createRow(r++);
            for (int i = 0; i < header.size(); i++) {
                Cell cell = headRow.createCell(i);
                cell.setCellValue(header.get(i));
                cell.setCellStyle(headStyle);
            }
            for (int i = 0; i < data.labels().size(); i++) {
                List<BigDecimal> values = data.values().get(i);
                Row line = sheet.createRow(r++);
                Cell seq = line.createCell(0);
                seq.setCellValue(i + 1);
                seq.setCellStyle(integerStyle);
                setText(line, 1, data.labels().get(i), bodyStyle);
                int column = 2;
                if (attributeChart) {
                    BigDecimal defects = values.get(0);
                    BigDecimal size = values.size() > 1 ? values.get(1)
                            : request.sampleSize() == null ? null
                            : BigDecimal.valueOf(request.sampleSize());
                    setNumber(line, column++, defects, integerStyle);
                    setNumber(line, column++, size, integerStyle);
                    BigDecimal rate = defects != null && size != null && size.signum() != 0
                            ? defects.multiply(BigDecimal.valueOf(100))
                            .divide(size, 2, RoundingMode.HALF_UP) : null;
                    setNumber(line, column, rate, numberStyle);
                } else {
                    for (int j = 0; j < observed; j++) {
                        setNumber(line, column++, j < values.size() ? values.get(j) : null, numberStyle);
                    }
                    setNumber(line, column++, mean(values), numberStyle);
                    setNumber(line, column, spread(values), numberStyle);
                }
            }

            r++;
            Row foot = sheet.createRow(r);
            Cell footCell = foot.createCell(0);
            footCell.setCellValue("本报告为临时分析结果，未写入数据库，不能作为正式 SPC 记录或审核证据 · "
                    + "APQP 质量管理系统 " + LocalDateTime.now().format(STAMP));
            footCell.setCellStyle(ExportKit.sign(workbook));
            if (lastColumn > 0) {
                sheet.addMergedRegion(new CellRangeAddress(r, r, 0, lastColumn));
            }

            for (int i = 0; i < Math.max(columns, 8); i++) {
                sheet.setColumnWidth(i, i < 2 ? 14 * 256 : 12 * 256);
            }
            ExportKit.a4(sheet, false, 0);

            workbook.write(out);
            return out.toByteArray();
        } catch (BizException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("导出 SPC 临时分析报告失败：" + exception.getMessage(), exception);
        }
    }

    /* ================================================================ 插图 */

    /**
     * 把前端 ECharts 截图按比例铺在预留区域里。
     *
     * <p>Excel 的图片锚点会拉伸到矩形，行高固定 15pt（约 20px），所以按「列宽 84px」
     * 和图片宽高比反推行数，避免控制图被纵向拉长。</p>
     *
     * @return 图片区域之后的第一行
     */
    private int insertImages(XSSFWorkbook workbook, XSSFSheet sheet, List<String> images,
                             int startRow, int lastColumn) {
        XSSFDrawing drawing = sheet.createDrawingPatriarch();
        int row = startRow;
        for (String dataUrl : images) {
            byte[] png = decodeDataUrl(dataUrl);
            if (png == null) {
                continue;
            }
            int pictureIndex = workbook.addPicture(png, Workbook.PICTURE_TYPE_PNG);
            BufferedImage image = readImage(png);
            int widthPx = image == null ? 1200 : image.getWidth();
            int heightPx = image == null ? 320 : image.getHeight();
            int chartRows = (int) Math.max(7,
                    Math.round((lastColumn + 1) * 84.0 * heightPx / widthPx / 20.0));
            XSSFClientAnchor anchor = workbook.getCreationHelper().createClientAnchor();
            anchor.setCol1(0);
            anchor.setCol2(lastColumn);
            anchor.setRow1(row);
            anchor.setRow2(row + chartRows);
            drawing.createPicture(anchor, pictureIndex);
            row += chartRows + 1;
        }
        return row;
    }

    private BufferedImage readImage(byte[] png) {
        try {
            return ImageIO.read(new ByteArrayInputStream(png));
        } catch (Exception exception) {
            return null;
        }
    }

    /** 只接受 data:image/...;base64，并限制体积，避免把异常请求体写进工作簿。 */
    private byte[] decodeDataUrl(String dataUrl) {
        if (dataUrl == null || !dataUrl.startsWith("data:image/")) {
            return null;
        }
        int comma = dataUrl.indexOf(',');
        if (comma < 0 || !dataUrl.substring(0, comma).contains("base64")) {
            return null;
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(dataUrl.substring(comma + 1));
            return bytes.length > 8 * 1024 * 1024 ? null : bytes;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /* ================================================================ 工具 */

    private ParsedData parseRows(List<List<String>> rows) {
        List<String> labels = new ArrayList<>();
        List<List<BigDecimal>> values = new ArrayList<>();
        for (List<String> row : rows) {
            if (row == null || row.isEmpty()) {
                continue;
            }
            List<BigDecimal> numbers = new ArrayList<>();
            String first = row.get(0);
            boolean hasLabel = first != null && !first.isBlank() && !isNumber(first);
            for (int i = hasLabel ? 1 : 0; i < row.size(); i++) {
                BigDecimal value = number(row.get(i));
                if (value != null) {
                    numbers.add(value);
                }
            }
            if (numbers.isEmpty()) {
                continue;
            }
            labels.add(hasLabel ? first.trim() : "S" + (labels.size() + 1));
            values.add(numbers);
        }
        return new ParsedData(labels, values);
    }

    private String sourceText(Request request) {
        if ("SIMULATED".equalsIgnoreCase(request.source())) {
            return "数据来源：模拟演示数据（数据模式：" + patternText(request.pattern())
                    + "，仅用于演示计算）";
        }
        String name = request.fileName() == null || request.fileName().isBlank()
                ? "未命名文件" : request.fileName();
        return "数据来源：实测导入文件（" + name + "）";
    }

    private String patternText(String pattern) {
        if (pattern == null) {
            return "平稳";
        }
        return switch (pattern.toUpperCase()) {
            case "STRATIFY" -> "分层";
            case "TREND" -> "趋势";
            case "SHIFT" -> "漂移";
            default -> "平稳";
        };
    }

    private String normalizeType(String chartType) {
        String type = chartType == null || chartType.isBlank()
                ? "XBAR-R" : chartType.trim().toUpperCase();
        if (!VARIABLE_TYPES.contains(type) && !ATTRIBUTE_TYPES.contains(type)) {
            throw new BizException("不支持的控制图类型：" + chartType);
        }
        return type;
    }

    private CellStyle bannerStyle(XSSFWorkbook workbook, byte[] ink, byte[] background) {
        XSSFCellStyle style = (XSSFCellStyle) ExportKit.body(workbook);
        XSSFFont font = workbook.createFont();
        font.setFontName("宋体");
        font.setFontHeightInPoints((short) 10);
        font.setBold(true);
        font.setColor(new XSSFColor(ink, null));
        style.setFont(font);
        if (background != null) {
            style.setFillForegroundColor(new XSSFColor(background, null));
            style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        }
        return style;
    }

    private void mergedRow(Sheet sheet, int rowIndex, int lastColumn, String text, CellStyle style) {
        Row row = sheet.createRow(rowIndex);
        row.setHeightInPoints(20);
        Cell cell = row.createCell(0);
        cell.setCellValue(text);
        cell.setCellStyle(style);
        if (lastColumn > 0) {
            sheet.addMergedRegion(new CellRangeAddress(rowIndex, rowIndex, 0, lastColumn));
        }
    }

    /** 键值行：键在 A 列（浅底加粗），值从 B 列起合并到 lastColumn。 */
    private int kv(Sheet sheet, int rowIndex, String key, String value,
                   CellStyle keyStyle, CellStyle valueStyle, int lastColumn) {
        Row row = sheet.createRow(rowIndex);
        Cell keyCell = row.createCell(0);
        keyCell.setCellValue(key);
        keyCell.setCellStyle(keyStyle);
        Cell valueCell = row.createCell(1);
        valueCell.setCellValue(value == null ? "—" : value);
        valueCell.setCellStyle(valueStyle);
        if (lastColumn > 1) {
            sheet.addMergedRegion(new CellRangeAddress(rowIndex, rowIndex, 1, lastColumn));
        }
        return rowIndex + 1;
    }

    private int paramRow(Sheet sheet, int rowIndex, String title, SpcCalculator.ChartSeries series,
                         CellStyle style) {
        return paramRow(sheet, rowIndex, title, plain(series.center()),
                plain(series.ucl()), plain(series.lcl()), style);
    }

    private int paramRow(Sheet sheet, int rowIndex, String title, String center,
                         String ucl, String lcl, CellStyle style) {
        Row row = sheet.createRow(rowIndex);
        Cell titleCell = row.createCell(0);
        titleCell.setCellValue(title);
        titleCell.setCellStyle(style);
        Cell centerCell = row.createCell(1);
        centerCell.setCellValue(center);
        centerCell.setCellStyle(style);
        Cell uclCell = row.createCell(2);
        uclCell.setCellValue(ucl);
        uclCell.setCellStyle(style);
        Cell lclCell = row.createCell(3);
        lclCell.setCellValue(lcl);
        lclCell.setCellStyle(style);
        return rowIndex + 1;
    }

    private void setText(Row row, int column, String value, CellStyle style) {
        Cell cell = row.createCell(column);
        cell.setCellValue(value == null ? "—" : value);
        cell.setCellStyle(style);
    }

    private void setNumber(Row row, int column, BigDecimal value, CellStyle style) {
        Cell cell = row.createCell(column);
        if (value != null) {
            cell.setCellValue(value.doubleValue());
        }
        cell.setCellStyle(style);
    }

    private BigDecimal mean(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return null;
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal value : values) {
            sum = sum.add(value);
        }
        return sum.divide(BigDecimal.valueOf(values.size()), 6, RoundingMode.HALF_UP);
    }

    private BigDecimal spread(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return null;
        }
        BigDecimal min = values.get(0);
        BigDecimal max = values.get(0);
        for (BigDecimal value : values) {
            min = min.min(value);
            max = max.max(value);
        }
        return max.subtract(min);
    }

    private String rangeText(WecoRules.Violation item) {
        int start = item.startIndex() + 1;
        int end = item.index() + 1;
        return start == end ? "第 " + end + " 点" : "第 " + start + "–" + end + " 点";
    }

    private String ruleMaskText(Integer mask) {
        Set<Integer> rules = WecoRules.rulesOf(mask);
        if (rules.size() == 8) {
            return "AIAG 八条判异规则全开";
        }
        List<String> parts = new ArrayList<>();
        for (Integer rule : rules) {
            parts.add("规则 " + rule);
        }
        return parts.isEmpty() ? "未启用任何规则" : "仅启用 " + String.join("、", parts);
    }

    private String chartName(String chartType) {
        return switch (chartType.toUpperCase()) {
            case "XBAR-R" -> "X̄-R 均值-极差控制图";
            case "XBAR-S" -> "X̄-S 均值-标准差控制图";
            case "X-MR" -> "X-MR 单值-移动极差控制图";
            case "P" -> "P 不合格品率控制图";
            case "NP" -> "NP 不合格品数控制图";
            case "C" -> "C 缺陷数控制图";
            case "U" -> "U 单位缺陷数控制图";
            default -> chartType;
        };
    }

    private String plain(Object value) {
        if (value == null) {
            return "—";
        }
        if (value instanceof BigDecimal decimal) {
            return decimal.stripTrailingZeros().toPlainString();
        }
        return String.valueOf(value);
    }

    private boolean isNumber(String text) {
        return number(text) != null;
    }

    private BigDecimal number(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(text.trim());
        } catch (NumberFormatException exception) {
            return null;
        }
    }
}
