package com.apqp.tools.apqp.export;

import com.apqp.tools.apqp.dto.FormSchema;
import com.apqp.tools.apqp.entity.ApqpDeliverable;
import com.apqp.tools.apqp.service.FormDataBinder;
import com.apqp.tools.apqp.service.FormSchemaService;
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
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageSz;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STPageOrientation;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * 交付物表单导出：Word（.docx）与 Excel（.xlsx）。
 *
 * <p>导出的版式与在线表单一致：抬头（编号 / 版本 / 依据标准 / 用途）→ 分区字段 → 明细表格 → 签署栏，
 * 用于纸质归档。模板未填的预置行也会打印出来——归档件必须能看到被判定过的标准条目。</p>
 */
@Service
@RequiredArgsConstructor
public class DeliverableExportService {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final FormSchemaService formSchemaService;
    private final FormDataBinder formDataBinder;

    public record ExportedFile(String filename, String contentType, byte[] bytes) {
    }

    public ExportedFile export(ApqpDeliverable deliverable, String format) {
        FormSchema schema = formSchemaService.find(deliverable.getCode()).orElse(null);
        if ("xlsx".equalsIgnoreCase(format)) {
            return new ExportedFile(fileName(deliverable, "xlsx"),
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    toXlsx(deliverable, schema));
        }
        return new ExportedFile(fileName(deliverable, "docx"),
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                toDocx(deliverable, schema));
    }

    /** 按状态取审批/退回/提交信息，避免把退回显示成批准。 */
    private String auditLine(ApqpDeliverable deliverable) {
        if ("已退回".equals(deliverable.getStatus())) {
            return "退回：" + text(deliverable.getRejectedBy()) + " · "
                    + time(deliverable.getRejectedAt()) + "；原因：" + text(deliverable.getRejectReason());
        }
        if ("已批准".equals(deliverable.getStatus())) {
            return "批准：" + text(deliverable.getApprovedBy()) + " · " + time(deliverable.getApprovedAt());
        }
        if ("待审批".equals(deliverable.getStatus())) {
            return "提交：" + text(deliverable.getSubmittedBy()) + " · " + time(deliverable.getSubmittedAt());
        }
        return null;
    }

    private String text(String value) {
        return value == null ? "—" : value;
    }

    private String time(LocalDateTime value) {
        return value == null ? "—" : value.format(STAMP);
    }

    private String fileName(ApqpDeliverable deliverable, String ext) {
        String name = deliverable.getCode() + "_" + deliverable.getName();
        return name.replaceAll("[\\\\/:*?\"<>|]", "-") + "." + ext;
    }

    /* ================================================================ Word */

    private byte[] toDocx(ApqpDeliverable deliverable, FormSchema schema) {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            landscape(doc);

            paragraph(doc, "企业名称：____________________", 9, false, ParagraphAlignment.LEFT, "909090");
            paragraph(doc, schema == null ? deliverable.getName() : schema.getName(),
                    18, true, ParagraphAlignment.CENTER, null);

            String meta = "文件编号：" + deliverable.getCode()
                    + "    版本：" + (schema == null ? deliverable.getVersion() : schema.getRev())
                    + (schema == null || schema.getStandard() == null ? "" : "    依据：" + schema.getStandard());
            paragraph(doc, meta, 9, false, ParagraphAlignment.CENTER, "606060");

            if (schema != null && schema.getPurpose() != null) {
                paragraph(doc, "用途：" + schema.getPurpose(), 9, false, ParagraphAlignment.LEFT, "505050");
            }
            if (schema == null) {
                paragraph(doc, "该交付物无标准表单模板，以下为正文。", 9, false, ParagraphAlignment.LEFT, "909090");
                paragraphs(doc, deliverable.getContent(), 10);
            } else {
                for (FormSchema.Section section : schema.getSections()) {
                    paragraph(doc, section.getTitle(), 12, true, ParagraphAlignment.LEFT, null);
                    if (section.getHint() != null && !section.getHint().isBlank()) {
                        paragraph(doc, section.getHint(), 8, false, ParagraphAlignment.LEFT, "909090");
                    }
                    if ("fields".equals(section.getType())) {
                        fieldTable(doc, section, deliverable.getDataJson());
                    } else if ("table".equals(section.getType())) {
                        dataTable(doc, section, deliverable.getDataJson());
                    }
                }
                if (schema.isSign()) {
                    paragraph(doc, "签署", 12, true, ParagraphAlignment.LEFT, null);
                    signTable(doc, schema, deliverable.getDataJson());
                }
            }

            String audit = auditLine(deliverable);
            if (audit != null) {
                paragraph(doc, audit, 8, false, ParagraphAlignment.LEFT, "909090");
            }
            paragraph(doc, "本项目表单由 APQP 质量管理系统导出 · " + LocalDateTime.now().format(STAMP),
                    8, false, ParagraphAlignment.RIGHT, "909090");

            doc.write(out);
            return out.toByteArray();
        } catch (Exception exception) {
            throw new IllegalStateException("导出 Word 失败：" + exception.getMessage(), exception);
        }
    }

    /** A4 横向 + 2cm 页边距，走统一版式，保证与其它导出件同一套纸张。 */
    private void landscape(XWPFDocument doc) {
        com.apqp.tools.export.ExportKit.a4Page(doc, true);
    }

    private void fieldTable(XWPFDocument doc, FormSchema.Section section, String dataJson) {
        List<FormSchema.Field> fields = section.getFields();
        XWPFTable table = doc.createTable(fields.size(), 2);
        tableWidth(table, 100);
        for (int index = 0; index < fields.size(); index++) {
            FormSchema.Field field = fields.get(index);
            XWPFTableRow row = table.getRow(index);
            cell(row.getCell(0), field.getLabel(), 9, true, "EFF3F8", 20);
            cell(row.getCell(1), formDataBinder.fieldValue(dataJson, field.getK()), 9, false, null, 80);
        }
        paragraph(doc, "", 4, false, ParagraphAlignment.LEFT, null);
    }

    private void dataTable(XWPFDocument doc, FormSchema.Section section, String dataJson) {
        List<FormSchema.Column> columns = section.getColumns();
        List<Map<String, String>> rows = formDataBinder.resolvedRows(section, dataJson);
        XWPFTable table = doc.createTable(rows.size() + 1, columns.size());
        tableWidth(table, 100);
        int[] percents = columnPercents(columns);

        XWPFTableRow head = table.getRow(0);
        for (int index = 0; index < columns.size(); index++) {
            cell(head.getCell(index), columns.get(index).getLabel(), 9, true, "EFF3F8", percents[index]);
        }
        for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
            XWPFTableRow row = table.getRow(rowIndex + 1);
            for (int index = 0; index < columns.size(); index++) {
                String value = rows.get(rowIndex).getOrDefault(columns.get(index).getK(), "");
                cell(row.getCell(index), value, 9, false, null, percents[index]);
            }
        }
        paragraph(doc, "", 4, false, ParagraphAlignment.LEFT, null);
    }

    private void signTable(XWPFDocument doc, FormSchema schema, String dataJson) {
        List<String> roles = schema.getSignRoles() == null || schema.getSignRoles().isEmpty()
                ? List.of("编制", "审核", "批准")
                : schema.getSignRoles();
        XWPFTable table = doc.createTable(2, roles.size());
        tableWidth(table, 100);
        int percent = 100 / Math.max(roles.size(), 1);
        for (int index = 0; index < roles.size(); index++) {
            cell(table.getRow(0).getCell(index), roles.get(index), 9, true, "EFF3F8", percent);
            String sign = formDataBinder.signValue(dataJson, "role" + index);
            String date = formDataBinder.signValue(dataJson, "date" + index);
            cell(table.getRow(1).getCell(index), "签字：" + sign + "\n日期：" + date, 9, false, null, percent);
        }
    }

    private int[] columnPercents(List<FormSchema.Column> columns) {
        int total = 0;
        for (FormSchema.Column column : columns) {
            total += column.getWidth() == null ? 120 : column.getWidth();
        }
        int[] result = new int[columns.size()];
        int assigned = 0;
        for (int index = 0; index < columns.size(); index++) {
            int width = columns.get(index).getWidth() == null ? 120 : columns.get(index).getWidth();
            result[index] = index == columns.size() - 1
                    ? Math.max(100 - assigned, 4)
                    : Math.max(Math.round(width * 100f / total), 4);
            assigned += result[index];
        }
        return result;
    }

    private void tableWidth(XWPFTable table, int percent) {
        var tblPr = table.getCTTbl().getTblPr() == null
                ? table.getCTTbl().addNewTblPr()
                : table.getCTTbl().getTblPr();
        var width = tblPr.isSetTblW() ? tblPr.getTblW() : tblPr.addNewTblW();
        width.setType(STTblWidth.PCT);
        width.setW(BigInteger.valueOf(percent * 50L));
    }

    private void cell(XWPFTableCell cell, String text, int size, boolean bold, String fill, int percent) {
        var tcPr = cell.getCTTc().isSetTcPr() ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
        var width = tcPr.isSetTcW() ? tcPr.getTcW() : tcPr.addNewTcW();
        width.setType(STTblWidth.PCT);
        width.setW(BigInteger.valueOf(percent * 50L));
        if (fill != null) {
            cell.setColor(fill);
        }
        // 每个单元格默认已有一个空段落，直接复用，避免多出空行
        XWPFParagraph paragraph = cell.getParagraphs().isEmpty()
                ? cell.addParagraph()
                : cell.getParagraphs().get(0);
        paragraph.setSpacingAfter(0);
        paragraph.setSpacingBefore(0);
        String[] lines = (text == null ? "" : text).split("\n", -1);
        for (int index = 0; index < lines.length; index++) {
            XWPFRun run = paragraph.createRun();
            if (index > 0) {
                run.addBreak();
            }
            run.setText(lines[index]);
            run.setFontSize(size);
            run.setBold(bold);
            run.setFontFamily("宋体", XWPFRun.FontCharRange.ascii);
            run.setFontFamily("宋体", XWPFRun.FontCharRange.eastAsia);
        }
    }

    private void paragraphs(XWPFDocument doc, String text, int size) {
        if (text == null || text.isBlank()) {
            return;
        }
        for (String line : text.split("\n")) {
            paragraph(doc, line, size, false, ParagraphAlignment.LEFT, null);
        }
    }

    private void paragraph(XWPFDocument doc, String text, int size, boolean bold,
                           ParagraphAlignment align, String color) {
        XWPFParagraph paragraph = doc.createParagraph();
        paragraph.setAlignment(align);
        paragraph.setSpacingAfter(120);
        XWPFRun run = paragraph.createRun();
        run.setText(text == null ? "" : text);
        run.setFontSize(size);
        run.setBold(bold);
        if (color != null) {
            run.setColor(color);
        }
        run.setFontFamily("宋体", XWPFRun.FontCharRange.ascii);
        run.setFontFamily("宋体", XWPFRun.FontCharRange.eastAsia);
    }

    /* =============================================================== Excel */

    private byte[] toXlsx(ApqpDeliverable deliverable, FormSchema schema) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            String sheetName = (schema == null ? deliverable.getName() : schema.getName())
                    .replaceAll("[\\\\/?*\\[\\]:]", "-");
            Sheet sheet = workbook.createSheet(sheetName.length() > 31 ? sheetName.substring(0, 31) : sheetName);

            Styles styles = new Styles(workbook);
            int rowIndex = 0;
            // 列数按最宽的分区取，否则 10～12 列的检验类表单会被截断
            int span = columnCount(schema);

            Row title = sheet.createRow(rowIndex++);
            title.setHeightInPoints(30);
            cell(title, 0, schema == null ? deliverable.getName() : schema.getName(), styles.title());
            sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, span - 1));

            Row metaRow = sheet.createRow(rowIndex++);
            cell(metaRow, 0, "文件编号：" + deliverable.getCode(), styles.meta());
            cell(metaRow, 1, "版本：" + (schema == null ? deliverable.getVersion() : schema.getRev()), styles.meta());
            cell(metaRow, 2, schema == null || schema.getStandard() == null ? "" : "依据：" + schema.getStandard(),
                    styles.meta());
            sheet.addMergedRegion(new CellRangeAddress(1, 1, 2, span - 1));

            if (schema != null && schema.getPurpose() != null) {
                Row purposeRow = sheet.createRow(rowIndex++);
                purposeRow.setHeightInPoints(32);
                cell(purposeRow, 0, "用途：" + schema.getPurpose(), styles.note());
                sheet.addMergedRegion(new CellRangeAddress(2, 2, 0, span - 1));
            }

            if (schema == null) {
                Row contentRow = sheet.createRow(rowIndex);
                contentRow.setHeightInPoints(300);
                cell(contentRow, 0, deliverable.getContent() == null ? "" : deliverable.getContent(), styles.value());
                sheet.addMergedRegion(new CellRangeAddress(rowIndex, rowIndex, 0, span - 1));
                rowIndex++;
            } else {
                for (FormSchema.Section section : schema.getSections()) {
                    Row head = sheet.createRow(rowIndex++);
                    cell(head, 0, section.getTitle(), styles.section());
                    sheet.addMergedRegion(new CellRangeAddress(rowIndex - 1, rowIndex - 1, 0, span - 1));

                    if (section.getHint() != null && !section.getHint().isBlank()) {
                        Row hint = sheet.createRow(rowIndex++);
                        cell(hint, 0, section.getHint(), styles.note());
                        sheet.addMergedRegion(new CellRangeAddress(rowIndex - 1, rowIndex - 1, 0, span - 1));
                    }

                    if ("fields".equals(section.getType())) {
                        rowIndex = fieldsBlock(sheet, section, deliverable.getDataJson(), rowIndex, styles, span);
                    } else if ("table".equals(section.getType())) {
                        rowIndex = tableBlock(sheet, section, deliverable.getDataJson(), rowIndex, styles, span);
                    }
                    rowIndex++;
                }

                if (schema.isSign()) {
                    Row head = sheet.createRow(rowIndex++);
                    cell(head, 0, "签署", styles.section());
                    sheet.addMergedRegion(new CellRangeAddress(rowIndex - 1, rowIndex - 1, 0, span - 1));

                    List<String> roles = schema.getSignRoles() == null || schema.getSignRoles().isEmpty()
                            ? List.of("编制", "审核", "批准")
                            : schema.getSignRoles();
                    Row roleRow = sheet.createRow(rowIndex++);
                    for (int index = 0; index < roles.size(); index++) {
                        cell(roleRow, index, roles.get(index), styles.tableHead());
                    }
                    Row signRow = sheet.createRow(rowIndex++);
                    signRow.setHeightInPoints(40);
                    for (int index = 0; index < roles.size(); index++) {
                        String text = "签字：\n日期：";
                        cell(signRow, index, text, styles.value());
                    }
                }
            }

            // 导出件也要能看出当前是按状态展示的哪一段：批准 / 待审批 / 退回。
            String audit = auditLine(deliverable);
            if (audit != null) {
                Row auditRow = sheet.createRow(rowIndex++);
                cell(auditRow, 0, audit, styles.note());
                sheet.addMergedRegion(new CellRangeAddress(rowIndex - 1, rowIndex - 1, 0, span - 1));
            }

            for (int index = 0; index < span; index++) {
                sheet.setColumnWidth(index, 16 * 256);
            }
            sheet.createFreezePane(0, 2);
            // 交付物表单是宽表（10~12 列），统一按 A4 横向一页宽打印
            com.apqp.tools.export.ExportKit.a4(sheet, true, 0);

            workbook.write(out);
            return out.toByteArray();
        } catch (Exception exception) {
            throw new IllegalStateException("导出 Excel 失败：" + exception.getMessage(), exception);
        }
    }

    /** 表格分区的最多列数，至少 6 列（抬头与字段区用）。 */
    private int columnCount(FormSchema schema) {
        int max = 6;
        if (schema != null) {
            for (FormSchema.Section section : schema.getSections()) {
                if ("table".equals(section.getType()) && section.getColumns() != null) {
                    max = Math.max(max, section.getColumns().size());
                }
            }
        }
        return max;
    }

    private int fieldsBlock(Sheet sheet, FormSchema.Section section, String dataJson,
                            int rowIndex, Styles styles, int span) {
        for (FormSchema.Field field : section.getFields()) {
            Row row = sheet.createRow(rowIndex++);
            cell(row, 0, field.getLabel(), styles.label());
            String value = formDataBinder.fieldValue(dataJson, field.getK());
            cell(row, 1, value, styles.value());
            sheet.addMergedRegion(new CellRangeAddress(rowIndex - 1, rowIndex - 1, 1, span - 1));
        }
        return rowIndex;
    }

    private int tableBlock(Sheet sheet, FormSchema.Section section, String dataJson,
                           int rowIndex, Styles styles, int span) {
        Row head = sheet.createRow(rowIndex++);
        List<FormSchema.Column> columns = section.getColumns();
        for (int index = 0; index < columns.size(); index++) {
            cell(head, index, columns.get(index).getLabel(), styles.tableHead());
        }
        for (Map<String, String> dataRow : formDataBinder.resolvedRows(section, dataJson)) {
            Row row = sheet.createRow(rowIndex++);
            for (int index = 0; index < columns.size(); index++) {
                cell(row, index, dataRow.getOrDefault(columns.get(index).getK(), ""), styles.tableCell());
            }
        }
        return rowIndex;
    }

    private void cell(Row row, int column, String value, CellStyle style) {
        Cell cell = row.createCell(column);
        cell.setCellValue(value == null ? "" : value);
        cell.setCellStyle(style);
    }

    /** 单元格样式集合，避免每个单元格新建样式触发 Excel 的 4000 样式上限。 */
    private static final class Styles {
        private final CellStyle title;
        private final CellStyle meta;
        private final CellStyle note;
        private final CellStyle section;
        private final CellStyle label;
        private final CellStyle value;
        private final CellStyle tableHead;
        private final CellStyle tableCell;

        Styles(XSSFWorkbook workbook) {
            this.title = build(workbook, true, 16, null, HorizontalAlignment.CENTER);
            this.meta = build(workbook, false, 10, null, HorizontalAlignment.LEFT);
            this.note = build(workbook, false, 9, null, HorizontalAlignment.LEFT);
            this.section = build(workbook, true, 11, IndexedColors.GREY_25_PERCENT, HorizontalAlignment.LEFT);
            this.label = build(workbook, true, 10, IndexedColors.GREY_25_PERCENT, HorizontalAlignment.LEFT);
            this.value = build(workbook, false, 10, null, HorizontalAlignment.LEFT);
            this.tableHead = build(workbook, true, 10, IndexedColors.PALE_BLUE, HorizontalAlignment.CENTER);
            this.tableCell = build(workbook, false, 10, null, HorizontalAlignment.LEFT);
        }

        private static CellStyle build(XSSFWorkbook workbook, boolean bold, int size,
                                       IndexedColors fill, HorizontalAlignment align) {
            CellStyle style = workbook.createCellStyle();
            var font = workbook.createFont();
            font.setBold(bold);
            font.setFontHeightInPoints((short) size);
            font.setFontName("宋体");
            style.setFont(font);
            style.setAlignment(align);
            style.setVerticalAlignment(VerticalAlignment.CENTER);
            style.setWrapText(true);
            style.setBorderTop(BorderStyle.THIN);
            style.setBorderBottom(BorderStyle.THIN);
            style.setBorderLeft(BorderStyle.THIN);
            style.setBorderRight(BorderStyle.THIN);
            if (fill != null) {
                style.setFillForegroundColor(fill.getIndex());
                style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            }
            return style;
        }

        CellStyle title() { return title; }
        CellStyle meta() { return meta; }
        CellStyle note() { return note; }
        CellStyle section() { return section; }
        CellStyle label() { return label; }
        CellStyle value() { return value; }
        CellStyle tableHead() { return tableHead; }
        CellStyle tableCell() { return tableCell; }
    }
}
