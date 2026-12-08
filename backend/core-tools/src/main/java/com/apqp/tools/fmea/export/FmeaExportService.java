package com.apqp.tools.fmea.export;

import com.apqp.common.exception.BizException;
import com.apqp.tools.excel.FmeaExcelRow;
import com.apqp.tools.fmea.entity.FmeaHeader;
import com.apqp.tools.fmea.entity.FmeaRow;
import com.apqp.tools.fmea.entity.FmeaStructure;
import com.apqp.tools.fmea.mapper.FmeaHeaderMapper;
import com.apqp.tools.fmea.mapper.FmeaRowMapper;
import com.apqp.tools.fmea.mapper.FmeaStructureMapper;
import com.apqp.tools.fmea.dto.FmeaRowLinkView;
import com.apqp.tools.fmea.service.ApMatrixService;
import com.apqp.tools.fmea.service.FmeaReferenceService;
import com.apqp.tools.fmea.service.FmeaRootNameService;
import com.apqp.tools.pfd.entity.BizProcessStep;
import com.apqp.tools.pfd.mapper.BizProcessStepMapper;
import com.apqp.tools.project.entity.ApqpProject;
import com.apqp.tools.project.mapper.ApqpProjectMapper;
import com.apqp.tools.project.service.ProjectAccessService;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.ComparisonOperator;
import org.apache.poi.ss.usermodel.ConditionalFormattingRule;
import org.apache.poi.ss.usermodel.DataValidation;
import org.apache.poi.ss.usermodel.DataValidationConstraint;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.PageMargin;
import org.apache.poi.ss.usermodel.PatternFormatting;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.SheetConditionalFormatting;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFDataValidationHelper;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * FMEA 标准表导出（AIAG-VDA 七步法）。
 *
 * <p>输出与《03 DFMEA 七步法模板》《04 PFMEA 七步法模板》同一版式：
 * 标题 / 项目信息 / 步骤分组 / 两行表头 / 数据行 / 20 行空白；
 * AP 列用公式查「AP矩阵」页，S/O/D 与特殊特性、状态带下拉；
 * 另附「SOD准则」「数据」「特殊特性清单」三页。A3 横向、一页宽打印。</p>
 */
@Service
@RequiredArgsConstructor
public class FmeaExportService {

    private static final String FONT = "微软雅黑";
    private static final byte[] NAVY = {(byte) 0x1F, (byte) 0x38, (byte) 0x64};
    private static final byte[] HEAD_FILL = {(byte) 0xD9, (byte) 0xE2, (byte) 0xF3};
    private static final byte[] BORDER = {(byte) 0xC9, (byte) 0xD2, (byte) 0xDF};
    private static final byte[] CALC_FILL = {(byte) 0xF2, (byte) 0xF2, (byte) 0xF2};
    private static final byte[] NOTE_FILL = {(byte) 0xFF, (byte) 0xF8, (byte) 0xE5};
    private static final byte[] BAND_FILL = {(byte) 0xF4, (byte) 0xF7, (byte) 0xFB};
    private static final byte[] H_FILL = {(byte) 0xF8, (byte) 0xCB, (byte) 0xAD};
    private static final byte[] M_FILL = {(byte) 0xFF, (byte) 0xE6, (byte) 0x99};
    private static final byte[] L_FILL = {(byte) 0xE2, (byte) 0xEF, (byte) 0xDA};
    private static final byte[] INK = {(byte) 0x26, (byte) 0x26, (byte) 0x26};
    private static final byte[] MUTED = {(byte) 0x59, (byte) 0x59, (byte) 0x59};
    private static final byte[] NOTE_INK = {(byte) 0x7F, (byte) 0x60, (byte) 0x00};

    /** AP矩阵页：表头在第 4 行、数据从第 5 行到第 1004 行（Excel 1 基）。 */
    private static final int MATRIX_FIRST_EXCEL = 5;
    private static final int MATRIX_LAST_EXCEL = 1004;

    private static final String[] DFMEA_HEADERS = {
            "序号", "特性编号", "特殊特性",
            "结构 1\n（上一较高级别要素）", "结构 2\n（焦点要素）", "结构 3\n（下一较低级别要素）",
            "功能 1\n（上一较高级别功能）", "功能 2\n（焦点功能）", "功能 3\n（下一较低级别功能）",
            "失效影响\n(FE)", "S", "失效模式\n(FM)", "失效原因\n(FC)",
            "现行预防控制\n(PC)", "O", "现行探测控制\n(DC)", "D", "AP",
            "建议措施", "责任人", "目标完成\n日期", "状态", "采取的措施", "完成日期",
            "措施后\nS", "措施后\nO", "措施后\nD", "措施后\nAP", "备注"
    };
    private static final double[] DFMEA_WIDTHS = {
            4.5, 11, 6.5, 11.5, 11.5, 11.5, 12, 12, 12, 15, 3.5, 15, 16, 15, 3.5, 14, 3.5, 5,
            15, 8, 10, 9, 16, 10, 5, 5, 5, 5.5, 8
    };
    private static final String[] DFMEA_GROUPS = {
            "序号", "特性", "步骤 2  结构分析", "步骤 3  功能分析",
            "步骤 4  失效分析", "步骤 5  风险分析", "步骤 6  优化", "步骤 7"
    };
    private static final int[] DFMEA_SPANS = {1, 2, 3, 3, 4, 5, 10, 1};

    private static final String[] PFMEA_HEADERS = {
            "序号", "工序号", "特性编号", "特殊特性",
            "结构 1\n（过程项）", "结构 2\n（过程步骤）", "结构 3\n（过程工作要素 4M）",
            "功能 1\n（过程项功能）", "功能 2\n（过程步骤功能）", "功能 3\n（工作要素功能）",
            "失效影响\n(FE)", "S", "失效模式\n(FM)", "失效原因\n(FC)",
            "现行预防控制\n(PC)", "O", "现行探测控制\n(DC)", "D", "AP",
            "建议措施", "责任人", "目标完成\n日期", "状态", "采取的措施", "完成日期",
            "措施后\nS", "措施后\nO", "措施后\nD", "措施后\nAP", "备注"
    };
    private static final double[] PFMEA_WIDTHS = {
            4.5, 5.5, 11, 6.5, 11, 12, 14, 12, 12, 12, 15, 3.5, 14, 15, 14, 3.5, 14, 3.5, 5,
            15, 8, 10, 9, 15, 10, 5, 5, 5, 5.5, 8
    };
    private static final String[] PFMEA_GROUPS = {
            "序号", "工序 / 特性", "步骤 2  结构分析", "步骤 3  功能分析",
            "步骤 4  失效分析", "步骤 5  风险分析", "步骤 6  优化", "步骤 7"
    };
    private static final int[] PFMEA_SPANS = {1, 3, 3, 3, 4, 5, 10, 1};

    private final FmeaHeaderMapper headerMapper;
    private final FmeaStructureMapper structureMapper;
    private final FmeaRowMapper rowMapper;
    private final BizProcessStepMapper stepMapper;
    private final ApMatrixService apMatrixService;
    private final FmeaReferenceService referenceService;
    private final ApqpProjectMapper projectMapper;
    private final ProjectAccessService projectAccessService;
    private final FmeaRootNameService rootNameService;
    private final ObjectMapper objectMapper;

    private volatile JsonNode sodCriteria;

    /* ============================================================ 对外 */

    public byte[] export(Long projectId, String type) {
        projectAccessService.requireMember(projectId);
        FmeaHeader header = headerMapper.selectOne(Wrappers.<FmeaHeader>lambdaQuery()
                .eq(FmeaHeader::getProjectId, projectId)
                .eq(FmeaHeader::getFmeaType, type));
        if (header == null) {
            throw new BizException(404, "该项目还没有 " + type);
        }
        return exportWith(header, type);
    }

    public byte[] exportWith(FmeaHeader header, String type) {
        String normalized = "PFMEA".equalsIgnoreCase(type) ? "PFMEA" : "DFMEA";
        boolean pfmea = "PFMEA".equals(normalized);
        List<FmeaExcelRow> rows = rows(header);
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Styles styles = new Styles(workbook);
            String sheetName = pfmea ? "PFMEA表单" : "DFMEA表单";
            XSSFSheet form = workbook.createSheet(sheetName);
            form.setTabColor(new XSSFColor(NAVY, null));
            buildForm(workbook, form, styles, header, pfmea, rows);
            buildApMatrix(workbook, styles);
            buildSod(workbook, styles, pfmea);
            buildData(workbook, styles, pfmea, rows);
            buildSpecialChars(workbook, styles, pfmea, rows);
            if (pfmea) {
                buildElementSources(workbook, styles, header);
            }

            workbook.setSheetOrder(sheetName, 0);
            workbook.setActiveSheet(0);
            workbook.setForceFormulaRecalculation(true);
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException exception) {
            throw new BizException("FMEA 标准表导出失败：" + exception.getMessage());
        }
    }

    /** 分析行明细（也供 PPAP 打包复用）。 */
    public List<FmeaExcelRow> rows(FmeaHeader header) {
        List<FmeaStructure> structures = structureMapper.selectList(
                Wrappers.<FmeaStructure>lambdaQuery().eq(FmeaStructure::getFmeaId, header.getId()));
        rootNameService.applyPfdRootNames(header, structures);
        Map<Long, FmeaStructure> byId = new LinkedHashMap<>();
        structures.forEach(node -> byId.put(node.getId(), node));

        List<Long> stepIds = structures.stream().map(FmeaStructure::getStepId)
                .filter(Objects::nonNull).toList();
        Map<Long, String> stepNos = new HashMap<>();
        if (!stepIds.isEmpty()) {
            stepMapper.selectList(Wrappers.<BizProcessStep>lambdaQuery()
                            .in(BizProcessStep::getId, stepIds))
                    .forEach(step -> stepNos.put(step.getId(), step.getStepNo()));
        }

        List<FmeaRow> rows = rowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery()
                .eq(FmeaRow::getFmeaId, header.getId())
                .orderByAsc(FmeaRow::getSeq));
        List<FmeaRowLinkView> references = referenceService.resolveCanvas(header, structures, rows);
        Map<Long, List<FmeaRowLinkView>> referencesBySource = new HashMap<>();
        references.stream().filter(FmeaRowLinkView::resolved)
                .forEach(reference -> referencesBySource
                        .computeIfAbsent(reference.sourceRowId(), key -> new ArrayList<>()).add(reference));

        List<FmeaExcelRow> result = new ArrayList<>();
        Set<String> anchorSeen = new HashSet<>();
        for (FmeaRow row : rows) {
            List<FmeaStructure> chain = chainOf(row.getStructureId(), byId);
            FmeaStructure leaf = chain.isEmpty() ? null : chain.get(chain.size() - 1);
            // 纯要素失效只在「要素失效来源」页展示；旧版完整链仍按普通行导出。
            if (leaf != null && "工作要素".equals(leaf.getNodeType())
                    && !(StringUtils.hasText(row.getFeDesc())
                    && StringUtils.hasText(row.getFcDesc()) && validSod(row))) {
                continue;
            }
            FmeaExcelRow excel = toExcelRow(row, chain, stepNos);
            result.add(excel);

            if (!StringUtils.hasText(row.getFmDesc())) {
                continue;
            }
            String fmKey = row.getStructureId() + "|" + row.getFmDesc().replaceAll("\\s+", "").toLowerCase();
            if (!anchorSeen.add(fmKey)) {
                continue;
            }
            for (FmeaRowLinkView reference : referencesBySource.getOrDefault(row.getId(), List.of())) {
                if ("CAUSE".equals(reference.linkType())) {
                    FmeaExcelRow extra = toExcelRow(row, chain, stepNos);
                    String origin = "ELEMENT_FAILURE".equals(reference.targetKind())
                            ? reference.targetStructureName() : reference.targetStepName();
                    extra.setFcDesc((StringUtils.hasText(origin) ? origin + "：" : "")
                            + reference.targetDesc());
                    extra.setPcDesc(joinTexts(reference.pcDescs()));
                    extra.setDcDesc(joinTexts(reference.dcDescs()));
                    extra.setOccurrence(reference.occurrence());
                    extra.setDetection(reference.detection());
                    extra.setAp(ap(extra.getSeverity(), reference.occurrence(), reference.detection()));
                    extra.setRemark(appendRemark(extra.getRemark(), "[引用]"));
                    FmeaStructure target = reference.targetStructureId() == null ? null
                            : byId.get(reference.targetStructureId());
                    if (target != null && "工作要素".equals(target.getNodeType())) {
                        extra.setStructureLevel3(target.getName());
                        extra.setFunction3(target.getFunctionDesc());
                    }
                    result.add(extra);
                } else {
                    FmeaExcelRow extra = toExcelRow(row, chain, stepNos);
                    extra.setFeDesc(reference.targetDesc());
                    extra.setSeverity(reference.severity());
                    extra.setAp(ap(reference.severity(), extra.getOccurrence(), extra.getDetection()));
                    extra.setRemark(appendRemark(extra.getRemark(), "[引用]"));
                    result.add(extra);
                }
            }
        }
        return result;
    }

    private FmeaExcelRow toExcelRow(FmeaRow row, List<FmeaStructure> chain,
                                    Map<Long, String> stepNos) {
        FmeaExcelRow excel = new FmeaExcelRow();
        excel.setRowId(row.getId());
        excel.setStructureId(row.getStructureId());
        excel.setStructurePath(chain.stream().map(FmeaStructure::getName)
                .reduce((left, right) -> left + " / " + right).orElse(null));
        excel.setSeq(row.getSeq());
        excel.setCharNo(row.getCharNo());
        excel.setSpecialSymbol(row.getSpecialSymbol());
        excel.setStructureLevel1(nameAt(chain, 0));
        excel.setStructureLevel2(nameAt(chain, 1));
        excel.setStructureLevel3(nameAt(chain, 2));
        excel.setFunction1(functionAt(chain, 0));
        excel.setFunction2(functionAt(chain, 1));
        excel.setFunction3(functionAt(chain, 2));
        FmeaStructure leaf = chain.isEmpty() ? null : chain.get(chain.size() - 1);
        if (leaf != null && leaf.getStepId() != null) {
            excel.setStepNo(stepNos.get(leaf.getStepId()));
        }
        excel.setFeDesc(row.getFeDesc());
        excel.setSeverity(row.getSeverity());
        excel.setFmDesc(row.getFmDesc());
        excel.setFcDesc(row.getFcDesc());
        excel.setPcDesc(row.getPcDesc());
        excel.setOccurrence(row.getOccurrence());
        excel.setDcDesc(row.getDcDesc());
        excel.setDetection(row.getDetection());
        excel.setAp(row.getAp());
        excel.setActionDesc(row.getActionDesc());
        excel.setActionOwner(row.getActionOwner());
        excel.setActionDue(row.getActionDue() == null ? null : row.getActionDue().toString());
        excel.setActionStatus(row.getActionStatus());
        excel.setActionTaken(row.getActionTaken());
        excel.setActionDoneAt(row.getActionDoneAt() == null ? null : row.getActionDoneAt().toString());
        excel.setPostSeverity(row.getPostSeverity());
        excel.setPostOccurrence(row.getPostOccurrence());
        excel.setPostDetection(row.getPostDetection());
        excel.setPostAp(row.getPostAp());
        excel.setRemark("AI_ASSISTED".equals(row.getSource())
                ? "[AI 辅助] " + (StringUtils.hasText(row.getRemark()) ? row.getRemark() : "")
                : row.getRemark());
        return excel;
    }

    private boolean validSod(FmeaRow row) {
        return validScore(row.getSeverity()) && validScore(row.getOccurrence())
                && validScore(row.getDetection());
    }

    private boolean validScore(Integer value) {
        return value != null && value >= 1 && value <= 10;
    }

    private String ap(Integer severity, Integer occurrence, Integer detection) {
        if (!validScore(severity) || !validScore(occurrence) || !validScore(detection)) {
            return null;
        }
        return apMatrixService.lookup(severity, occurrence, detection);
    }

    private String joinTexts(List<String> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        return values.stream().filter(StringUtils::hasText).distinct()
                .collect(java.util.stream.Collectors.joining("；"));
    }

    private String appendRemark(String remark, String suffix) {
        return StringUtils.hasText(remark) ? remark + " " + suffix : suffix;
    }

    /* ============================================================ 表单页 */

    private void buildForm(XSSFWorkbook workbook, XSSFSheet sheet, Styles styles,
                           FmeaHeader header, boolean pfmea, List<FmeaExcelRow> rows) {
        String[] headers = pfmea ? PFMEA_HEADERS : DFMEA_HEADERS;
        double[] widths = pfmea ? PFMEA_WIDTHS : DFMEA_WIDTHS;
        String[] groups = pfmea ? PFMEA_GROUPS : DFMEA_GROUPS;
        int[] spans = pfmea ? PFMEA_SPANS : DFMEA_SPANS;
        int columns = headers.length;

        for (int index = 0; index < widths.length; index++) {
            sheet.setColumnWidth(index, (int) Math.round(widths[index] * 256));
        }
        sheet.setDisplayGridlines(false);

        Row title = sheet.createRow(0);
        title.setHeightInPoints(28);
        merged(sheet, title, 0, columns - 1, pfmea
                ? "过程失效模式与影响分析（PFMEA）" : "设计失效模式与影响分析（DFMEA）", styles.title);

        Row info = sheet.createRow(1);
        info.setHeightInPoints(20);
        merged(sheet, info, 0, columns - 1, projectInfo(header, pfmea), styles.info);

        Row groupRow = sheet.createRow(2);
        groupRow.setHeightInPoints(24);
        int column = 0;
        for (int index = 0; index < groups.length; index++) {
            int span = spans[index];
            if (span > 1) {
                sheet.addMergedRegion(new CellRangeAddress(2, 2, column, column + span - 1));
            }
            for (int offset = 0; offset < span; offset++) {
                XSSFCell cell = (XSSFCell) groupRow.createCell(column + offset);
                cell.setCellStyle(styles.group);
                if (offset == 0) {
                    cell.setCellValue(groups[index]);
                }
            }
            column += span;
        }

        Row headerRow = sheet.createRow(3);
        headerRow.setHeightInPoints(40);
        for (int index = 0; index < headers.length; index++) {
            XSSFCell cell = (XSSFCell) headerRow.createCell(index);
            cell.setCellValue(headers[index]);
            cell.setCellStyle(styles.head);
        }

        int first = 4;
        int index = 0;
        for (FmeaExcelRow row : rows) {
            XSSFRow dataRow = sheet.createRow(first + index);
            dataRow.setHeightInPoints(60);
            writeFormRow(dataRow, styles, pfmea, row);
            index++;
        }
        int blankEnd = first + rows.size() + 19;
        for (int rowIndex = first + rows.size(); rowIndex <= blankEnd; rowIndex++) {
            XSSFRow blank = sheet.createRow(rowIndex);
            blank.setHeightInPoints(28);
            for (int col = 0; col < columns; col++) {
                XSSFCell cell = (XSSFCell) blank.createCell(col);
                cell.setCellStyle(calcColumn(pfmea, col) ? styles.calc : styles.bodyLeft);
            }
        }
        int last = blankEnd;

        // AP / 措施后 AP 用公式查 AP矩阵；不把值写死，改 S/O/D 自动重算
        String apRange = "'AP矩阵'!$D$" + MATRIX_FIRST_EXCEL + ":$D$" + MATRIX_LAST_EXCEL;
        String keyRange = "'AP矩阵'!$E$" + MATRIX_FIRST_EXCEL + ":$E$" + MATRIX_LAST_EXCEL;
        int apColumn = pfmea ? 18 : 17;
        int postApColumn = pfmea ? 28 : 27;
        for (int rowIndex = first; rowIndex <= last; rowIndex++) {
            int excelRow = rowIndex + 1;
            String apFormula;
            String postFormula;
            if (pfmea) {
                apFormula = "IFERROR(INDEX(" + apRange + ",MATCH(L" + excelRow + "*100+P" + excelRow
                        + "*10+R" + excelRow + "," + keyRange + ",0)),\"\")";
                postFormula = "IF(COUNT(Z" + excelRow + ":AB" + excelRow + ")=3,IFERROR(INDEX("
                        + apRange + ",MATCH(Z" + excelRow + "*100+AA" + excelRow + "*10+AB" + excelRow
                        + "," + keyRange + ",0)),\"\"),\"\")";
            } else {
                apFormula = "IFERROR(INDEX(" + apRange + ",MATCH(K" + excelRow + "*100+O" + excelRow
                        + "*10+Q" + excelRow + "," + keyRange + ",0)),\"\")";
                postFormula = "IF(COUNT(Y" + excelRow + ":AA" + excelRow + ")=3,IFERROR(INDEX("
                        + apRange + ",MATCH(Y" + excelRow + "*100+Z" + excelRow + "*10+AA" + excelRow
                        + "," + keyRange + ",0)),\"\"),\"\")";
            }
            XSSFCell apCell = (XSSFCell) sheet.getRow(rowIndex).getCell(apColumn);
            if (apCell == null) {
                apCell = (XSSFCell) sheet.getRow(rowIndex).createCell(apColumn);
            }
            apCell.setCellFormula(apFormula);
            apCell.setCellStyle(styles.calcCenter);

            XSSFCell postCell = (XSSFCell) sheet.getRow(rowIndex).getCell(postApColumn);
            if (postCell == null) {
                postCell = (XSSFCell) sheet.getRow(rowIndex).createCell(postApColumn);
            }
            postCell.setCellFormula(postFormula);
            postCell.setCellStyle(styles.calcCenter);
        }

        // AP 着色
        for (int col : new int[]{apColumn, postApColumn}) {
            conditionalFill(sheet, first, last, col, "H", H_FILL);
            conditionalFill(sheet, first, last, col, "M", M_FILL);
            conditionalFill(sheet, first, last, col, "L", L_FILL);
        }

        // 下拉与数值校验
        int symbolColumn = pfmea ? 3 : 2;
        int statusColumn = pfmea ? 22 : 21;
        int severityColumn = pfmea ? 11 : 10;
        int occurrenceColumn = pfmea ? 15 : 14;
        int detectionColumn = pfmea ? 17 : 16;
        addListValidation(sheet, first, last, symbolColumn, "CC", "SC", "安全", "配合");
        addListValidation(sheet, first, last, statusColumn,
                "未开始", "进行中", "已完成", "已完成待验证");
        addScoreValidation(sheet, first, last, severityColumn);
        addScoreValidation(sheet, first, last, occurrenceColumn);
        addScoreValidation(sheet, first, last, detectionColumn);

        sheet.createFreezePane(pfmea ? 4 : 3, 4);
        sheet.setZoom(70);
        printA3(sheet, 0);
        // 每页重复「步骤分组 + 表头」两行
        sheet.setRepeatingRows(new CellRangeAddress(2, 3, -1, -1));
        sheet.setHorizontallyCenter(true);
    }

    private void writeFormRow(XSSFRow row, Styles styles, boolean pfmea, FmeaExcelRow data) {
        if (pfmea) {
            value(row, 0, data.getSeq(), styles.center);
            value(row, 1, data.getStepNo(), styles.center);
            value(row, 2, data.getCharNo(), styles.bodyLeft);
            value(row, 3, data.getSpecialSymbol(), styles.center);
            value(row, 4, data.getStructureLevel1(), styles.bodyLeft);
            value(row, 5, data.getStructureLevel2(), styles.bodyLeft);
            value(row, 6, data.getStructureLevel3(), styles.bodyLeft);
            value(row, 7, data.getFunction1(), styles.bodyLeft);
            value(row, 8, data.getFunction2(), styles.bodyLeft);
            value(row, 9, data.getFunction3(), styles.bodyLeft);
            value(row, 10, data.getFeDesc(), styles.bodyLeft);
            value(row, 11, data.getSeverity(), styles.center);
            value(row, 12, data.getFmDesc(), styles.bodyLeft);
            value(row, 13, data.getFcDesc(), styles.bodyLeft);
            value(row, 14, data.getPcDesc(), styles.bodyLeft);
            value(row, 15, data.getOccurrence(), styles.center);
            value(row, 16, data.getDcDesc(), styles.bodyLeft);
            value(row, 17, data.getDetection(), styles.center);
            value(row, 18, null, styles.calcCenter);
            value(row, 19, data.getActionDesc(), styles.bodyLeft);
            value(row, 20, data.getActionOwner(), styles.bodyLeft);
            value(row, 21, data.getActionDue(), styles.center);
            value(row, 22, data.getActionStatus(), styles.center);
            value(row, 23, data.getActionTaken(), styles.bodyLeft);
            value(row, 24, data.getActionDoneAt(), styles.center);
            value(row, 25, data.getPostSeverity(), styles.center);
            value(row, 26, data.getPostOccurrence(), styles.center);
            value(row, 27, data.getPostDetection(), styles.center);
            value(row, 28, null, styles.calcCenter);
            value(row, 29, data.getRemark(), styles.bodyLeft);
        } else {
            value(row, 0, data.getSeq(), styles.center);
            value(row, 1, data.getCharNo(), styles.bodyLeft);
            value(row, 2, data.getSpecialSymbol(), styles.center);
            value(row, 3, data.getStructureLevel1(), styles.bodyLeft);
            value(row, 4, data.getStructureLevel2(), styles.bodyLeft);
            value(row, 5, data.getStructureLevel3(), styles.bodyLeft);
            value(row, 6, data.getFunction1(), styles.bodyLeft);
            value(row, 7, data.getFunction2(), styles.bodyLeft);
            value(row, 8, data.getFunction3(), styles.bodyLeft);
            value(row, 9, data.getFeDesc(), styles.bodyLeft);
            value(row, 10, data.getSeverity(), styles.center);
            value(row, 11, data.getFmDesc(), styles.bodyLeft);
            value(row, 12, data.getFcDesc(), styles.bodyLeft);
            value(row, 13, data.getPcDesc(), styles.bodyLeft);
            value(row, 14, data.getOccurrence(), styles.center);
            value(row, 15, data.getDcDesc(), styles.bodyLeft);
            value(row, 16, data.getDetection(), styles.center);
            value(row, 17, null, styles.calcCenter);
            value(row, 18, data.getActionDesc(), styles.bodyLeft);
            value(row, 19, data.getActionOwner(), styles.bodyLeft);
            value(row, 20, data.getActionDue(), styles.center);
            value(row, 21, data.getActionStatus(), styles.center);
            value(row, 22, data.getActionTaken(), styles.bodyLeft);
            value(row, 23, data.getActionDoneAt(), styles.center);
            value(row, 24, data.getPostSeverity(), styles.center);
            value(row, 25, data.getPostOccurrence(), styles.center);
            value(row, 26, data.getPostDetection(), styles.center);
            value(row, 27, null, styles.calcCenter);
            value(row, 28, data.getRemark(), styles.bodyLeft);
        }
    }

    private boolean calcColumn(boolean pfmea, int column) {
        return pfmea ? (column == 18 || column == 28) : (column == 17 || column == 27);
    }

    /* ============================================================ AP 矩阵页 */

    private void buildApMatrix(XSSFWorkbook workbook, Styles styles) {
        XSSFSheet sheet = workbook.createSheet("AP矩阵");
        sheet.setTabColor(new XSSFColor(new byte[]{(byte) 0xC0, 0, 0}, null));
        sheet.setDisplayGridlines(false);
        sheet.setColumnWidth(0, 7 * 256);
        sheet.setColumnWidth(1, 7 * 256);
        sheet.setColumnWidth(2, 7 * 256);
        sheet.setColumnWidth(3, 8 * 256);
        sheet.setColumnWidth(4, 14 * 256);
        sheet.setColumnWidth(5, 30 * 256);

        Row title = sheet.createRow(0);
        title.setHeightInPoints(26);
        merged(sheet, title, 0, 5, "AP 行动优先级矩阵（1000 组合展开表）", styles.sheetTitle);
        Row subtitle = sheet.createRow(1);
        subtitle.setHeightInPoints(20);
        merged(sheet, subtitle, 0, 5, "查表方式：S × 100 + O × 10 + D → 唯一键 → AP。表单的 AP 列按本表自动查找。",
                styles.info);
        Row note = sheet.createRow(2);
        note.setHeightInPoints(34);
        merged(sheet, note, 0, 5,
                "提示：本表按公开资料整理的区间规则展开，仅供演示与内部培训。正式使用前请按 AIAG-VDA 手册原表逐格校对；"
                        + "修改 D 列即可改变判定，表单中的 AP 会自动跟随。", styles.note);

        Row header = sheet.createRow(3);
        header.setHeightInPoints(22);
        String[] heads = {"S", "O", "D", "AP", "唯一键", "备注"};
        for (int col = 0; col < heads.length; col++) {
            XSSFCell cell = (XSSFCell) header.createCell(col);
            cell.setCellValue(heads[col]);
            cell.setCellStyle(styles.head);
        }
        int rowIndex = 4;
        for (int s = 1; s <= 10; s++) {
            for (int o = 1; o <= 10; o++) {
                for (int d = 1; d <= 10; d++) {
                    XSSFRow row = sheet.createRow(rowIndex);
                    value(row, 0, s, styles.center);
                    value(row, 1, o, styles.center);
                    value(row, 2, d, styles.center);
                    value(row, 3, apMatrixService.lookup(s, o, d), styles.centerBold);
                    value(row, 4, s * 100 + o * 10 + d, styles.centerMuted);
                    value(row, 5, "", styles.bodyLeft);
                    rowIndex++;
                }
            }
        }
        int last = rowIndex - 1;
        conditionalFill(sheet, 4, last, 3, "H", H_FILL);
        conditionalFill(sheet, 4, last, 3, "M", M_FILL);
        conditionalFill(sheet, 4, last, 3, "L", L_FILL);
        sheet.createFreezePane(0, 4);
        sheet.setAutoFilter(new CellRangeAddress(3, last, 0, 4));

        printA3(sheet, 4);
    }

    /* ============================================================ SOD 准则页 */

    private void buildSod(XSSFWorkbook workbook, Styles styles, boolean pfmea) {
        XSSFSheet sheet = workbook.createSheet("SOD准则");
        sheet.setTabColor(new XSSFColor(new byte[]{(byte) 0xBF, (byte) 0x8F, 0}, null));
        sheet.setDisplayGridlines(false);
        sheet.setColumnWidth(0, 10 * 256);
        sheet.setColumnWidth(1, 7 * 256);
        sheet.setColumnWidth(2, 45 * 256);
        sheet.setColumnWidth(3, 45 * 256);
        sheet.setColumnWidth(4, 22 * 256);

        Row title = sheet.createRow(0);
        title.setHeightInPoints(26);
        merged(sheet, title, 0, 4, pfmea ? "S / O / D 评分准则（过程侧）" : "S / O / D 评分准则（设计侧）",
                styles.sheetTitle);
        Row subtitle = sheet.createRow(1);
        subtitle.setHeightInPoints(20);
        merged(sheet, subtitle, 0, 4, pfmea
                ? "S 与设计共用；O、D 为过程（PFMEA）口径。设计口径见 DFMEA 导出件。"
                : "S 为设计与过程共用；O、D 为设计（DFMEA）口径。过程口径见 PFMEA 导出件。", styles.info);
        Row header = sheet.createRow(2);
        header.setHeightInPoints(22);
        String[] heads = {"维度", "分值", "判定准则", "典型示例 / 预防控制", "备注"};
        for (int col = 0; col < heads.length; col++) {
            XSSFCell cell = (XSSFCell) header.createCell(col);
            cell.setCellValue(heads[col]);
            cell.setCellStyle(styles.head);
        }

        JsonNode data = sod();
        int rowIndex = 3;
        rowIndex = writeSodBlock(sheet, styles, rowIndex, "S 严重度", data.path("s"), false);
        rowIndex = writeSodBlock(sheet, styles, rowIndex,
                pfmea ? "O 发生度（过程）" : "O 发生度（设计）",
                data.path(pfmea ? "oPfmea" : "oDfmea"), true);
        rowIndex = writeSodBlock(sheet, styles, rowIndex,
                pfmea ? "D 探测度（过程）" : "D 探测度（设计）",
                data.path(pfmea ? "dPfmea" : "dDfmea"), false);

        printA3(sheet, 3);
    }

    private int writeSodBlock(XSSFSheet sheet, Styles styles, int startRow, String dimension,
                              JsonNode rows, boolean occurrence) {
        int rowIndex = startRow;
        for (JsonNode item : rows) {
            XSSFRow row = sheet.createRow(rowIndex);
            row.setHeightInPoints(30);
            value(row, 0, dimension, styles.bodyLeft);
            value(row, 1, item.path(0).asInt(), styles.center);
            value(row, 2, item.path(1).asText(""), styles.bodyLeft);
            value(row, 3, occurrence ? "预防控制：" + item.path(2).asText("") : item.path(2).asText(""),
                    styles.bodyLeft);
            value(row, 4, occurrence ? "失效概率 / 发生率：" + item.path(3).asText("")
                    : "检出可能：" + item.path(3).asText(""), styles.bodyLeft);
            if (rowIndex % 2 == 0) {
                for (int col = 0; col < 5; col++) {
                    row.getCell(col).setCellStyle(styles.banded(col));
                }
            }
            rowIndex++;
        }
        return rowIndex;
    }

    /* ============================================================ 数据页 */

    private void buildData(XSSFWorkbook workbook, Styles styles, boolean pfmea, List<FmeaExcelRow> rows) {
        XSSFSheet sheet = workbook.createSheet("数据");
        sheet.setTabColor(new XSSFColor(new byte[]{(byte) 0x54, (byte) 0x82, (byte) 0x35}, null));
        sheet.setDisplayGridlines(false);
        String[] heads = {"序号", "行ID", "结构ID", "结构路径", "特性编号", "特殊特性",
                "S", "O", "D", "AP", "失效影响", "失效模式", "失效原因",
                "现行预防控制", "现行探测控制", "措施后S", "措施后O", "措施后D", "措施后AP",
                "状态", "责任人", "备注"};
        double[] widths = {5, 12, 10, 26, 12, 8, 4, 4, 4, 5, 24, 22, 22, 24, 24, 7, 7, 7, 8, 10, 9, 20};
        for (int index = 0; index < widths.length; index++) {
            sheet.setColumnWidth(index, (int) Math.round(widths[index] * 256));
        }
        Row title = sheet.createRow(0);
        title.setHeightInPoints(26);
        merged(sheet, title, 0, heads.length - 1,
                pfmea ? "PFMEA 数据视图（机器可读）" : "DFMEA 数据视图（机器可读）", styles.sheetTitle);
        Row subtitle = sheet.createRow(1);
        subtitle.setHeightInPoints(30);
        merged(sheet, subtitle, 0, heads.length - 1,
                "一行 = 一个失效链（FE + FM + FC）。行ID / 结构ID 与系统数据库一致，可用于回写与差异对比。",
                styles.info);
        Row header = sheet.createRow(2);
        header.setHeightInPoints(30);
        for (int index = 0; index < heads.length; index++) {
            XSSFCell cell = (XSSFCell) header.createCell(index);
            cell.setCellValue(heads[index]);
            cell.setCellStyle(styles.head);
        }
        int rowIndex = 3;
        for (FmeaExcelRow data : rows) {
            XSSFRow row = sheet.createRow(rowIndex);
            row.setHeightInPoints(34);
            value(row, 0, data.getSeq(), styles.center);
            value(row, 1, data.getRowId(), styles.centerMuted);
            value(row, 2, data.getStructureId(), styles.centerMuted);
            value(row, 3, data.getStructurePath(), styles.bodyLeft);
            value(row, 4, data.getCharNo(), styles.center);
            value(row, 5, data.getSpecialSymbol(), styles.center);
            value(row, 6, data.getSeverity(), styles.center);
            value(row, 7, data.getOccurrence(), styles.center);
            value(row, 8, data.getDetection(), styles.center);
            value(row, 9, data.getAp(), styles.centerBold);
            value(row, 10, data.getFeDesc(), styles.bodyLeft);
            value(row, 11, data.getFmDesc(), styles.bodyLeft);
            value(row, 12, data.getFcDesc(), styles.bodyLeft);
            value(row, 13, data.getPcDesc(), styles.bodyLeft);
            value(row, 14, data.getDcDesc(), styles.bodyLeft);
            value(row, 15, data.getPostSeverity(), styles.center);
            value(row, 16, data.getPostOccurrence(), styles.center);
            value(row, 17, data.getPostDetection(), styles.center);
            value(row, 18, data.getPostAp(), styles.centerBold);
            value(row, 19, data.getActionStatus(), styles.center);
            value(row, 20, data.getActionOwner(), styles.bodyLeft);
            value(row, 21, data.getRemark(), styles.bodyLeft);
            if ((rowIndex - 3) % 2 == 1) {
                for (int col = 0; col < heads.length; col++) {
                    if (row.getCell(col) != null) {
                        row.getCell(col).setCellStyle(styles.banded(col));
                    }
                }
            }
            rowIndex++;
        }
        sheet.createFreezePane(4, 3);
        sheet.setAutoFilter(new CellRangeAddress(2, Math.max(2, rowIndex - 1), 0, heads.length - 1));

        printA4Landscape(sheet, 3);
    }

    /* ============================================================ 特殊特性页 */

    /** 4M 要素失效来源：主表不单列，集中在本页供追溯与复用。 */
    private void buildElementSources(XSSFWorkbook workbook, Styles styles, FmeaHeader header) {
        List<FmeaStructure> structures = structureMapper.selectList(
                Wrappers.<FmeaStructure>lambdaQuery().eq(FmeaStructure::getFmeaId, header.getId()));
        Map<Long, FmeaStructure> byId = new LinkedHashMap<>();
        structures.forEach(node -> byId.put(node.getId(), node));
        List<FmeaRow> rows = rowMapper.selectList(Wrappers.<FmeaRow>lambdaQuery()
                .eq(FmeaRow::getFmeaId, header.getId()).orderByAsc(FmeaRow::getSeq));
        List<FmeaRowLinkView> references = referenceService.resolveCanvas(header, structures, rows);
        Map<Long, Long> linkedCounts = new HashMap<>();
        references.stream().filter(reference -> "CAUSE".equals(reference.linkType()))
                .filter(reference -> reference.targetRowId() != null)
                .forEach(reference -> linkedCounts.merge(reference.targetRowId(), 1L, Long::sum));

        XSSFSheet sheet = workbook.createSheet("要素失效来源");
        sheet.setDisplayGridlines(false);
        String[] heads = {"4M", "工作要素", "要素失效", "S", "O", "D", "PC", "DC", "被引用次数"};
        double[] widths = {6, 22, 36, 5, 5, 5, 30, 30, 10};
        for (int index = 0; index < widths.length; index++) {
            sheet.setColumnWidth(index, (int) Math.round(widths[index] * 256));
        }
        Row title = sheet.createRow(0);
        title.setHeightInPoints(26);
        merged(sheet, title, 0, heads.length - 1, "要素失效来源（4M）", styles.sheetTitle);
        Row subtitle = sheet.createRow(1);
        subtitle.setHeightInPoints(22);
        merged(sheet, subtitle, 0, heads.length - 1,
                "这些行只作为工序 FM 的失效原因来源；主表通过 [引用] 行展开。", styles.info);
        Row headRow = sheet.createRow(2);
        headRow.setHeightInPoints(22);
        for (int index = 0; index < heads.length; index++) {
            XSSFCell cell = (XSSFCell) headRow.createCell(index);
            cell.setCellValue(heads[index]);
            cell.setCellStyle(styles.head);
        }

        Map<String, List<FmeaRow>> groups = new LinkedHashMap<>();
        for (FmeaRow row : rows) {
            FmeaStructure node = byId.get(row.getStructureId());
            if (node == null || !"工作要素".equals(node.getNodeType())) continue;
            String text = StringUtils.hasText(row.getFmDesc()) ? row.getFmDesc() : row.getFcDesc();
            if (!StringUtils.hasText(text)) continue;
            groups.computeIfAbsent(node.getId() + "|" + text, key -> new ArrayList<>()).add(row);
        }
        int rowIndex = 3;
        for (List<FmeaRow> group : groups.values()) {
            FmeaRow sample = group.get(0);
            FmeaStructure node = byId.get(sample.getStructureId());
            XSSFRow row = sheet.createRow(rowIndex++);
            row.setHeightInPoints(30);
            value(row, 0, node == null ? null : node.getWorkElementCategory(), styles.center);
            value(row, 1, node == null ? null : node.getName(), styles.bodyLeft);
            value(row, 2, StringUtils.hasText(sample.getFmDesc()) ? sample.getFmDesc() : sample.getFcDesc(),
                    styles.bodyLeft);
            value(row, 3, score(group, FmeaRow::getSeverity), styles.center);
            value(row, 4, score(group, FmeaRow::getOccurrence), styles.center);
            value(row, 5, score(group, FmeaRow::getDetection), styles.center);
            value(row, 6, distinctText(group, FmeaRow::getPcDesc), styles.bodyLeft);
            value(row, 7, distinctText(group, FmeaRow::getDcDesc), styles.bodyLeft);
            long linked = group.stream().mapToLong(item -> linkedCounts.getOrDefault(item.getId(), 0L)).sum();
            value(row, 8, linked == 0 ? "0" : String.valueOf(linked), styles.center);
        }
    }

    private String score(List<FmeaRow> rows, java.util.function.Function<FmeaRow, Integer> getter) {
        Integer value = rows.stream().map(getter).filter(Objects::nonNull).max(Integer::compareTo).orElse(null);
        return value == null ? null : String.valueOf(value);
    }

    private String distinctText(List<FmeaRow> rows,
                                java.util.function.Function<FmeaRow, String> getter) {
        return joinTexts(rows.stream().map(getter).filter(StringUtils::hasText).distinct().toList());
    }

    private void buildSpecialChars(XSSFWorkbook workbook, Styles styles, boolean pfmea,
                                   List<FmeaExcelRow> rows) {
        XSSFSheet sheet = workbook.createSheet("特殊特性清单");
        sheet.setTabColor(new XSSFColor(new byte[]{(byte) 0x70, (byte) 0x30, (byte) 0xA0}, null));
        sheet.setDisplayGridlines(false);
        String[] heads = {"特性编号", "特殊特性", "关联结构", "失效影响", "失效模式", "责任人", "说明"};
        double[] widths = {14, 9, 30, 28, 26, 10, 26};
        for (int index = 0; index < widths.length; index++) {
            sheet.setColumnWidth(index, (int) Math.round(widths[index] * 256));
        }
        Row title = sheet.createRow(0);
        title.setHeightInPoints(26);
        merged(sheet, title, 0, heads.length - 1, pfmea ? "过程特殊特性清单" : "产品特殊特性清单",
                styles.sheetTitle);
        Row subtitle = sheet.createRow(1);
        subtitle.setHeightInPoints(22);
        merged(sheet, subtitle, 0, heads.length - 1,
                "本页是分析行的筛选视图，不是第二份手工表；修改请回到 FMEA 工作台。", styles.info);
        Row header = sheet.createRow(2);
        header.setHeightInPoints(22);
        for (int index = 0; index < heads.length; index++) {
            XSSFCell cell = (XSSFCell) header.createCell(index);
            cell.setCellValue(heads[index]);
            cell.setCellStyle(styles.head);
        }
        Map<String, FmeaExcelRow> unique = new LinkedHashMap<>();
        for (FmeaExcelRow row : rows) {
            if (StringUtils.hasText(row.getCharNo())) {
                unique.putIfAbsent(row.getCharNo(), row);
            }
        }
        int rowIndex = 3;
        for (FmeaExcelRow data : unique.values()) {
            XSSFRow row = sheet.createRow(rowIndex);
            row.setHeightInPoints(34);
            value(row, 0, data.getCharNo(), styles.center);
            value(row, 1, data.getSpecialSymbol(), styles.center);
            value(row, 2, data.getStructurePath(), styles.bodyLeft);
            value(row, 3, data.getFeDesc(), styles.bodyLeft);
            value(row, 4, data.getFmDesc(), styles.bodyLeft);
            value(row, 5, data.getActionOwner(), styles.center);
            value(row, 6, data.getRemark(), styles.bodyLeft);
            rowIndex++;
        }
        if (unique.isEmpty()) {
            XSSFRow row = sheet.createRow(3);
            merged(sheet, row, 0, heads.length - 1,
                    "尚未填写特性编号。在 FMEA 工作台给分析行补上特性编号后，本页会自动出现。", styles.note);
        }

        printA4Landscape(sheet, 3);
    }

    /* ============================================================ 共用样式与工具 */

    private String projectInfo(FmeaHeader header, boolean pfmea) {
        ApqpProject project = header.getProjectId() == null ? null
                : projectMapper.selectById(header.getProjectId());
        String projectText = project == null ? "—"
                : (Objects.toString(project.getCode(), "") + " " + Objects.toString(project.getName(), "")).trim();
        String part = project == null || !StringUtils.hasText(project.getPartNo()) ? "—" : project.getPartNo();
        return "项目：" + projectText + " ｜ 零件号：" + part
                + " ｜ " + (pfmea ? "过程：本厂制造与测试" : "产品：见产品结构树")
                + " ｜ 版本：" + Objects.toString(header.getRevision(), "V1.0")
                + " ｜ 编制：＿＿＿ ｜ 审核：＿＿＿ ｜ 批准：＿＿＿ ｜ 日期：" + LocalDate.now();
    }

    private JsonNode sod() {
        JsonNode local = sodCriteria;
        if (local == null) {
            try (InputStream input = FmeaExportService.class.getResourceAsStream("/fmea/sod-criteria.json")) {
                if (input == null) {
                    throw new BizException("缺少 SOD 准则数据文件");
                }
                local = objectMapper.readTree(input);
                sodCriteria = local;
            } catch (IOException exception) {
                throw new BizException("读取 SOD 准则失败：" + exception.getMessage());
            }
        }
        return local;
    }

    private void value(Row row, int column, Object value, CellStyle style) {
        XSSFCell cell = row.getCell(column) == null
                ? (XSSFCell) row.createCell(column) : (XSSFCell) row.getCell(column);
        if (value == null) {
            cell.setBlank();
        } else if (value instanceof Number number) {
            cell.setCellValue(number.doubleValue());
        } else {
            cell.setCellValue(value.toString());
        }
        cell.setCellStyle(style);
    }

    private void merged(XSSFSheet sheet, Row row, int firstColumn, int lastColumn,
                        String text, CellStyle style) {
        sheet.addMergedRegion(new CellRangeAddress(row.getRowNum(), row.getRowNum(),
                firstColumn, lastColumn));
        XSSFCell cell = (XSSFCell) row.createCell(firstColumn);
        cell.setCellValue(text);
        cell.setCellStyle(style);
    }

    private void conditionalFill(XSSFSheet sheet, int firstRow, int lastRow, int column,
                                 String value, byte[] color) {
        SheetConditionalFormatting formatting = sheet.getSheetConditionalFormatting();
        ConditionalFormattingRule rule = formatting.createConditionalFormattingRule(
                ComparisonOperator.EQUAL, "\"" + value + "\"");
        PatternFormatting pattern = rule.createPatternFormatting();
        pattern.setFillPattern(PatternFormatting.SOLID_FOREGROUND);
        // 条件格式里 SOLID 前景才是可见色，背景色同时设一份兼容不同阅读器
        pattern.setFillForegroundColor(new XSSFColor(color, null));
        pattern.setFillBackgroundColor(new XSSFColor(color, null));
        formatting.addConditionalFormatting(
                new CellRangeAddress[]{new CellRangeAddress(firstRow, lastRow, column, column)}, rule);
    }

    private void addListValidation(XSSFSheet sheet, int firstRow, int lastRow, int column,
                                   String... values) {
        XSSFDataValidationHelper helper = new XSSFDataValidationHelper(sheet);
        DataValidationConstraint constraint = helper.createExplicitListConstraint(values);
        DataValidation validation = helper.createValidation(constraint,
                new CellRangeAddressList(firstRow, lastRow, column, column));
        validation.setShowErrorBox(true);
        validation.setErrorStyle(DataValidation.ErrorStyle.STOP);
        // XSSF 的 showDropDown 语义是「隐藏箭头」，传 false 才保留下拉
        validation.setSuppressDropDownArrow(false);
        validation.setEmptyCellAllowed(true);
        sheet.addValidationData(validation);
    }

    private void addScoreValidation(XSSFSheet sheet, int firstRow, int lastRow, int column) {
        XSSFDataValidationHelper helper = new XSSFDataValidationHelper(sheet);
        DataValidationConstraint constraint = helper.createNumericConstraint(
                DataValidationConstraint.ValidationType.INTEGER,
                DataValidationConstraint.OperatorType.BETWEEN, "1", "10");
        DataValidation validation = helper.createValidation(constraint,
                new CellRangeAddressList(firstRow, lastRow, column, column));
        validation.setShowErrorBox(true);
        validation.setErrorStyle(DataValidation.ErrorStyle.STOP);
        validation.setEmptyCellAllowed(true);
        sheet.addValidationData(validation);
    }

    private void printA3(XSSFSheet sheet, int repeatRows) {
        PrintSetup setup = sheet.getPrintSetup();
        setup.setPaperSize((short) 8); // 8 = A3
        setup.setLandscape(true);
        setup.setFitWidth((short) 1);
        setup.setFitHeight((short) 0);
        sheet.setFitToPage(true);
        sheet.setAutobreaks(true);
        sheet.setMargin(PageMargin.LEFT, 0.4);
        sheet.setMargin(PageMargin.RIGHT, 0.4);
        sheet.setMargin(PageMargin.TOP, 0.5);
        sheet.setMargin(PageMargin.BOTTOM, 0.5);
        sheet.setHorizontallyCenter(true);
        if (repeatRows > 0) {
            sheet.setRepeatingRows(new CellRangeAddress(0, repeatRows - 1, -1, -1));
        }
    }

    private void printA4Landscape(XSSFSheet sheet, int repeatRows) {
        PrintSetup setup = sheet.getPrintSetup();
        setup.setPaperSize((short) 9); // 9 = A4
        setup.setLandscape(true);
        setup.setFitWidth((short) 1);
        setup.setFitHeight((short) 0);
        sheet.setFitToPage(true);
        sheet.setAutobreaks(true);
        sheet.setMargin(PageMargin.LEFT, 0.5);
        sheet.setMargin(PageMargin.RIGHT, 0.5);
        sheet.setMargin(PageMargin.TOP, 0.6);
        sheet.setMargin(PageMargin.BOTTOM, 0.6);
        sheet.setHorizontallyCenter(true);
        if (repeatRows > 0) {
            sheet.setRepeatingRows(new CellRangeAddress(0, repeatRows - 1, -1, -1));
        }
    }

    /** 样式集合：与模板同一套字号、色号与边框。 */
    private static final class Styles {
        final CellStyle title;
        final CellStyle sheetTitle;
        final CellStyle info;
        final CellStyle group;
        final CellStyle head;
        final CellStyle bodyLeft;
        final CellStyle center;
        final CellStyle centerBold;
        final CellStyle centerMuted;
        final CellStyle calc;
        final CellStyle calcCenter;
        final CellStyle note;
        final CellStyle[] banded;

        Styles(XSSFWorkbook workbook) {
            title = style(workbook, 15, true, NAVY, null, HorizontalAlignment.CENTER, false);
            sheetTitle = style(workbook, 15, true, NAVY, null, HorizontalAlignment.LEFT, false);
            info = style(workbook, 9.5, false, MUTED, null, HorizontalAlignment.LEFT, false);
            group = style(workbook, 9, true, new byte[]{(byte) 0xFF, (byte) 0xFF, (byte) 0xFF},
                    NAVY, HorizontalAlignment.CENTER, true);
            head = style(workbook, 8.5, true, NAVY, HEAD_FILL, HorizontalAlignment.CENTER, true);
            bodyLeft = style(workbook, 8.5, false, INK, null, HorizontalAlignment.LEFT, true);
            center = style(workbook, 8.5, false, INK, null, HorizontalAlignment.CENTER, true);
            centerBold = style(workbook, 8.5, true, INK, null, HorizontalAlignment.CENTER, true);
            centerMuted = style(workbook, 8, false, MUTED, null, HorizontalAlignment.CENTER, true);
            calc = style(workbook, 8.5, false, INK, CALC_FILL, HorizontalAlignment.LEFT, true);
            calcCenter = style(workbook, 8.5, true, INK, CALC_FILL, HorizontalAlignment.CENTER, true);
            note = style(workbook, 8.5, false, NOTE_INK, NOTE_FILL, HorizontalAlignment.LEFT, true);
            banded = new CellStyle[]{
                    band(workbook, 8.5, INK, BAND_FILL, HorizontalAlignment.LEFT),
                    band(workbook, 8.5, INK, BAND_FILL, HorizontalAlignment.CENTER),
                    band(workbook, 8.5, INK, BAND_FILL, HorizontalAlignment.CENTER),
                    band(workbook, 8.5, INK, BAND_FILL, HorizontalAlignment.LEFT),
                    band(workbook, 8.5, INK, BAND_FILL, HorizontalAlignment.CENTER)
            };
        }

        CellStyle banded(int column) {
            return banded[Math.min(column, 4)];
        }

        private static CellStyle band(XSSFWorkbook workbook, double size, byte[] color,
                                      byte[] fill, HorizontalAlignment alignment) {
            return style(workbook, size, false, color, fill, alignment, true);
        }

        private static CellStyle style(XSSFWorkbook workbook, double size, boolean bold,
                                       byte[] fontColor, byte[] fill, HorizontalAlignment alignment,
                                       boolean border) {
            XSSFCellStyle style = workbook.createCellStyle();
            XSSFFont font = workbook.createFont();
            font.setFontName(FONT);
            font.setFontHeightInPoints((short) Math.round(size));
            font.setBold(bold);
            font.setColor(new XSSFColor(fontColor, null));
            style.setFont(font);
            style.setAlignment(alignment);
            style.setVerticalAlignment(VerticalAlignment.CENTER);
            style.setWrapText(true);
            if (fill != null) {
                style.setFillForegroundColor(new XSSFColor(fill, null));
                style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            }
            if (border) {
                style.setBorderTop(BorderStyle.THIN);
                style.setBorderBottom(BorderStyle.THIN);
                style.setBorderLeft(BorderStyle.THIN);
                style.setBorderRight(BorderStyle.THIN);
                XSSFColor borderColor = new XSSFColor(BORDER, null);
                style.setTopBorderColor(borderColor);
                style.setBottomBorderColor(borderColor);
                style.setLeftBorderColor(borderColor);
                style.setRightBorderColor(borderColor);
            }
            return style;
        }
    }

    /* ============================================================ 结构链 */

    private List<FmeaStructure> chainOf(Long structureId, Map<Long, FmeaStructure> byId) {
        List<FmeaStructure> chain = new ArrayList<>();
        FmeaStructure node = structureId == null ? null : byId.get(structureId);
        int guard = 0;
        while (node != null && guard++ < 20) {
            chain.add(0, node);
            node = node.getParentId() == null ? null : byId.get(node.getParentId());
        }
        return chain;
    }

    private String nameAt(List<FmeaStructure> chain, int index) {
        return index < chain.size() ? chain.get(index).getName() : null;
    }

    private String functionAt(List<FmeaStructure> chain, int index) {
        if (index >= chain.size()) {
            return null;
        }
        FmeaStructure node = chain.get(index);
        if (!StringUtils.hasText(node.getFunctionDesc())) {
            return StringUtils.hasText(node.getRequirement()) ? "要求：" + node.getRequirement() : null;
        }
        return StringUtils.hasText(node.getRequirement())
                ? node.getFunctionDesc() + "（要求：" + node.getRequirement() + "）"
                : node.getFunctionDesc();
    }
}
