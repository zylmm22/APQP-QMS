package com.apqp.tools.excel;

import com.alibaba.excel.annotation.ExcelProperty;
import com.alibaba.excel.annotation.write.style.ColumnWidth;
import com.alibaba.excel.annotation.write.style.ContentStyle;
import com.alibaba.excel.annotation.write.style.HeadRowHeight;
import com.alibaba.excel.enums.BooleanEnum;
import com.alibaba.excel.enums.poi.HorizontalAlignmentEnum;
import lombok.Data;

/** 控制计划导出模板（表头为 IATF 16949 标准控制计划列）。 */
@Data
@HeadRowHeight(32)
@ContentStyle(horizontalAlignment = HorizontalAlignmentEnum.CENTER, wrapped = BooleanEnum.TRUE)
public class CpExcelRow {

    @ExcelProperty("序号")
    @ColumnWidth(8)
    private Integer seq;

    @ExcelProperty("工序号")
    @ColumnWidth(10)
    private String stepNo;

    @ExcelProperty("工序名称")
    @ColumnWidth(16)
    private String stepName;

    @ExcelProperty("过程特性")
    @ColumnWidth(18)
    private String processChar;

    @ExcelProperty("特殊特性")
    @ColumnWidth(10)
    private String specialSymbol;

    @ExcelProperty("产品特性")
    @ColumnWidth(18)
    private String productChar;

    @ExcelProperty("规格/公差")
    @ColumnWidth(18)
    private String specTol;

    @ExcelProperty("控制方法")
    @ColumnWidth(28)
    private String controlMethod;

    @ExcelProperty("样本容量")
    @ColumnWidth(10)
    private String sampleSize;

    @ExcelProperty("频次")
    @ColumnWidth(14)
    private String frequency;

    @ExcelProperty("控制类型")
    @ColumnWidth(10)
    private String controlMethodType;

    /** 应用 SPC 时写出控制图类型，未应用留空 */
    @ExcelProperty("控制图类型")
    @ColumnWidth(14)
    private String spcChartType;

    @ExcelProperty("反应计划")
    @ColumnWidth(28)
    private String reactionPlan;
}
