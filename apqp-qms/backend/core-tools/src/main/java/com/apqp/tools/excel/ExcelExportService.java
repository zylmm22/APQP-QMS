package com.apqp.tools.excel;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.ExcelWriter;
import com.alibaba.excel.write.metadata.WriteSheet;
import com.alibaba.excel.write.metadata.style.WriteCellStyle;
import com.alibaba.excel.write.style.HorizontalCellStyleStrategy;
import com.alibaba.excel.write.metadata.style.WriteFont;
import com.alibaba.excel.metadata.data.WriteCellData;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * EasyExcel 导出。
 *
 * <p><b>内存约束：</b>一律写进 {@link ByteArrayOutputStream} 并直接返回字节；
 * 数据量大的清单（如 SPC 历史）走 {@code EasyExcel.write(...).sheet().doWrite(...)}
 * 的分批写入，不把整表加载成 List。</p>
 */
@Service
public class ExcelExportService {

    private static final HorizontalCellStyleStrategy STYLE = new HorizontalCellStyleStrategy(
            headStyle(), contentStyle());

    /** 表头：加粗、浅底（与 Word / 手工样式同一个色号 EFF3F8）、居中、自动换行。 */
    private static WriteCellStyle headStyle() {
        WriteCellStyle style = new WriteCellStyle();
        style.setHorizontalAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        // 与 Word / 手写 POI 样式同一个底色（EFF3F8 ≈ GREY_25_PERCENT 偏蓝）
        style.setFillForegroundColor(org.apache.poi.ss.usermodel.IndexedColors.GREY_25_PERCENT.getIndex());
        style.setFillPatternType(org.apache.poi.ss.usermodel.FillPatternType.SOLID_FOREGROUND);
        WriteFont font = new WriteFont();
        font.setFontName("黑体");
        font.setFontHeightInPoints((short) 10);
        font.setBold(true);
        style.setWriteFont(font);
        style.setBorderTop(org.apache.poi.ss.usermodel.BorderStyle.THIN);
        style.setBorderBottom(org.apache.poi.ss.usermodel.BorderStyle.THIN);
        style.setBorderLeft(org.apache.poi.ss.usermodel.BorderStyle.THIN);
        style.setBorderRight(org.apache.poi.ss.usermodel.BorderStyle.THIN);
        return style;
    }

    /** 正文：宋体 10 号、细边框、垂直居中、自动换行。 */
    private static WriteCellStyle contentStyle() {
        WriteCellStyle style = new WriteCellStyle();
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        WriteFont font = new WriteFont();
        font.setFontName("宋体");
        font.setFontHeightInPoints((short) 10);
        style.setWriteFont(font);
        style.setBorderTop(org.apache.poi.ss.usermodel.BorderStyle.THIN);
        style.setBorderBottom(org.apache.poi.ss.usermodel.BorderStyle.THIN);
        style.setBorderLeft(org.apache.poi.ss.usermodel.BorderStyle.THIN);
        style.setBorderRight(org.apache.poi.ss.usermodel.BorderStyle.THIN);
        style.setWrapped(true);
        return style;
    }

    /** A4 打印设置：宽表横向、其余纵向，一律一页宽。 */
    private static class A4PrintHandler implements com.alibaba.excel.write.handler.SheetWriteHandler {
        private final boolean landscape;

        A4PrintHandler(boolean landscape) {
            this.landscape = landscape;
        }

        @Override
        public void afterSheetCreate(
                com.alibaba.excel.write.metadata.holder.WriteWorkbookHolder workbookHolder,
                com.alibaba.excel.write.metadata.holder.WriteSheetHolder sheetHolder) {
            com.apqp.tools.export.ExportKit.a4(sheetHolder.getSheet(), landscape, 1);
        }
    }

    /** 多工作表导出：每个 sheet 一张表。 */
    /** 多工作表导出：每个 sheet 一张表；超过 8 列按 A4 横向打印。 */
    public byte[] export(List<SheetSpec> sheets) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ExcelWriter writer = EasyExcel.write(out).registerWriteHandler(STYLE).build();
        try {
            int index = 0;
            for (SheetSpec sheet : sheets) {
                WriteSheet writeSheet = EasyExcel.writerSheet(index++, sheet.name())
                        .head(sheet.headClass())
                        .registerWriteHandler(new A4PrintHandler(columnsOf(sheet.headClass()) > 8))
                        .build();
                writer.write(sheet.rows(), writeSheet);
            }
        } finally {
            writer.finish();
        }
        return out.toByteArray();
    }

    /** 表头字段数，用来决定纸张方向。 */
    private static int columnsOf(Class<?> headClass) {
        int count = 0;
        for (java.lang.reflect.Field field : headClass.getDeclaredFields()) {
            if (field.isAnnotationPresent(com.alibaba.excel.annotation.ExcelProperty.class)) {
                count++;
            }
        }
        return count;
    }

    /** 单表导出。 */
    public byte[] export(String sheetName, Class<?> headClass, List<?> rows) {
        return export(List.of(new SheetSpec(sheetName, headClass, rows)));
    }

    public record SheetSpec(String name, Class<?> headClass, List<?> rows) {
    }

    /** 供调用方按需构造单元格格式（EasyExcel 直接写 POI 风格）。 */
    public static WriteCellData<String> textCell(String value) {
        WriteCellData<String> cell = new WriteCellData<>(value);
        return cell;
    }
}
