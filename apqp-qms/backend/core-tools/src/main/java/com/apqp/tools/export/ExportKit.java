package com.apqp.tools.export;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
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
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTShd;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblWidth;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STPageOrientation;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STShd;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth;

import java.math.BigInteger;

/**
 * 全部导出件的统一版式。
 *
 * <p>系统的导出分三类：交付物表单、各类分析报告、清单表。以前它们各自写一套 POI 样式，
 * 结果字号、边框、表头底色、纸张与页边距都对不上，归档时装订起来像是不同系统的文件。
 * 这里把「标题 / 章节 / 表头 / 正文 / 签署」五种角色和 A4 打印设置收成一套，
 * 所有导出只引用这一份，风格自然一致。</p>
 *
 * <p>版心：A4 纵向 21×29.7cm，左右上下各 2cm → 可用 17×25.7cm。
 * Word 里插图按 {@link #WORD_CONTENT_WIDTH_PT} 宽，Excel 里按 A4 缩放一页宽打印。</p>
 */
public final class ExportKit {

    /** 表头 / 章节底纹：冷灰蓝，与系统的 --apqp-bg-subtle 对齐 */
    public static final byte[] SHADE = {(byte) 0xEF, (byte) 0xF3, (byte) 0xF8};
    /** 主文字色 */
    public static final byte[] INK = {(byte) 0x0F, (byte) 0x17, (byte) 0x2A};
    /** 次要文字色 */
    public static final byte[] MUTED = {(byte) 0x64, (byte) 0x74, (byte) 0x8B};
    /** 警示色（判异、逾期） */
    public static final byte[] DANGER = {(byte) 0xDC, (byte) 0x26, (byte) 0x26};

    /** A4 纵向、2cm 页边距下的版心宽度（磅）：(21 − 4) cm × 28.35 */
    public static final int WORD_CONTENT_WIDTH_PT = 470;
    /** 版心高度可用值，用于按比例限制插图 */
    public static final int WORD_CONTENT_HEIGHT_PT = 690;

    /* Word 字号约定：标题 18 / 章节 12 / 正文 10 / 表格 9 / 脚注 8 */
    public static final int PT_TITLE = 18;
    public static final int PT_SECTION = 12;
    public static final int PT_BODY = 10;
    public static final int PT_TABLE = 9;
    public static final int PT_FOOT = 8;

    private static final String FONT_BODY = "宋体";
    private static final String FONT_HEAD = "黑体";

    private ExportKit() {
    }

    /* ============================================================ Excel */

    /** 标题行：18 号加粗居中，用于报表抬头。 */
    public static CellStyle title(XSSFWorkbook workbook) {
        XSSFCellStyle style = workbook.createCellStyle();
        XSSFFont font = workbook.createFont();
        font.setFontName(FONT_HEAD);
        font.setFontHeightInPoints((short) 16);
        font.setBold(true);
        font.setColor(new XSSFColor(INK, null));
        style.setFont(font);
        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        return style;
    }

    /** 表头：加粗、浅底、细边框、居中、自动换行。 */
    public static CellStyle head(XSSFWorkbook workbook) {
        XSSFCellStyle style = border(workbook.createCellStyle());
        XSSFFont font = workbook.createFont();
        font.setFontName(FONT_HEAD);
        font.setFontHeightInPoints((short) 10);
        font.setBold(true);
        font.setColor(new XSSFColor(INK, null));
        style.setFont(font);
        style.setFillForegroundColor(new XSSFColor(SHADE, null));
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        style.setWrapText(true);
        return style;
    }

    /** 章节小标题（如「一、基本信息」）：加粗左对齐，无边框。 */
    public static CellStyle section(XSSFWorkbook workbook) {
        XSSFCellStyle style = workbook.createCellStyle();
        XSSFFont font = workbook.createFont();
        font.setFontName(FONT_HEAD);
        font.setFontHeightInPoints((short) 11);
        font.setBold(true);
        font.setColor(new XSSFColor(INK, null));
        style.setFont(font);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        return style;
    }

    /** 正文：10 号、细边框、垂直居中、自动换行。 */
    public static CellStyle body(XSSFWorkbook workbook) {
        XSSFCellStyle style = border(workbook.createCellStyle());
        XSSFFont font = workbook.createFont();
        font.setFontName(FONT_BODY);
        font.setFontHeightInPoints((short) 10);
        font.setColor(new XSSFColor(INK, null));
        style.setFont(font);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        style.setWrapText(true);
        return style;
    }

    /** 正文（数字右对齐）。 */
    public static CellStyle number(XSSFWorkbook workbook, int decimals) {
        XSSFCellStyle style = (XSSFCellStyle) body(workbook);
        style.setAlignment(HorizontalAlignment.RIGHT);
        String format = decimals <= 0 ? "0" : "0." + "0".repeat(Math.min(6, decimals));
        style.setDataFormat(workbook.createDataFormat().getFormat(format));
        return style;
    }

    /** 键列：浅底加粗，用于「标签 | 值」两列表。 */
    public static CellStyle keyCell(XSSFWorkbook workbook) {
        XSSFCellStyle style = (XSSFCellStyle) body(workbook);
        XSSFFont font = workbook.createFont();
        font.setFontName(FONT_BODY);
        font.setFontHeightInPoints((short) 10);
        font.setBold(true);
        font.setColor(new XSSFColor(INK, null));
        style.setFont(font);
        style.setFillForegroundColor(new XSSFColor(SHADE, null));
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        return style;
    }

    /** 签署栏：无边框、10 号字，用于文末签字行。 */
    public static CellStyle sign(XSSFWorkbook workbook) {
        XSSFCellStyle style = workbook.createCellStyle();
        XSSFFont font = workbook.createFont();
        font.setFontName(FONT_BODY);
        font.setFontHeightInPoints((short) 10);
        font.setColor(new XSSFColor(INK, null));
        style.setFont(font);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        return style;
    }

    private static XSSFCellStyle border(XSSFCellStyle style) {
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        style.setTopBorderColor(org.apache.poi.ss.usermodel.IndexedColors.GREY_25_PERCENT.getIndex());
        style.setBottomBorderColor(org.apache.poi.ss.usermodel.IndexedColors.GREY_25_PERCENT.getIndex());
        style.setLeftBorderColor(org.apache.poi.ss.usermodel.IndexedColors.GREY_25_PERCENT.getIndex());
        style.setRightBorderColor(org.apache.poi.ss.usermodel.IndexedColors.GREY_25_PERCENT.getIndex());
        return style;
    }

    /**
     * A4 打印设置：纸张、页边距、缩放「一页宽」、横向可选、表头重复行。
     *
     * <p>Excel 版报告必须是能直接打印的归档件，所以纸张和页边距在文件里固定下来，
     * 不依赖用户打印时再选。</p>
     *
     * @param repeatRows 每页重复的表头行数（0 表示不设）
     */
    public static void a4(Sheet sheet, boolean landscape, int repeatRows) {
        PrintSetup setup = sheet.getPrintSetup();
        setup.setPaperSize((short) 9);  // 9 = A4
        setup.setLandscape(landscape);
        setup.setFitWidth((short) 1);
        setup.setFitHeight((short) 0);
        // 页边距单位是英寸：2cm ≈ 0.79in，上下 0.79，左右 0.59（1.5cm）
        sheet.setMargin(org.apache.poi.ss.usermodel.PageMargin.TOP, 0.79);
        sheet.setMargin(org.apache.poi.ss.usermodel.PageMargin.BOTTOM, 0.79);
        sheet.setMargin(org.apache.poi.ss.usermodel.PageMargin.LEFT, 0.59);
        sheet.setMargin(org.apache.poi.ss.usermodel.PageMargin.RIGHT, 0.59);
        sheet.setMargin(org.apache.poi.ss.usermodel.PageMargin.HEADER, 0.3);
        sheet.setMargin(org.apache.poi.ss.usermodel.PageMargin.FOOTER, 0.3);
        sheet.setFitToPage(true);
        sheet.setAutobreaks(true);
        sheet.setHorizontallyCenter(true);
        if (repeatRows > 0) {
            sheet.setRepeatingRows(new org.apache.poi.ss.util.CellRangeAddress(0, repeatRows - 1, -1, -1));
        }
    }

    /** 合并一行并写入标题（用于报表抬头）。 */
    public static void titleRow(Sheet sheet, int rowIndex, int lastColumn, String text) {
        Row row = sheet.createRow(rowIndex);
        row.setHeightInPoints(30);
        Cell cell = row.createCell(0);
        cell.setCellValue(text);
        cell.setCellStyle(title((XSSFWorkbook) sheet.getWorkbook()));
        if (lastColumn > 0) {
            sheet.addMergedRegion(new CellRangeAddress(rowIndex, rowIndex, 0, lastColumn));
        }
    }

    /** 章节标题行（跨列）。 */
    public static void sectionRow(Sheet sheet, int rowIndex, int lastColumn, String text) {
        Row row = sheet.createRow(rowIndex);
        row.setHeightInPoints(20);
        Cell cell = row.createCell(0);
        cell.setCellValue(text);
        cell.setCellStyle(section((XSSFWorkbook) sheet.getWorkbook()));
        if (lastColumn > 0) {
            sheet.addMergedRegion(new CellRangeAddress(rowIndex, rowIndex, 0, lastColumn));
        }
    }

    /* ============================================================= Word */

    /** A4 版心：纵向 21×29.7cm，横向 29.7×21cm；四边 2cm。 */
    public static void a4Page(XWPFDocument doc, boolean landscape) {
        CTBody body = doc.getDocument().getBody();
        CTSectPr sectPr = body.isSetSectPr() ? body.getSectPr() : body.addNewSectPr();
        CTPageSz size = sectPr.isSetPgSz() ? sectPr.getPgSz() : sectPr.addNewPgSz();
        if (landscape) {
            size.setOrient(STPageOrientation.LANDSCAPE);
            size.setW(BigInteger.valueOf(16838));
            size.setH(BigInteger.valueOf(11906));
        } else {
            size.setOrient(STPageOrientation.PORTRAIT);
            size.setW(BigInteger.valueOf(11906));
            size.setH(BigInteger.valueOf(16838));
        }
        CTPageMar margin = sectPr.isSetPgMar() ? sectPr.getPgMar() : sectPr.addNewPgMar();
        margin.setTop(BigInteger.valueOf(1134));
        margin.setBottom(BigInteger.valueOf(1134));
        margin.setLeft(BigInteger.valueOf(1134));
        margin.setRight(BigInteger.valueOf(1134));
    }

    /** 文档总标题：18 号黑体加粗居中。 */
    public static void title(XWPFDocument doc, String text) {
        XWPFParagraph paragraph = doc.createParagraph();
        paragraph.setAlignment(ParagraphAlignment.CENTER);
        paragraph.setSpacingAfter(80);
        XWPFRun run = paragraph.createRun();
        run.setText(text == null ? "" : text);
        run.setFontFamily(FONT_HEAD);
        run.setFontSize(PT_TITLE);
        run.setBold(true);
    }

    /** 副标题 / 抬头信息：9 号灰字居中。 */
    public static void subtitle(XWPFDocument doc, String text) {
        XWPFParagraph paragraph = doc.createParagraph();
        paragraph.setAlignment(ParagraphAlignment.CENTER);
        paragraph.setSpacingAfter(60);
        XWPFRun run = paragraph.createRun();
        run.setText(text == null ? "" : text);
        run.setFontFamily(FONT_BODY);
        run.setFontSize(PT_TABLE);
        run.setColor("606060");
    }

    /** 章节标题：12 号黑体加粗，段前留白。 */
    public static void section(XWPFDocument doc, String text) {
        XWPFParagraph paragraph = doc.createParagraph();
        paragraph.setAlignment(ParagraphAlignment.LEFT);
        paragraph.setSpacingBefore(160);
        paragraph.setSpacingAfter(80);
        XWPFRun run = paragraph.createRun();
        run.setText(text == null ? "" : text);
        run.setFontFamily(FONT_HEAD);
        run.setFontSize(PT_SECTION);
        run.setBold(true);
    }

    /** 正文段落。 */
    public static void body(XWPFDocument doc, String text) {
        body(doc, text, null);
    }

    /** 正文段落，可指定颜色（判异行用 {@link #DANGER}）。 */
    public static void body(XWPFDocument doc, String text, byte[] color) {
        XWPFParagraph paragraph = doc.createParagraph();
        paragraph.setAlignment(ParagraphAlignment.LEFT);
        paragraph.setSpacingAfter(50);
        XWPFRun run = paragraph.createRun();
        run.setText(text == null ? "" : text);
        run.setFontFamily(FONT_BODY);
        run.setFontSize(PT_BODY);
        if (color != null) {
            run.setColor(hex(color));
        }
    }

    /** 脚注（导出时间等）：8 号灰字右对齐。 */
    public static void foot(XWPFDocument doc, String text) {
        XWPFParagraph paragraph = doc.createParagraph();
        paragraph.setAlignment(ParagraphAlignment.RIGHT);
        XWPFRun run = paragraph.createRun();
        run.setText(text == null ? "" : text);
        run.setFontFamily(FONT_BODY);
        run.setFontSize(PT_FOOT);
        run.setColor("909090");
    }

    /**
     * 表格：可选表头行，统一细边框、9 号字、表头浅底加粗。
     *
     * @param header 首行是否为表头
     */
    public static XWPFTable table(XWPFDocument doc, int rows, int columns, boolean header) {
        XWPFTable table = doc.createTable(rows, columns);
        CTTblPr properties = table.getCTTbl().getTblPr() == null
                ? table.getCTTbl().addNewTblPr() : table.getCTTbl().getTblPr();
        CTTblWidth width = properties.isSetTblW() ? properties.getTblW() : properties.addNewTblW();
        width.setType(STTblWidth.PCT);
        width.setW(BigInteger.valueOf(5000));
        table.setWidth("100%");
        return table;
    }

    /** 写一个单元格：9 号宋体，表头浅底加粗。 */
    public static void cell(XWPFTableCell cell, String text, boolean headerCell) {
        cell(null, cell, text, headerCell);
    }

    /** 写一个单元格，可控制加粗与底色（键值为 20% 灰、表头为 {@link #SHADE}）。 */
    public static void cell(XWPFDocument ignored, XWPFTableCell cell, String text, boolean headerCell) {
        cell.removeParagraph(0);
        XWPFParagraph paragraph = cell.addParagraph();
        paragraph.setSpacingAfter(0);
        XWPFRun run = paragraph.createRun();
        run.setText(text == null ? "" : text);
        run.setFontFamily(FONT_BODY);
        run.setFontSize(PT_TABLE);
        run.setBold(headerCell);
        cell.setVerticalAlignment(XWPFTableCell.XWPFVertAlign.CENTER);
        if (headerCell) {
            shade(cell, SHADE);
        }
    }

    /** 整张表按行写入：rows[行][列]，首行当表头。 */
    public static void fillTable(XWPFTable table, java.util.List<String[]> rows, int columns,
                                 boolean header) {
        for (int r = 0; r < rows.size(); r++) {
            XWPFTableRow row = table.getRow(r);
            String[] cells = rows.get(r);
            for (int c = 0; c < columns; c++) {
                XWPFTableCell cell = row.getCell(c);
                if (cell == null) {
                    cell = row.createCell();
                }
                boolean head = header && r == 0;
                cell(cell, c < cells.length ? cells[c] : "", head);
            }
        }
    }

    private static void shade(XWPFTableCell cell, byte[] color) {
        CTTcPr properties = cell.getCTTc().isSetTcPr()
                ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
        CTShd shd = properties.isSetShd() ? properties.getShd() : properties.addNewShd();
        shd.setVal(STShd.CLEAR);
        shd.setFill(hex(color));
        shd.setColor("auto");
    }

    private static String hex(byte[] color) {
        return String.format("%02X%02X%02X", color[0] & 0xFF, color[1] & 0xFF, color[2] & 0xFF);
    }
}
