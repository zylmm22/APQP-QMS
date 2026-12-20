package com.apqp.tools.msa.export;

import com.apqp.common.exception.BizException;
import com.apqp.tools.msa.entity.MsaPlan;
import com.apqp.tools.msa.mapper.MsaPlanMapper;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.spc.entity.MsaStudy;
import com.apqp.tools.spc.export.SpcExportService;
import com.apqp.tools.spc.service.MsaService;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBody;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageSz;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * MSA 导出：GR&amp;R 研究报告 + 公司级 MSA 计划（含 1–12 月打点矩阵）。
 *
 * <p>Word 与 Excel 的章节顺序保持一致：抬头 → 基本信息 → 结果 → 统计图 → 结论 → 签署。
 * Word 嵌 PNG 图；Excel 写真实数值与公式，并嵌入数据明细供手工复核。</p>
 */
@Service
@RequiredArgsConstructor
public class MsaExportService {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final MsaService msaService;
    private final MsaPlanMapper planMapper;
    private final ProjectAccessService projectAccessService;
    private final ObjectMapper objectMapper;

    /* ============================================================ 研究报告 */

    public SpcExportService.ExportedFile exportStudy(Long studyId, String format) {
        MsaStudy study = msaService.study(studyId);
        List<List<List<BigDecimal>>> data = parseData(study.getDataJson());
        if ("xlsx".equalsIgnoreCase(format)) {
            return new SpcExportService.ExportedFile(
                    name("GRR_" + study.getCode(), "xlsx"),
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    studyXlsx(study, data));
        }
        return new SpcExportService.ExportedFile(
                name("GRR_" + study.getCode(), "docx"),
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                studyDocx(study, data));
    }

    private byte[] studyDocx(MsaStudy study, List<List<List<BigDecimal>>> data) {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            com.apqp.tools.export.ExportKit.a4Page(doc, false);
            paragraph(doc, "企业名称：____________________", 9, false, ParagraphAlignment.LEFT, "909090");
            paragraph(doc, "测量系统分析（GR&R）报告", 18, true, ParagraphAlignment.CENTER, null);
            paragraph(doc, "编号：" + study.getCode() + "    方法：" + methodName(study.getGrrMethod())
                            + "    研究日期：" + (study.getStudiedAt() == null ? "—"
                            : study.getStudiedAt().format(STAMP)),
                    9, false, ParagraphAlignment.CENTER, "606060");

            paragraph(doc, "一、基本信息", 12, true, ParagraphAlignment.LEFT, null);
            table(doc, List.of(
                    new String[]{"量具名称", nullToDash(study.getGaugeName()), "量具编号", nullToDash(study.getGaugeCode())},
                    new String[]{"测量特性", nullToDash(study.getCharName()), "公差", plain(study.getTolerance())},
                    new String[]{"零件数 × 评价人 × 次数", study.getParts() + " × " + study.getOperators()
                            + " × " + study.getTrials(), "分析方法", methodName(study.getGrrMethod())}
            ), 4, false);

            paragraph(doc, "二、分析结果", 12, true, ParagraphAlignment.LEFT, null);
            table(doc, List.of(
                    new String[]{"EV 重复性", plain(study.getEvValue()), "%EV", pct(study.getPctEv())},
                    new String[]{"AV 再现性", plain(study.getAvValue()), "%AV", pct(study.getPctAv())},
                    new String[]{"GRR", plain(study.getGrrValue()), "%GRR", pct(study.getPctGrr())},
                    new String[]{"PV 零件变差", plain(study.getPvValue()), "%PV", pvPct(study)},
                    new String[]{"TV 总变差", plain(study.getTvValue()), "%公差", pct(study.getPctTol())},
                    new String[]{"可区分类别数 ndc", String.valueOf(study.getNdc()), "%综合",
                            pct(study.getPctOverall())},
                    new String[]{"判定", nullToDash(study.getJudgment()), "", ""}
            ), 4, false);
            paragraph(doc, "%综合 = max(%GRR, %公差)：按「占过程变差」与「占公差」两条口径取更严者，判定以它为准。",
                    9, false, ParagraphAlignment.LEFT, "808080");

            paragraph(doc, "三、统计图", 12, true, ParagraphAlignment.LEFT, null);
            for (var chart : chartImages(study, data)) {
                embed(doc, chart.png(), com.apqp.tools.export.ExportKit.WORD_CONTENT_WIDTH_PT);
                paragraph(doc, chart.caption(), 9, false, ParagraphAlignment.CENTER, "606060");
            }

            paragraph(doc, "四、结论与建议", 12, true, ParagraphAlignment.LEFT, null);
            paragraph(doc, "判定：" + nullToDash(study.getJudgment()), 10, true,
                    ParagraphAlignment.LEFT, null);
            paragraph(doc, nullToDash(study.getJudgmentReason()), 9, false,
                    ParagraphAlignment.LEFT, "505050");
            paragraph(doc, "%综合 <10% 接受；10%–30% 条件接受（需书面批准）；>30% 不接受；ndc <5 视为不足以用于过程控制。",
                    9, false, ParagraphAlignment.LEFT, "808080");

            paragraph(doc, "五、签署", 12, true, ParagraphAlignment.LEFT, null);
            table(doc, List.of(
                    new String[]{"拟制", "", "日期", ""},
                    new String[]{"审核", "", "日期", ""},
                    new String[]{"批准", "", "日期", ""}
            ), 4, false);
            paragraph(doc, "本报告由 APQP 质量管理系统生成 · " + LocalDateTime.now().format(STAMP),
                    8, false, ParagraphAlignment.RIGHT, "909090");
            doc.write(out);
            return out.toByteArray();
        } catch (Exception exception) {
            throw new IllegalStateException("导出 GR&R 报告失败：" + exception.getMessage(), exception);
        }
    }

    private byte[] studyXlsx(MsaStudy study, List<List<List<BigDecimal>>> data) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle head = com.apqp.tools.export.ExportKit.head(workbook);
            CellStyle plain = com.apqp.tools.export.ExportKit.body(workbook);
            Sheet summary = workbook.createSheet("报告");
            Sheet sheet = workbook.createSheet("测量数据");

            int r = 0;
            r = kv(summary, r, "研究编号", study.getCode(), head, plain);
            r = kv(summary, r, "量具", nullToDash(study.getGaugeCode()) + " " + nullToDash(study.getGaugeName()), head, plain);
            r = kv(summary, r, "测量特性", nullToDash(study.getCharName()), head, plain);
            r = kv(summary, r, "公差", plain(study.getTolerance()), head, plain);
            r = kv(summary, r, "分析规格", study.getParts() + " 零件 × " + study.getOperators()
                    + " 评价人 × " + study.getTrials() + " 次", head, plain);
            r = kv(summary, r, "EV / AV", plain(study.getEvValue()) + " / " + plain(study.getAvValue()), head, plain);
            r = kv(summary, r, "GRR / PV / TV", plain(study.getGrrValue()) + " / "
                    + plain(study.getPvValue()) + " / " + plain(study.getTvValue()), head, plain);
            r = kv(summary, r, "%EV / %AV / %GRR", pct(study.getPctEv()) + " / "
                    + pct(study.getPctAv()) + " / " + pct(study.getPctGrr()), head, plain);
            r = kv(summary, r, "%公差", pct(study.getPctTol()), head, plain);
            r = kv(summary, r, "%综合", pct(study.getPctOverall()), head, plain);
            r = kv(summary, r, "判定口径", "%综合 = max(%GRR, %公差)：占过程变差与占公差两条口径取更严者", head, plain);
            r = kv(summary, r, "ndc", String.valueOf(study.getNdc()), head, plain);
            r = kv(summary, r, "判定", nullToDash(study.getJudgment()), head, plain);
            r = kv(summary, r, "判定说明", nullToDash(study.getJudgmentReason()), head, plain);
            r += 2;
            Row sign = summary.createRow(r);
            sign.createCell(0).setCellValue("拟制：________  审核：________  批准：________  日期：________");
            summary.setColumnWidth(0, 22 * 256);
            summary.setColumnWidth(1, 62 * 256);

            // 测量数据：按「评价人 × 次数」逐行，零件为列；均值/极差走公式，便于手工复核
            Row head1 = sheet.createRow(0);
            head1.createCell(0).setCellValue("评价人");
            head1.createCell(1).setCellValue("次数");
            int parts = study.getParts() == null ? 0 : study.getParts();
            for (int p = 0; p < parts; p++) {
                head1.createCell(2 + p).setCellValue("零件 " + (p + 1));
            }
            head1.createCell(2 + parts).setCellValue("均值");
            head1.createCell(3 + parts).setCellValue("极差");
            for (int c = 0; c <= 3 + parts; c++) {
                head1.getCell(c).setCellStyle(head);
            }
            int rowIndex = 1;
            for (int o = 0; o < data.size(); o++) {
                for (int t = 0; t < data.get(o).size(); t++) {
                    Row row = sheet.createRow(rowIndex);
                    row.createCell(0).setCellValue("评价人 " + (o + 1));
                    row.createCell(1).setCellValue(t + 1);
                    for (int p = 0; p < parts; p++) {
                        row.createCell(2 + p).setCellValue(data.get(o).get(t).get(p).doubleValue());
                    }
                    String range = col(2) + (rowIndex + 1) + ":" + col(1 + parts) + (rowIndex + 1);
                    row.createCell(2 + parts).setCellFormula("AVERAGE(" + range + ")");
                    row.createCell(3 + parts).setCellFormula("MAX(" + range + ")-MIN(" + range + ")");
                    rowIndex++;
                }
            }
            sheet.createFreezePane(2, 1);
            sheet.setColumnWidth(0, 14 * 256);
            sheet.setColumnWidth(1, 8 * 256);

            com.apqp.tools.export.ExportKit.a4(summary, false, 0);
            com.apqp.tools.export.ExportKit.a4(sheet, false, 1);
            workbook.write(out);
            return out.toByteArray();
        } catch (Exception exception) {
            throw new IllegalStateException("导出 GR&R 报告失败：" + exception.getMessage(), exception);
        }
    }

    /* ========================================================== MSA 计划 */

    public SpcExportService.ExportedFile exportPlans(String format) {
        // 与列表接口同一数据范围：公司级计划 + 当前用户可见项目的计划
        Set<Long> visible = projectAccessService.visibleProjectIds();
        var query = Wrappers.<MsaPlan>lambdaQuery();
        if (visible != null) {
            query.and(wrapper -> wrapper.isNull(MsaPlan::getProjectId)
                    .or().in(MsaPlan::getProjectId, visible));
        }
        List<MsaPlan> plans = planMapper.selectList(query.orderByAsc(MsaPlan::getCode));
        if ("xlsx".equalsIgnoreCase(format)) {
            return new SpcExportService.ExportedFile(name("MSA计划", "xlsx"),
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    plansXlsx(plans));
        }
        return new SpcExportService.ExportedFile(name("MSA计划", "docx"),
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                plansDocx(plans));
    }

    private byte[] plansDocx(List<MsaPlan> plans) {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            // 1–12 月矩阵有 13 列，纵向一定挤成一团，这份计划固定 A4 横向
            com.apqp.tools.export.ExportKit.a4Page(doc, true);
            paragraph(doc, "企业名称：____________________", 9, false, ParagraphAlignment.LEFT, "909090");
            paragraph(doc, "年度 MSA 测量系统分析计划", 18, true, ParagraphAlignment.CENTER, null);
            paragraph(doc, "编制日期：" + LocalDate.now() + "    共 " + plans.size() + " 项",
                    9, false, ParagraphAlignment.CENTER, "606060");

            paragraph(doc, "一、计划明细", 12, true, ParagraphAlignment.LEFT, null);
            List<String[]> rows = new ArrayList<>();
            rows.add(new String[]{"序号", "计划编号", "量具", "测量特性", "公差", "责任人", "状态"});
            int index = 1;
            for (MsaPlan plan : plans) {
                rows.add(new String[]{String.valueOf(index++), plan.getCode(),
                        nullToDash(plan.getGaugeCode()) + " " + nullToDash(plan.getGaugeName()),
                        nullToDash(plan.getCharName()), plain(plan.getTolerance()),
                        nullToDash(plan.getOwner()), nullToDash(plan.getStatus())});
            }
            table(doc, rows, 7, true);

            paragraph(doc, "二、月度计划矩阵（实际 ● / 计划 ○）", 12, true, ParagraphAlignment.LEFT, null);
            List<String[]> matrix = new ArrayList<>();
            List<String> header = new ArrayList<>(List.of("计划编号"));
            for (int month = 1; month <= 12; month++) {
                header.add(month + "月");
            }
            matrix.add(header.toArray(new String[0]));
            for (MsaPlan plan : plans) {
                List<String> line = new ArrayList<>();
                line.add(plan.getCode());
                for (int month = 1; month <= 12; month++) {
                    boolean actual = plan.getCompletedAt() != null && plan.getCompletedAt().getMonthValue() == month;
                    boolean planned = plan.getPlannedDate() != null && plan.getPlannedDate().getMonthValue() == month;
                    line.add(actual ? "●" : planned ? "○" : "");
                }
                matrix.add(line.toArray(new String[0]));
            }
            table(doc, matrix, 13, true);
            paragraph(doc, "图例：○ = 计划完成月份，● = 实际完成月份。同一月既计划又实际完成时显示 ●。",
                    9, false, ParagraphAlignment.LEFT, "808080");

            paragraph(doc, "三、签署", 12, true, ParagraphAlignment.LEFT, null);
            table(doc, List.of(
                    new String[]{"拟制", "", "日期", ""},
                    new String[]{"审核", "", "日期", ""},
                    new String[]{"批准", "", "日期", ""}
            ), 4, false);
            paragraph(doc, "本计划由 APQP 质量管理系统生成 · " + LocalDateTime.now().format(STAMP),
                    8, false, ParagraphAlignment.RIGHT, "909090");
            doc.write(out);
            return out.toByteArray();
        } catch (Exception exception) {
            throw new IllegalStateException("导出 MSA 计划失败：" + exception.getMessage(), exception);
        }
    }

    private byte[] plansXlsx(List<MsaPlan> plans) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle head = com.apqp.tools.export.ExportKit.head(workbook);
            CellStyle plain = com.apqp.tools.export.ExportKit.body(workbook);
            CellStyle center = workbook.createCellStyle();
            center.cloneStyleFrom(plain);
            center.setAlignment(HorizontalAlignment.CENTER);

            Sheet sheet = workbook.createSheet("MSA计划");
            List<String> header = new ArrayList<>(List.of("序号", "计划编号", "量具编号", "量具名称",
                    "测量特性", "公差", "责任人", "状态", "计划日期", "实际完成"));
            for (int month = 1; month <= 12; month++) {
                header.add(month + "月");
            }
            Row headRow = sheet.createRow(0);
            for (int i = 0; i < header.size(); i++) {
                Cell cell = headRow.createCell(i);
                cell.setCellValue(header.get(i));
                cell.setCellStyle(head);
            }
            for (int i = 0; i < plans.size(); i++) {
                MsaPlan plan = plans.get(i);
                Row row = sheet.createRow(i + 1);
                int c = 0;
                row.createCell(c++).setCellValue(i + 1);
                row.createCell(c++).setCellValue(plan.getCode());
                row.createCell(c++).setCellValue(nullToDash(plan.getGaugeCode()));
                row.createCell(c++).setCellValue(nullToDash(plan.getGaugeName()));
                row.createCell(c++).setCellValue(nullToDash(plan.getCharName()));
                Cell tolerance = row.createCell(c++);
                if (plan.getTolerance() != null) {
                    tolerance.setCellValue(plan.getTolerance().doubleValue());
                }
                row.createCell(c++).setCellValue(nullToDash(plan.getOwner()));
                row.createCell(c++).setCellValue(nullToDash(plan.getStatus()));
                row.createCell(c++).setCellValue(plan.getPlannedDate() == null ? ""
                        : plan.getPlannedDate().toString());
                row.createCell(c++).setCellValue(plan.getCompletedAt() == null ? ""
                        : plan.getCompletedAt().toLocalDate().toString());
                for (int month = 1; month <= 12; month++) {
                    boolean actual = plan.getCompletedAt() != null
                            && plan.getCompletedAt().getMonthValue() == month;
                    boolean planned = plan.getPlannedDate() != null
                            && plan.getPlannedDate().getMonthValue() == month;
                    Cell cell = row.createCell(c++);
                    cell.setCellValue(actual ? "●" : planned ? "○" : "");
                    cell.setCellStyle(center);
                }
            }
            for (int i = 0; i < header.size(); i++) {
                sheet.setColumnWidth(i, i < 2 ? 10 * 256 : 14 * 256);
            }
            Row legend = sheet.createRow(plans.size() + 2);
            legend.createCell(0).setCellValue("图例：○ 计划完成月份，● 实际完成月份");
            Row sign = sheet.createRow(plans.size() + 4);
            sign.createCell(0).setCellValue("拟制：__________  审核：__________  批准：__________  日期：__________");

            com.apqp.tools.export.ExportKit.a4(sheet, true, 1);
            workbook.write(out);
            return out.toByteArray();
        } catch (Exception exception) {
            throw new IllegalStateException("导出 MSA 计划失败：" + exception.getMessage(), exception);
        }
    }

    /* ============================================================ 公共部分 */

    private record Chart(byte[] png, String caption) {
    }

    /** 四张图：均值图、极差图、变差分量、交互作用图 */
    private List<Chart> chartImages(MsaStudy study, List<List<List<BigDecimal>>> data) {
        List<Chart> charts = new ArrayList<>();
        if (data == null || data.isEmpty() || data.get(0).isEmpty() || data.get(0).get(0).isEmpty()) {
            return charts;
        }
        int operators = data.size();
        int trials = data.get(0).size();
        int parts = data.get(0).get(0).size();

        double[][] means = new double[operators][parts];
        double[][] ranges = new double[operators][parts];
        for (int o = 0; o < operators; o++) {
            for (int p = 0; p < parts; p++) {
                double min = Double.MAX_VALUE;
                double max = -Double.MAX_VALUE;
                double sum = 0;
                for (int t = 0; t < trials; t++) {
                    double value = data.get(o).get(t).get(p).doubleValue();
                    sum += value;
                    min = Math.min(min, value);
                    max = Math.max(max, value);
                }
                means[o][p] = sum / trials;
                ranges[o][p] = max - min;
            }
        }
        List<String> partLabels = new ArrayList<>();
        for (int p = 0; p < parts; p++) {
            partLabels.add("P" + (p + 1));
        }
        List<MsaChartRenderer.Series> meanSeries = new ArrayList<>();
        List<MsaChartRenderer.Series> rangeSeries = new ArrayList<>();
        for (int o = 0; o < operators; o++) {
            meanSeries.add(new MsaChartRenderer.Series("评价人 " + (o + 1), means[o]));
            rangeSeries.add(new MsaChartRenderer.Series("评价人 " + (o + 1), ranges[o]));
        }
        double grandMean = 0;
        double meanRange = 0;
        for (int o = 0; o < operators; o++) {
            for (int p = 0; p < parts; p++) {
                grandMean += means[o][p];
                meanRange += ranges[o][p];
            }
        }
        int cells = operators * parts;
        grandMean /= Math.max(1, cells);
        meanRange /= Math.max(1, cells);
        double a2 = a2(trials);
        double d4 = d4(trials);
        double d3 = d3(trials);

        charts.add(new Chart(MsaChartRenderer.renderLines("均值图 X̄", "零件",
                        partLabels, meanSeries, grandMean,
                        grandMean + a2 * meanRange, grandMean - a2 * meanRange),
                "图 1  均值图（控制限 X̄̄ ± A2·R̄）"));
        charts.add(new Chart(MsaChartRenderer.renderLines("极差图 R", "零件",
                        partLabels, rangeSeries, meanRange, d4 * meanRange, d3 * meanRange),
                "图 2  极差图（UCL = D4·R̄，LCL = D3·R̄）"));

        List<String> components = List.of("%EV", "%AV", "%GRR", "%PV");
        double[] bars = {
                study.getPctEv() == null ? 0 : study.getPctEv().doubleValue(),
                study.getPctAv() == null ? 0 : study.getPctAv().doubleValue(),
                study.getPctGrr() == null ? 0 : study.getPctGrr().doubleValue(),
                // %PV 没有单独存储，用 √(100² − %GRR²) 反推，与结果表口径一致
                study.getPctGrr() == null ? 0 : Math.sqrt(Math.max(0,
                        10000 - study.getPctGrr().doubleValue() * study.getPctGrr().doubleValue())),
        };
        charts.add(new Chart(MsaChartRenderer.renderBars("变差分量占比", components, bars),
                "图 3  变差分量（%EV / %AV / %GRR / %PV）"));

        charts.add(new Chart(MsaChartRenderer.renderLines("交互作用图", "评价人",
                        List.of("评价人 1", "评价人 2", "评价人 3").subList(0, Math.min(3, operators)),
                        interactionSeries(means, parts), null, null, null),
                "图 4  交互作用图（各零件在不同评价人下的均值走向）"));
        return charts;
    }

    /** 交互作用图：每个零件一条线，横轴是评价人。 */
    private List<MsaChartRenderer.Series> interactionSeries(double[][] means, int parts) {
        List<MsaChartRenderer.Series> series = new ArrayList<>();
        for (int p = 0; p < Math.min(parts, 10); p++) {
            double[] values = new double[means.length];
            for (int o = 0; o < means.length; o++) {
                values[o] = means[o][p];
            }
            series.add(new MsaChartRenderer.Series("P" + (p + 1), values));
        }
        return series;
    }

    private double a2(int n) {
        double[] table = {0, 0, 1.880, 1.023, 0.729, 0.577, 0.483, 0.419, 0.373, 0.337, 0.308};
        return n >= 2 && n <= 10 ? table[n] : 0.577;
    }

    private double d3(int n) {
        double[] table = {0, 0, 0, 0, 0, 0, 0, 0.076, 0.136, 0.184, 0.223};
        return n >= 2 && n <= 10 ? table[n] : 0;
    }

    private double d4(int n) {
        double[] table = {0, 0, 3.267, 2.574, 2.282, 2.114, 2.004, 1.924, 1.864, 1.816, 1.777};
        return n >= 2 && n <= 10 ? table[n] : 2.114;
    }

    private List<List<List<BigDecimal>>> parseData(String json) {
        try {
            return json == null || json.isBlank()
                    ? List.of()
                    : objectMapper.readValue(json, new TypeReference<>() {
                    });
        } catch (Exception exception) {
            throw new BizException("研究数据解析失败");
        }
    }

    private String methodName(String method) {
        return "ANOVA".equalsIgnoreCase(method) ? "ANOVA 方差分析法" : "均值-极差法";
    }

    private void a4Portrait(XWPFDocument doc) {
        CTBody body = doc.getDocument().getBody();
        CTSectPr sectPr = body.isSetSectPr() ? body.getSectPr() : body.addNewSectPr();
        CTPageSz pageSz = sectPr.isSetPgSz() ? sectPr.getPgSz() : sectPr.addNewPgSz();
        pageSz.setW(java.math.BigInteger.valueOf(11906));
        pageSz.setH(java.math.BigInteger.valueOf(16838));
        CTPageMar margin = sectPr.isSetPgMar() ? sectPr.getPgMar() : sectPr.addNewPgMar();
        margin.setTop(java.math.BigInteger.valueOf(1134));
        margin.setBottom(java.math.BigInteger.valueOf(1134));
        margin.setLeft(java.math.BigInteger.valueOf(1134));
        margin.setRight(java.math.BigInteger.valueOf(1134));
    }

    private void embed(XWPFDocument doc, byte[] png, int widthPt) {
        try {
            XWPFParagraph paragraph = doc.createParagraph();
            paragraph.setAlignment(ParagraphAlignment.CENTER);
            XWPFRun run = paragraph.createRun();
            run.addPicture(new java.io.ByteArrayInputStream(png),
                    org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_PNG, "chart.png",
                    org.apache.poi.util.Units.toEMU(widthPt),
                    org.apache.poi.util.Units.toEMU(widthPt * 420 / 1000));
        } catch (Exception exception) {
            throw new IllegalStateException("图表插入失败：" + exception.getMessage(), exception);
        }
    }

    private void table(XWPFDocument doc, List<String[]> rows, int columns, boolean header) {
        XWPFTable table = doc.createTable(rows.size(), columns);
        table.setWidth(9200);
        for (int r = 0; r < rows.size(); r++) {
            XWPFTableRow row = table.getRow(r);
            String[] cells = rows.get(r);
            for (int c = 0; c < columns; c++) {
                XWPFTableCell cell = row.getCell(c);
                if (cell == null) {
                    cell = row.createCell();
                }
                cell.removeParagraph(0);
                XWPFParagraph paragraph = cell.addParagraph();
                XWPFRun run = paragraph.createRun();
                run.setText(c < cells.length && cells[c] != null ? cells[c] : "");
                run.setFontFamily("宋体");
                run.setFontSize(9);
                run.setBold((header && r == 0) || (!header && c % 2 == 0));
                cell.setVerticalAlignment(XWPFTableCell.XWPFVertAlign.CENTER);
            }
        }
    }

    private void paragraph(XWPFDocument doc, String text, int size, boolean bold,
                           ParagraphAlignment alignment, String color) {
        XWPFParagraph paragraph = doc.createParagraph();
        paragraph.setAlignment(alignment);
        paragraph.setSpacingAfter(60);
        XWPFRun run = paragraph.createRun();
        run.setText(text == null ? "" : text);
        run.setFontFamily("宋体");
        run.setFontSize(size);
        run.setBold(bold);
        if (color != null) {
            run.setColor(color);
        }
    }

    private int kv(Sheet sheet, int rowIndex, String key, String value,
                   CellStyle keyStyle, CellStyle valueStyle) {
        Row row = sheet.createRow(rowIndex);
        Cell keyCell = row.createCell(0);
        keyCell.setCellValue(key);
        keyCell.setCellStyle(keyStyle);
        Cell valueCell = row.createCell(1);
        valueCell.setCellValue(value == null ? "—" : value);
        valueCell.setCellStyle(valueStyle);
        return rowIndex + 1;
    }

    private CellStyle headStyle(XSSFWorkbook workbook) {
        CellStyle style = workbook.createCellStyle();
        style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        return style;
    }

    private CellStyle plainStyle(XSSFWorkbook workbook) {
        CellStyle style = workbook.createCellStyle();
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        return style;
    }

    private String col(int index) {
        StringBuilder sb = new StringBuilder();
        int value = index;
        while (value >= 0) {
            sb.insert(0, (char) ('A' + value % 26));
            value = value / 26 - 1;
        }
        return sb.toString();
    }

    private String name(String base, String ext) {
        return base.replaceAll("[\\\\/:*?\"<>|]", "-") + "." + ext;
    }

    private String plain(BigDecimal value) {
        return value == null ? "—" : value.stripTrailingZeros().toPlainString();
    }

    private String pct(BigDecimal value) {
        return value == null ? "—" : value.stripTrailingZeros().toPlainString() + "%";
    }

    /** %PV：零件变差占总变差的比例（PV / TV），与页面的「变差分量」图同一口径 */
    private String pvPct(com.apqp.tools.spc.entity.MsaStudy study) {
        if (study.getPvValue() == null || study.getTvValue() == null
                || study.getTvValue().signum() <= 0) {
            return "—";
        }
        return study.getPvValue().multiply(BigDecimal.valueOf(100))
                .divide(study.getTvValue(), 2, java.math.RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString() + "%";
    }

    private String nullToDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }
}
