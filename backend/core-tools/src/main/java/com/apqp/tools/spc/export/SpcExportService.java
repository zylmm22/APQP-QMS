package com.apqp.tools.spc.export;

import com.apqp.tools.export.ExportKit;
import com.apqp.tools.spc.AttributeCalculator;
import com.apqp.tools.spc.SpcCalculator;
import com.apqp.tools.spc.entity.SpcMeasurement;
import com.apqp.tools.spc.entity.SpcSubgroup;
import com.apqp.tools.spc.service.SpcService;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xddf.usermodel.chart.AxisPosition;
import org.apache.poi.xddf.usermodel.chart.ChartTypes;
import org.apache.poi.xddf.usermodel.chart.XDDFCategoryAxis;
import org.apache.poi.xddf.usermodel.chart.XDDFChartData;
import org.apache.poi.xddf.usermodel.chart.XDDFDataSource;
import org.apache.poi.xddf.usermodel.chart.XDDFDataSourcesFactory;
import org.apache.poi.xddf.usermodel.chart.XDDFLineChartData;
import org.apache.poi.xddf.usermodel.chart.XDDFNumericalDataSource;
import org.apache.poi.xddf.usermodel.chart.XDDFValueAxis;
import org.apache.poi.xssf.usermodel.XSSFChart;
import org.apache.poi.xssf.usermodel.XSSFClientAnchor;
import org.apache.poi.xssf.usermodel.XSSFDrawing;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * SPC 控制图分析报告：Word（.docx）与 Excel（.xlsx）。
 *
 * <p>两版章节与顺序完全一致，版面参数统一走 {@link ExportKit}：
 * 抬头 → 基本信息 → 控制图参数 → 控制图 → 子组数据 → 过程能力 → 判异 → 正态性 → 签署。
 * Excel 只出一张 sheet（表头一页宽、A4 纵向），不再拆成两张表。</p>
 */
@Service
@RequiredArgsConstructor
public class SpcExportService {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final SpcService spcService;
    private final ObjectMapper objectMapper;

    public record ExportedFile(String filename, String contentType, byte[] bytes) {
    }

    public ExportedFile export(Long measurementId, String format) {
        SpcMeasurement measurement = spcService.measurement(measurementId);
        List<SpcSubgroup> rows = spcService.subgroups(measurementId);
        boolean attribute = spcService.isAttribute(measurement.getChartType());
        SpcCalculator.Result variable = attribute ? null : spcService.compute(measurementId);
        AttributeCalculator.Result attributeResult = attribute ? spcService.computeAttribute(measurementId) : null;

        if ("xlsx".equalsIgnoreCase(format)) {
            return new ExportedFile(fileName(measurement, "xlsx"),
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    toXlsx(measurement, rows, variable, attributeResult));
        }
        return new ExportedFile(fileName(measurement, "docx"),
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                toDocx(measurement, rows, variable, attributeResult));
    }

    private String fileName(SpcMeasurement measurement, String ext) {
        String name = "SPC_" + measurement.getCode() + "_" + measurement.getName();
        return name.replaceAll("[\\\\/:*?\"<>|]", "-") + "." + ext;
    }

    /* ================================================================ Word */

    private byte[] toDocx(SpcMeasurement measurement, List<SpcSubgroup> rows,
                          SpcCalculator.Result variable, AttributeCalculator.Result attribute) {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ExportKit.a4Page(doc, false);

            ExportKit.body(doc, "企业名称：____________________");
            ExportKit.title(doc, "SPC 控制图分析报告");
            ExportKit.subtitle(doc, "编号：" + measurement.getCode()
                    + "    控制图：" + chartName(measurement.getChartType())
                    + "    数据子组：" + rows.size() + " 组");

            ExportKit.section(doc, "一、基本信息");
            List<String[]> info = new ArrayList<>();
            info.add(new String[]{"监控项编号", measurement.getCode(), "监控项名称", measurement.getName()});
            info.add(new String[]{"控制图类型", chartName(measurement.getChartType()),
                    "单位", nullToDash(measurement.getUnit())});
            info.add(new String[]{"规格下限 LSL", plain(measurement.getLsl()),
                    "规格上限 USL", plain(measurement.getUsl())});
            info.add(new String[]{"子组容量", String.valueOf(measurement.getSubgroupSize()),
                    "目标 Cpk", plain(measurement.getCpkTarget())});
            if (attribute != null) {
                info.add(new String[]{"目标不合格率", plain(measurement.getAttributeTarget()),
                        "平均不合格率", AttributeCalculator.percentText(attribute.averageRate())});
            }
            kvTable(doc, info);

            ExportKit.section(doc, "二、控制图参数");
            List<String[]> params = new ArrayList<>();
            params.add(new String[]{"控制图", "中心线 CL", "控制上限 UCL", "控制下限 LCL"});
            if (variable != null) {
                params.add(new String[]{variable.xbarChart().title(),
                        plain(variable.xbarChart().center()),
                        plain(variable.xbarChart().ucl()),
                        plain(variable.xbarChart().lcl())});
                params.add(new String[]{variable.secondaryChart().title(),
                        plain(variable.secondaryChart().center()),
                        plain(variable.secondaryChart().ucl()),
                        plain(variable.secondaryChart().lcl())});
            } else {
                params.add(new String[]{attribute.chart().title(),
                        plain(attribute.chart().center()),
                        plain(attribute.chart().ucl()),
                        plain(attribute.chart().lcl())});
            }
            grid(doc, params, 4, true);

            ExportKit.section(doc, "三、控制图");
            if (variable != null) {
                image(doc, SpcChartRenderer.renderMain(variable), "图 1  " + variable.xbarChart().title());
                image(doc, SpcChartRenderer.renderSecondary(variable),
                        "图 2  " + variable.secondaryChart().title());
            } else {
                image(doc, SpcChartRenderer.renderAttribute(attribute),
                        "图 1  " + attribute.chart().title());
            }

            ExportKit.section(doc, "四、子组数据");
            dataTable(doc, rows, measurement.getChartType());

            ExportKit.section(doc, "五、过程能力与判定");
            List<String[]> capability = new ArrayList<>();
            if (variable != null) {
                capability.add(new String[]{"Cp", plain(variable.cp()), "Cpk", plain(variable.cpk())});
                capability.add(new String[]{"Pp", plain(variable.pp()), "Ppk", plain(variable.ppk())});
                capability.add(new String[]{"组内 σ", plain(variable.sigmaWithin()),
                        "总体 σ", plain(variable.sigmaOverall())});
                capability.add(new String[]{"判定结论", variable.capabilityVerdict(),
                        "判异点数", String.valueOf(variable.violations().size()
                        + variable.secondaryViolations().size())});
            } else {
                capability.add(new String[]{"控制图", attribute.chart().title(),
                        "平均不合格率", AttributeCalculator.percentText(attribute.averageRate())});
                capability.add(new String[]{"判定结论", attribute.verdict(),
                        "判异点数", String.valueOf(attribute.violations().size())});
            }
            kvTable(doc, capability);

            ExportKit.section(doc, "六、判异与诊断");
            if (variable != null) {
                variable.diagnostics().forEach(text -> ExportKit.body(doc, "· " + text));
                variable.violations().forEach(item -> ExportKit.body(doc,
                        "· " + range(item) + "：" + item.type() + "（末值 " + item.value() + "）",
                        ExportKit.DANGER));
                variable.secondaryViolations().forEach(item -> ExportKit.body(doc,
                        "· " + range(item) + "：" + item.type() + "（值 " + item.value() + "）",
                        ExportKit.DANGER));
            } else {
                attribute.diagnostics().forEach(text -> ExportKit.body(doc, "· " + text));
                attribute.violations().forEach(text ->
                        ExportKit.body(doc, "· " + text, ExportKit.DANGER));
            }
            ExportKit.body(doc, "· 判异规则口径：" + ruleMaskText(measurement.getRuleMask()));
            boolean noIssues = variable != null
                    ? variable.violations().isEmpty() && variable.secondaryViolations().isEmpty()
                    && variable.diagnostics().isEmpty()
                    : attribute.violations().isEmpty() && attribute.diagnostics().isEmpty();
            if (noIssues) {
                ExportKit.body(doc, "无判异，过程处于统计受控状态。");
            }

            ExportKit.section(doc, "七、正态性检验");
            if (variable != null) {
                normalityTable(doc, variable.normality());
            } else {
                ExportKit.body(doc, "计数型控制图（P / NP / C / U）按二项 / 泊松分布建模，不做正态性检验。");
            }

            ExportKit.section(doc, "八、签署");
            grid(doc, List.of(
                    new String[]{"编制", "", "日期", ""},
                    new String[]{"审核", "", "日期", ""},
                    new String[]{"批准", "", "日期", ""}), 4, false);
            ExportKit.foot(doc, "本报告由 APQP 质量管理系统生成 · "
                    + LocalDateTime.now().format(STAMP));

            doc.write(out);
            return out.toByteArray();
        } catch (Exception exception) {
            throw new IllegalStateException("导出 SPC 报告失败：" + exception.getMessage(), exception);
        }
    }

    private void normalityTable(XWPFDocument doc, com.apqp.tools.spc.NormalityTest.Result normality) {
        List<String[]> data = new ArrayList<>();
        data.add(new String[]{"检验方法", "Anderson–Darling（参数由样本估计）"});
        data.add(new String[]{"样本量", String.valueOf(normality.sampleSize())});
        data.add(new String[]{"统计量 A²",
                Double.isNaN(normality.statistic()) ? "—"
                        : String.valueOf(normality.statistic())});
        data.add(new String[]{"p 值",
                Double.isNaN(normality.pValue()) ? "—" : String.valueOf(normality.pValue())});
        data.add(new String[]{"结论", normality.verdict()});
        kvTable(doc, data);
        if (!normality.normal()) {
            ExportKit.body(doc, "数据偏离正态时，Cp / Cpk / Pp / Ppk 与 ±1σ、±2σ 判异区间的理论依据不成立，"
                    + "结论只能作参考；建议先查明偏离原因（混批、双峰、截尾），或改用计数型控制图。",
                    ExportKit.DANGER);
        }
    }

    /** 「标签 | 值 | 标签 | 值」四列表。 */
    private void kvTable(XWPFDocument doc, List<String[]> rows) {
        XWPFTable table = ExportKit.table(doc, rows.size(), 4, true);
        for (int r = 0; r < rows.size(); r++) {
            String[] cells = rows.get(r);
            var row = table.getRow(r);
            for (int c = 0; c < 4; c++) {
                var cell = row.getCell(c);
                if (cell == null) {
                    cell = row.createCell();
                }
                // 奇数列是值（不加粗不填底），偶数列是标签
                ExportKit.cell(cell, c < cells.length ? cells[c] : "", c % 2 == 0);
            }
        }
    }

    /** 通用表格；header 为 true 时首行当表头。 */
    private void grid(XWPFDocument doc, List<String[]> rows, int columns, boolean header) {
        XWPFTable table = ExportKit.table(doc, rows.size(), columns, header);
        ExportKit.fillTable(table, rows, columns, header);
    }

    private void dataTable(XWPFDocument doc, List<SpcSubgroup> rows, String chartType) {
        boolean attribute = chartType != null && List.of("P", "NP", "C", "U")
                .contains(chartType.toUpperCase());
        List<String[]> data = new ArrayList<>();
        if (attribute) {
            data.add(new String[]{"序号", "批次", "不合格数", "样本量", "不合格率 %"});
            for (SpcSubgroup row : rows) {
                List<BigDecimal> values = values(row);
                BigDecimal count = values.isEmpty() ? null : values.get(0);
                BigDecimal size = values.size() > 1 ? values.get(1) : null;
                data.add(new String[]{String.valueOf(row.getSeq()), nullToDash(row.getBatchNo()),
                        plain(count), plain(size),
                        count == null || size == null || size.signum() == 0 ? "—"
                                : count.multiply(BigDecimal.valueOf(100))
                                .divide(size, 2, RoundingMode.HALF_UP).toPlainString()});
            }
        } else {
            int n = rows.isEmpty() ? 0 : values(rows.get(0)).size();
            if (n > 10) {
                n = 10;
            }
            List<String> header = new ArrayList<>(List.of("序号", "批次"));
            for (int i = 0; i < n; i++) {
                header.add("观测 " + (i + 1));
            }
            header.add("均值");
            header.add("极差");
            data.add(header.toArray(new String[0]));
            for (SpcSubgroup row : rows) {
                List<BigDecimal> values = values(row);
                List<String> line = new ArrayList<>();
                line.add(String.valueOf(row.getSeq()));
                line.add(nullToDash(row.getBatchNo()));
                for (int i = 0; i < n; i++) {
                    line.add(i < values.size() ? plain(values.get(i)) : "—");
                }
                line.add(plain(row.getMeanValue()));
                line.add(plain(row.getRangeValue()));
                data.add(line.toArray(new String[0]));
            }
        }
        grid(doc, data, data.isEmpty() ? 2 : data.get(0).length, true);
    }

    /** 插图：按版心宽度居中，附一行图注。 */
    private void image(XWPFDocument doc, byte[] png, String caption) {
        try {
            XWPFParagraph paragraph = doc.createParagraph();
            paragraph.setAlignment(ParagraphAlignment.CENTER);
            paragraph.setSpacingBefore(80);
            XWPFRun run = paragraph.createRun();
            int widthPt = ExportKit.WORD_CONTENT_WIDTH_PT;
            // 与 SpcChartRenderer 的画布比例一致（1200×470），否则图会被纵向拉伸
            int heightPt = (int) Math.round(widthPt * 470.0 / 1200.0);
            run.addPicture(new java.io.ByteArrayInputStream(png),
                    org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_PNG,
                    "chart.png",
                    org.apache.poi.util.Units.toEMU(widthPt),
                    org.apache.poi.util.Units.toEMU(heightPt));
            ExportKit.subtitle(doc, caption);
        } catch (Exception exception) {
            throw new IllegalStateException("控制图插入失败：" + exception.getMessage(), exception);
        }
    }

    /* ================================================================ Excel */

    /** 每张控制图在第三节占用的行数（含图注），两张图上下排列 */
    private static final int CHART_ROWS = 17;

    /**
     * 单张 sheet 的 Excel 报告：抬头 → 基本信息 → 控制图参数 → 控制图 → 子组数据 → 能力 → 判异 → 正态性 → 签署。
     *
     * <p>排版要点：第三节先按 {@link #CHART_ROWS} 行预留图区，图表锚在预留区里，
     * 子组数据写在第四节 —— 上一版在数据写完后才建图、锚点取「最后一行 + 1」，
     * 结果控制图永远落在「四、子组数据」下方，看起来像第四节的附属物。</p>
     *
     * <p>图的数据源放在隐藏 sheet「控制图数据」：批次号、均值、极差（公式引用主表）与
     * 六条控制限常量。主表因此只保留「序号 / 批次 / 观测 1..n / 均值 / 极差」，
     * A4 纵向一页宽才看得清；观测值一改，均值与极差重算、两张图跟着变。</p>
     */
    private byte[] toXlsx(SpcMeasurement measurement, List<SpcSubgroup> rows,
                          SpcCalculator.Result variable, AttributeCalculator.Result attribute) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XSSFSheet sheet = workbook.createSheet("SPC 报告");
            boolean isAttribute = attribute != null;
            int decimals = decimalsOf(measurement);
            CellStyle headStyle = ExportKit.head(workbook);
            CellStyle bodyStyle = ExportKit.body(workbook);
            CellStyle keyStyle = ExportKit.keyCell(workbook);
            CellStyle numberStyle = ExportKit.number(workbook, decimals);

            int observed = isAttribute ? 0
                    : Math.min(values(rows.isEmpty() ? null : rows.get(0)).size(), 10);
            int columns = isAttribute ? 5 : observed + 4;
            int charts = isAttribute || variable == null ? 1 : 2;

            int r = 0;
            ExportKit.titleRow(sheet, r++, columns - 1, "SPC 控制图分析报告");
            sheet.createRow(r++).createCell(0)
                    .setCellValue("编号：" + measurement.getCode()
                            + "    控制图：" + chartName(measurement.getChartType())
                            + "    数据子组：" + rows.size() + " 组");

            ExportKit.sectionRow(sheet, r++, columns - 1, "一、基本信息");
            r = kv(sheet, r, "监控项编号", measurement.getCode(), keyStyle, bodyStyle, columns - 1);
            r = kv(sheet, r, "监控项名称", measurement.getName(), keyStyle, bodyStyle, columns - 1);
            r = kv(sheet, r, "控制图类型", chartName(measurement.getChartType()), keyStyle, bodyStyle, columns - 1);
            r = kv(sheet, r, "规格下限 / 上限",
                    plain(measurement.getLsl()) + " / " + plain(measurement.getUsl()), keyStyle, bodyStyle, columns - 1);
            r = kv(sheet, r, "子组容量 / 目标 Cpk",
                    measurement.getSubgroupSize() + " / " + plain(measurement.getCpkTarget()),
                    keyStyle, bodyStyle, columns - 1);

            ExportKit.sectionRow(sheet, r++, columns - 1, "二、控制图参数");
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

            ExportKit.sectionRow(sheet, r++, columns - 1, "三、控制图");
            int chartRow = r;
            // 图区先占住：否则「四、子组数据」会顶上来，图又跑到它下面
            r += CHART_ROWS * charts;

            ExportKit.sectionRow(sheet, r++, columns - 1, "四、子组数据");
            List<String> header = new ArrayList<>(List.of("序号", "批次"));
            if (isAttribute) {
                header.addAll(List.of("不合格数", "样本量", "不合格率 %"));
            } else {
                for (int i = 0; i < observed; i++) {
                    header.add("观测 " + (i + 1));
                }
                header.addAll(List.of("均值", "极差"));
            }
            Row headRow = sheet.createRow(r++);
            for (int i = 0; i < header.size(); i++) {
                Cell cell = headRow.createCell(i);
                cell.setCellValue(header.get(i));
                cell.setCellStyle(headStyle);
            }
            int firstDataRow = r;
            for (SpcSubgroup row : rows) {
                Row line = sheet.createRow(r++);
                Cell seqCell = line.createCell(0);
                seqCell.setCellValue(row.getSeq());
                seqCell.setCellStyle(bodyStyle);
                setText(line, 1, nullToDash(row.getBatchNo()), bodyStyle);
                List<BigDecimal> values = values(row);
                if (isAttribute) {
                    BigDecimal count = values.isEmpty() ? null : values.get(0);
                    BigDecimal size = values.size() > 1 ? values.get(1) : null;
                    Cell countCell = line.createCell(2);
                    countCell.setCellValue(count == null ? 0 : count.doubleValue());
                    countCell.setCellStyle(numberStyle);
                    Cell sizeCell = line.createCell(3);
                    sizeCell.setCellValue(size == null ? 0 : size.doubleValue());
                    sizeCell.setCellStyle(numberStyle);
                    Cell rateCell = line.createCell(4);
                    rateCell.setCellFormula("IF(D" + r + "=0,0,C" + r + "*100/D" + r + ")");
                    rateCell.setCellStyle(numberStyle);
                } else {
                    for (int j = 0; j < observed; j++) {
                        Cell cell = line.createCell(2 + j);
                        cell.setCellValue(j < values.size() ? values.get(j).doubleValue() : 0);
                        cell.setCellStyle(numberStyle);
                    }
                    String range = excelColumn(2) + r + ":" + excelColumn(1 + observed) + r;
                    Cell meanCell = line.createCell(2 + observed);
                    meanCell.setCellFormula("AVERAGE(" + range + ")");
                    meanCell.setCellStyle(numberStyle);
                    Cell rangeCell = line.createCell(3 + observed);
                    rangeCell.setCellFormula("MAX(" + range + ")-MIN(" + range + ")");
                    rangeCell.setCellStyle(numberStyle);
                }
            }
            int lastDataRow = r - 1;

            ExportKit.sectionRow(sheet, r++, columns - 1, "五、过程能力与判定");
            if (variable != null) {
                r = kv(sheet, r, "Cp / Cpk",
                        plain(variable.cp()) + " / " + plain(variable.cpk()), keyStyle, bodyStyle, columns - 1);
                r = kv(sheet, r, "Pp / Ppk",
                        plain(variable.pp()) + " / " + plain(variable.ppk()), keyStyle, bodyStyle, columns - 1);
                r = kv(sheet, r, "组内 σ / 总体 σ",
                        plain(variable.sigmaWithin()) + " / " + plain(variable.sigmaOverall()),
                        keyStyle, bodyStyle, columns - 1);
                r = kv(sheet, r, "判定结论", variable.capabilityVerdict(), keyStyle, bodyStyle, columns - 1);
            } else {
                r = kv(sheet, r, "平均不合格率", AttributeCalculator.percentText(attribute.averageRate()), keyStyle, bodyStyle, columns - 1);
                r = kv(sheet, r, "判定结论", attribute.verdict(), keyStyle, bodyStyle, columns - 1);
            }

            ExportKit.sectionRow(sheet, r++, columns - 1, "六、判异与诊断");
            if (variable != null) {
                for (String text : variable.diagnostics()) {
                    r = kv(sheet, r, "诊断", text, keyStyle, bodyStyle, columns - 1);
                }
                for (var item : variable.violations()) {
                    r = kv(sheet, r, "判异", range(item) + "：" + item.type(), keyStyle, bodyStyle, columns - 1);
                }
                for (var item : variable.secondaryViolations()) {
                    r = kv(sheet, r, "副图判异",
                            range(item) + "：" + item.type(), keyStyle, bodyStyle, columns - 1);
                }
            } else {
                for (String text : attribute.diagnostics()) {
                    r = kv(sheet, r, "诊断", text, keyStyle, bodyStyle, columns - 1);
                }
                for (String text : attribute.violations()) {
                    r = kv(sheet, r, "判异", text, keyStyle, bodyStyle, columns - 1);
                }
            }
            r = kv(sheet, r, "判异规则口径", ruleMaskText(measurement.getRuleMask()),
                    keyStyle, bodyStyle, columns - 1);

            ExportKit.sectionRow(sheet, r++, columns - 1, "七、正态性检验");
            if (variable != null) {
                var normality = variable.normality();
                r = kv(sheet, r, "检验方法", "Anderson–Darling（参数由样本估计）", keyStyle, bodyStyle, columns - 1);
                r = kv(sheet, r, "样本量", String.valueOf(normality.sampleSize()), keyStyle, bodyStyle, columns - 1);
                r = kv(sheet, r, "统计量 A² / p 值",
                        (Double.isNaN(normality.statistic()) ? "—" : String.valueOf(normality.statistic()))
                                + " / " + (Double.isNaN(normality.pValue()) ? "—"
                                : String.valueOf(normality.pValue())), keyStyle, bodyStyle, columns - 1);
                r = kv(sheet, r, "结论", normality.verdict(), keyStyle, bodyStyle, columns - 1);
            } else {
                r = kv(sheet, r, "结论", "计数型控制图不做正态性检验", keyStyle, bodyStyle, columns - 1);
            }

            ExportKit.sectionRow(sheet, r++, columns - 1, "八、签署");
            Row sign = sheet.createRow(r);
            Cell signCell = sign.createCell(0);
            signCell.setCellValue("编制：__________    审核：__________    批准：__________    日期：__________");
            signCell.setCellStyle(ExportKit.sign(workbook));

            // 图的数据源与图本身：主表数据已落定，引用「控制图数据」的公式单元格
            XSSFSheet data = buildChartDataSheet(workbook, sheet, rows, variable, attribute,
                    observed, isAttribute, firstDataRow, numberStyle);
            addCharts(workbook, sheet, data, rows.size(), variable, attribute, chartRow);

            for (int i = 0; i < Math.max(columns, 8); i++) {
                sheet.setColumnWidth(i, i < 2 ? 14 * 256 : 12 * 256);
            }
            ExportKit.a4(sheet, false, 0);

            workbook.write(out);
            return out.toByteArray();
        } catch (Exception exception) {
            throw new IllegalStateException("导出 SPC 报告失败：" + exception.getMessage(), exception);
        }
    }

    /**
     * 隐藏 sheet「控制图数据」：图表的数据源。
     *
     * <p>公式引用主表（改一个观测值，均值/极差重算，图跟着变），同时写入缓存值 ——
     * 有些阅读器不重算公式、只认缓存值，不写缓存它只会画出空白。</p>
     *
     * <p>列：A 批次 / B 主图值 / C 副图值 / D–F 主图 UCL·CL·LCL / G–I 副图 UCL·CL·LCL。</p>
     */
    private XSSFSheet buildChartDataSheet(XSSFWorkbook workbook, XSSFSheet main,
                                          List<SpcSubgroup> rows,
                                          SpcCalculator.Result variable,
                                          AttributeCalculator.Result attribute,
                                          int observed, boolean isAttribute,
                                          int firstDataRow, CellStyle numberStyle) {
        XSSFSheet data = workbook.createSheet("控制图数据");
        String[] header = {"批次", "主图值", "副图值", "主图 UCL", "主图 CL", "主图 LCL",
                "副图 UCL", "副图 CL", "副图 LCL"};
        Row head = data.createRow(0);
        CellStyle headStyle = ExportKit.head(workbook);
        for (int i = 0; i < header.length; i++) {
            Cell cell = head.createCell(i);
            cell.setCellValue(header[i]);
            cell.setCellStyle(headStyle);
        }
        CellStyle textStyle = ExportKit.body(workbook);
        String sheetRef = "'" + main.getSheetName() + "'!";

        for (int i = 0; i < rows.size(); i++) {
            int mainRow = firstDataRow + i + 1; // Excel 行号从 1 起
            Row line = data.createRow(i + 1);
            setText(line, 0, nullToDash(rows.get(i).getBatchNo()), textStyle);

            if (isAttribute) {
                Cell rate = line.createCell(1);
                rate.setCellFormula(sheetRef + "E" + mainRow);
                rate.setCellStyle(numberStyle);
                List<BigDecimal> values = values(rows.get(i));
                BigDecimal cached = values.size() > 1 && values.get(1).signum() > 0
                        ? values.get(0).multiply(BigDecimal.valueOf(100))
                        .divide(values.get(1), 6, RoundingMode.HALF_UP)
                        : BigDecimal.ZERO;
                rate.setCellValue(cached.doubleValue());
                line.createCell(2).setCellStyle(numberStyle);
                setNumeric(line, 3, attribute.chart().ucl(), numberStyle);
                setNumeric(line, 4, attribute.chart().center(), numberStyle);
                setNumeric(line, 5, attribute.chart().lcl(), numberStyle);
                setNumeric(line, 6, null, numberStyle);
                setNumeric(line, 7, null, numberStyle);
                setNumeric(line, 8, null, numberStyle);
            } else {
                Cell mean = line.createCell(1);
                mean.setCellFormula(sheetRef + excelColumn(2 + observed) + mainRow);
                mean.setCellStyle(numberStyle);
                BigDecimal meanValue = rows.get(i).getMeanValue();
                if (meanValue != null) {
                    mean.setCellValue(meanValue.doubleValue());
                }
                Cell secondary = line.createCell(2);
                secondary.setCellStyle(numberStyle);
                if (variable != null) {
                    secondary.setCellFormula(sheetRef + excelColumn(3 + observed) + mainRow);
                    SpcCalculator.Point point = variable.secondaryChart().points().get(i);
                    // X-MR 的第一个移动极差没有值：留空，否则图上会画到 0
                    if (point.value() != null) {
                        secondary.setCellValue(point.value().doubleValue());
                    }
                    SpcCalculator.ChartSeries prim = variable.xbarChart();
                    SpcCalculator.ChartSeries sec = variable.secondaryChart();
                    setNumeric(line, 3, prim.ucl(), numberStyle);
                    setNumeric(line, 4, prim.center(), numberStyle);
                    setNumeric(line, 5, prim.lcl(), numberStyle);
                    setNumeric(line, 6, sec.ucl(), numberStyle);
                    setNumeric(line, 7, sec.center(), numberStyle);
                    setNumeric(line, 8, sec.lcl(), numberStyle);
                } else {
                    for (int c = 3; c < 9; c++) {
                        setNumeric(line, c, null, numberStyle);
                    }
                }
            }
        }
        data.setColumnWidth(0, 12 * 256);
        for (int i = 1; i < 9; i++) {
            data.setColumnWidth(i, 11 * 256);
        }
        workbook.setSheetHidden(workbook.getSheetIndex(data), true);
        return data;
    }

    /**
     * 第三节的图：主图 + 副图上下排列；计数型只有一张。
     *
     * <p>样式：主序列蓝实线带圆点，UCL/LCL 红虚线无标记，CL 绿实线无标记；
     * 图例置底、关闭平滑，和页面上 ECharts 的观感保持一致。</p>
     */
    private void addCharts(XSSFWorkbook workbook, XSSFSheet sheet, XSSFSheet data, int count,
                           SpcCalculator.Result variable, AttributeCalculator.Result attribute,
                           int primaryRow) {
        if (count <= 0) {
            return;
        }
        XSSFDrawing drawing = sheet.createDrawingPatriarch();
        if (attribute != null) {
            addLineChart(workbook, drawing, data, count, primaryRow, attribute.chart().title(),
                    new String[]{"不合格率 %", "UCL", "CL", "LCL"});
            return;
        }
        if (variable == null) {
            return;
        }
        addLineChart(workbook, drawing, data, count, primaryRow, variable.xbarChart().title(),
                new String[]{variable.xbarChart().title(), "UCL", "CL", "LCL"});
        addLineChart(workbook, drawing, data, count, primaryRow + CHART_ROWS,
                variable.secondaryChart().title(),
                new String[]{variable.secondaryChart().title(), "UCL", "CL", "LCL"});
    }

    /**
     * 一张折线控制图：4 条系列（值 / UCL / CL / LCL）。
     *
     * @param names 系列名，第 0 条是数据线，其余按 UCL、CL、LCL 排列
     */
    private void addLineChart(XSSFWorkbook workbook, XSSFDrawing drawing, XSSFSheet data,
                              int count, int anchorRow, String title, String[] names) {
        XSSFClientAnchor anchor = workbook.getCreationHelper().createClientAnchor();
        anchor.setCol1(0);
        anchor.setRow1(anchorRow);
        anchor.setCol2(8);
        anchor.setRow2(anchorRow + CHART_ROWS - 1);

        XSSFChart chart = drawing.createChart(anchor);
        chart.setTitleText(title);
        chart.setTitleOverlay(false);
        org.apache.poi.xddf.usermodel.chart.XDDFChartLegend legend = chart.getOrAddLegend();
        legend.setPosition(org.apache.poi.xddf.usermodel.chart.LegendPosition.BOTTOM);
        legend.setOverlay(false);

        XDDFCategoryAxis bottom = chart.createCategoryAxis(AxisPosition.BOTTOM);
        XDDFValueAxis left = chart.createValueAxis(AxisPosition.LEFT);
        left.setCrosses(org.apache.poi.xddf.usermodel.chart.AxisCrosses.MIN);
        left.setMajorTickMark(org.apache.poi.xddf.usermodel.chart.AxisTickMark.OUT);

        XDDFDataSource<String> categories = XDDFDataSourcesFactory.fromStringCellRange(
                data, new CellRangeAddress(1, count, 0, 0));
        XDDFChartData chartData = chart.createData(ChartTypes.LINE, bottom, left);

        for (int i = 0; i < names.length; i++) {
            XDDFNumericalDataSource<Double> source = XDDFDataSourcesFactory.fromNumericCellRange(
                    data, new CellRangeAddress(1, count, i + 1, i + 1));
            XDDFChartData.Series series = chartData.addSeries(categories, source);
            series.setTitle(names[i], null);
            XDDFLineChartData.Series line = (XDDFLineChartData.Series) series;
            line.setSmooth(false);
            if (i == 0) {
                // 不设 markerSize：poi-ooxml-lite 的精简 schema 缺 ST_MarkerSize，
                // 调用它会在运行时抛 SchemaTypeLoaderException。默认尺寸已经够看。
                line.setMarkerStyle(org.apache.poi.xddf.usermodel.chart.MarkerStyle.CIRCLE);
                styleLine(line, BLUE, 2.0, false);
            } else if (i == 2) {
                line.setMarkerStyle(org.apache.poi.xddf.usermodel.chart.MarkerStyle.NONE);
                styleLine(line, GREEN, 1.5, false);
            } else {
                line.setMarkerStyle(org.apache.poi.xddf.usermodel.chart.MarkerStyle.NONE);
                styleLine(line, RED, 1.25, true);
            }
        }
        chart.plot(chartData);
    }

    private static final java.awt.Color BLUE = java.awt.Color.decode("#2563EB");
    private static final java.awt.Color GREEN = java.awt.Color.decode("#16A34A");
    private static final java.awt.Color RED = java.awt.Color.decode("#DC2626");

    /** 线型：颜色 + 线宽 + 是否虚线。不依赖工作簿主题色，换主题也不跑色。 */
    private void styleLine(XDDFLineChartData.Series series, java.awt.Color color,
                           double width, boolean dashed) {
        org.apache.poi.xddf.usermodel.XDDFSolidFillProperties fill =
                new org.apache.poi.xddf.usermodel.XDDFSolidFillProperties();
        fill.setColor(org.apache.poi.xddf.usermodel.XDDFColor.from(new byte[]{
                (byte) color.getRed(), (byte) color.getGreen(), (byte) color.getBlue()}));
        org.apache.poi.xddf.usermodel.XDDFLineProperties line =
                new org.apache.poi.xddf.usermodel.XDDFLineProperties();
        line.setWidth(width);
        line.setFillProperties(fill);
        if (dashed) {
            line.setPresetDash(new org.apache.poi.xddf.usermodel.XDDFPresetLineDash(
                    org.apache.poi.xddf.usermodel.PresetLineDash.DASH));
        }
        org.apache.poi.xddf.usermodel.XDDFShapeProperties properties =
                new org.apache.poi.xddf.usermodel.XDDFShapeProperties();
        properties.setLineProperties(line);
        series.setShapeProperties(properties);
    }

    /** 判异规则口径：报告里写清楚这一版用的是哪几条规则。 */
    private String ruleMaskText(Integer mask) {
        java.util.Set<Integer> rules = com.apqp.tools.spc.WecoRules.rulesOf(mask);
        if (rules.size() == 8) {
            return "AIAG 八条判异规则全开";
        }
        List<String> parts = new ArrayList<>();
        for (Integer rule : rules) {
            parts.add("规则 " + rule);
        }
        return parts.isEmpty() ? "未启用任何规则" : "仅启用 " + String.join("、", parts);
    }


    /* ================================================================ 工具 */

    /** 控制图参数行：图名 + CL/UCL/LCL */
    private int paramRow(Sheet sheet, int rowIndex, String title,
                         com.apqp.tools.spc.SpcCalculator.ChartSeries series,
                         CellStyle textStyle) {
        return paramRow(sheet, rowIndex, title, plain(series.center()),
                plain(series.ucl()), plain(series.lcl()), textStyle);
    }

    private int paramRow(Sheet sheet, int rowIndex, String title, String center,
                         String ucl, String lcl, CellStyle textStyle) {
        Row row = sheet.createRow(rowIndex);
        Cell titleCell = row.createCell(0);
        titleCell.setCellValue(title);
        titleCell.setCellStyle(textStyle);
        Cell centerCell = row.createCell(1);
        centerCell.setCellValue(center);
        centerCell.setCellStyle(textStyle);
        Cell uclCell = row.createCell(2);
        uclCell.setCellValue(ucl);
        uclCell.setCellStyle(textStyle);
        Cell lclCell = row.createCell(3);
        lclCell.setCellValue(lcl);
        lclCell.setCellStyle(textStyle);
        return rowIndex + 1;
    }

    private void setText(Row row, int column, String value, CellStyle style) {
        Cell cell = row.createCell(column);
        cell.setCellValue(value == null ? "—" : value);
        cell.setCellStyle(style);
    }

    private void setNumeric(Row row, int column, BigDecimal value, CellStyle style) {
        Cell cell = row.createCell(column);
        if (value != null) {
            cell.setCellValue(value.doubleValue());
        }
        cell.setCellStyle(style);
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

    private int decimalsOf(SpcMeasurement measurement) {
        if (measurement.getDecimalPlaces() != null) {
            return Math.max(0, Math.min(6, measurement.getDecimalPlaces()));
        }
        if (measurement.getResolution() != null && measurement.getResolution().signum() > 0) {
            return Math.max(0, Math.min(6, measurement.getResolution().stripTrailingZeros().scale()));
        }
        return 4;
    }

    private String excelColumn(int index) {
        StringBuilder sb = new StringBuilder();
        int value = index;
        while (value >= 0) {
            sb.insert(0, (char) ('A' + value % 26));
            value = value / 26 - 1;
        }
        return sb.toString();
    }

    /** 单点规则写「第 N 点」，连续规则写「第 a–b 点」 */
    private String range(com.apqp.tools.spc.WecoRules.Violation item) {
        int start = item.startIndex() + 1;
        int end = item.index() + 1;
        return start == end ? "第 " + end + " 点" : "第 " + start + "–" + end + " 点";
    }

    private String chartName(String chartType) {
        if (chartType == null) {
            return "—";
        }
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

    private String nullToDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    private List<BigDecimal> values(SpcSubgroup row) {
        if (row == null || row.getValuesJson() == null) {
            return List.of();
        }
        try {
            return objectMapper.readValue(row.getValuesJson(), new TypeReference<List<BigDecimal>>() {
            });
        } catch (Exception exception) {
            throw new IllegalStateException("子组数据解析失败", exception);
        }
    }
}
