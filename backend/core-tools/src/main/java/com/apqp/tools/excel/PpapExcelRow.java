package com.apqp.tools.excel;

import com.alibaba.excel.annotation.ExcelProperty;
import com.alibaba.excel.annotation.write.style.ColumnWidth;
import com.alibaba.excel.annotation.write.style.ContentStyle;
import com.alibaba.excel.enums.poi.HorizontalAlignmentEnum;
import lombok.Data;

/** PPAP 要素清单导出模板。 */
@Data
@ContentStyle(horizontalAlignment = HorizontalAlignmentEnum.LEFT)
public class PpapExcelRow {

    @ExcelProperty("序号")
    @ColumnWidth(8)
    private Integer elementNo;

    @ExcelProperty("PPAP 要素")
    @ColumnWidth(30)
    private String name;

    @ExcelProperty("是否必交")
    @ColumnWidth(10)
    private String required;

    @ExcelProperty("提交等级要求")
    @ColumnWidth(14)
    private Integer minLevel;

    @ExcelProperty("状态")
    @ColumnWidth(10)
    private String status;

    @ExcelProperty("证据/说明")
    @ColumnWidth(40)
    private String evidence;
}
