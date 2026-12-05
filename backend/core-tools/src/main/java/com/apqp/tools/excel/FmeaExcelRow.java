package com.apqp.tools.excel;

import com.alibaba.excel.annotation.ExcelProperty;
import com.alibaba.excel.annotation.write.style.ColumnWidth;
import com.alibaba.excel.annotation.write.style.ContentStyle;
import com.alibaba.excel.annotation.write.style.HeadRowHeight;
import com.alibaba.excel.enums.BooleanEnum;
import com.alibaba.excel.enums.poi.HorizontalAlignmentEnum;
import lombok.Data;

/**
 * AIAG-VDA FMEA 七步法导出模板：列与手册推荐表一致（30 列）。
 *
 * <p>结构 1/2/3 在 PFMEA 里是「过程项 → 过程步骤 → 工作要素」，
 * 在 DFMEA 里是「上一较高级别 → 焦点要素 → 下一较低级别」，导出用同一组列名。</p>
 */
@Data
@HeadRowHeight(40)
@ContentStyle(horizontalAlignment = HorizontalAlignmentEnum.LEFT, wrapped = BooleanEnum.TRUE)
public class FmeaExcelRow {

    /** 机器可读页用：数据库行 id 与结构节点 id（不参与旧版 30 列导出）。 */
    @com.alibaba.excel.annotation.ExcelIgnore
    private Long rowId;

    @com.alibaba.excel.annotation.ExcelIgnore
    private Long structureId;

    @com.alibaba.excel.annotation.ExcelIgnore
    private String structurePath;

    @ExcelProperty("序号")
    @ColumnWidth(6)
    private Integer seq;

    @ExcelProperty("工序号")
    @ColumnWidth(9)
    private String stepNo;

    @ExcelProperty("特性编号")
    @ColumnWidth(12)
    private String charNo;

    @ExcelProperty("特殊特性")
    @ColumnWidth(9)
    private String specialSymbol;

    @ExcelProperty("结构 1")
    @ColumnWidth(16)
    private String structureLevel1;

    @ExcelProperty("结构 2")
    @ColumnWidth(18)
    private String structureLevel2;

    @ExcelProperty("结构 3")
    @ColumnWidth(18)
    private String structureLevel3;

    @ExcelProperty("功能 1")
    @ColumnWidth(20)
    private String function1;

    @ExcelProperty("功能 2")
    @ColumnWidth(20)
    private String function2;

    @ExcelProperty("功能 3")
    @ColumnWidth(20)
    private String function3;

    @ExcelProperty("失效影响 FE")
    @ColumnWidth(24)
    private String feDesc;

    @ExcelProperty("S")
    @ColumnWidth(5)
    private Integer severity;

    @ExcelProperty("失效模式 FM")
    @ColumnWidth(20)
    private String fmDesc;

    @ExcelProperty("失效原因 FC")
    @ColumnWidth(20)
    private String fcDesc;

    @ExcelProperty("现行预防控制 PC")
    @ColumnWidth(24)
    private String pcDesc;

    @ExcelProperty("O")
    @ColumnWidth(5)
    private Integer occurrence;

    @ExcelProperty("现行探测控制 DC")
    @ColumnWidth(24)
    private String dcDesc;

    @ExcelProperty("D")
    @ColumnWidth(5)
    private Integer detection;

    @ExcelProperty("AP")
    @ColumnWidth(5)
    private String ap;

    @ExcelProperty("建议措施")
    @ColumnWidth(24)
    private String actionDesc;

    @ExcelProperty("责任人")
    @ColumnWidth(10)
    private String actionOwner;

    @ExcelProperty("目标完成日期")
    @ColumnWidth(13)
    private String actionDue;

    @ExcelProperty("状态")
    @ColumnWidth(9)
    private String actionStatus;

    @ExcelProperty("采取的措施")
    @ColumnWidth(24)
    private String actionTaken;

    @ExcelProperty("完成日期")
    @ColumnWidth(12)
    private String actionDoneAt;

    @ExcelProperty("措施后 S")
    @ColumnWidth(8)
    private Integer postSeverity;

    @ExcelProperty("措施后 O")
    @ColumnWidth(8)
    private Integer postOccurrence;

    @ExcelProperty("措施后 D")
    @ColumnWidth(8)
    private Integer postDetection;

    @ExcelProperty("措施后 AP")
    @ColumnWidth(9)
    private String postAp;

    @ExcelProperty("备注")
    @ColumnWidth(16)
    private String remark;
}
