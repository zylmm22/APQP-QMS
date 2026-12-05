package com.apqp.tools.ppap.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.project.service.ProjectLifecycleService;
import com.apqp.tools.cp.entity.ControlPlan;
import com.apqp.tools.cp.entity.CpRow;
import com.apqp.tools.cp.mapper.ControlPlanMapper;
import com.apqp.tools.cp.mapper.CpRowMapper;
import com.apqp.tools.excel.CpExcelRow;
import com.apqp.tools.excel.ExcelExportService;
import com.apqp.tools.excel.FmeaExcelRow;
import com.apqp.tools.excel.PpapExcelRow;
import com.apqp.tools.fmea.entity.FmeaHeader;
import com.apqp.tools.fmea.entity.FmeaRow;
import com.apqp.tools.fmea.entity.FmeaStructure;
import com.apqp.tools.fmea.mapper.FmeaHeaderMapper;
import com.apqp.tools.fmea.mapper.FmeaRowMapper;
import com.apqp.tools.fmea.mapper.FmeaStructureMapper;
import com.apqp.tools.ppap.dto.PackageResult;
import com.apqp.tools.ppap.dto.PpapView;
import com.apqp.tools.ppap.entity.PpapElement;
import com.apqp.tools.ppap.entity.PpapPackage;
import com.apqp.tools.ppap.entity.PpapSubmission;
import com.apqp.tools.ppap.mapper.PpapElementMapper;
import com.apqp.tools.ppap.mapper.PpapPackageMapper;
import com.apqp.tools.ppap.mapper.PpapSubmissionMapper;
import com.apqp.tools.project.entity.ApqpProject;
import com.apqp.tools.project.mapper.ApqpProjectMapper;
import com.apqp.tools.apqp.entity.ApqpDeliverable;
import com.apqp.tools.apqp.mapper.ApqpDeliverableMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * PPAP 交付物引擎。
 *
 * <p>打包内容：控制计划、PFMEA、PPAP 要素清单，均为 EasyExcel 生成的真实 xlsx；
 * 另附 manifest.json（逐文件 SHA-256）与 README.txt，整体打成 ZIP。</p>
 */
@Service
@RequiredArgsConstructor
public class PpapService {

    private static final Set<String> ELEMENT_STATUS = Set.of("未完成", "进行中", "已完成", "不适用");

    private final PpapSubmissionMapper submissionMapper;
    private final PpapElementMapper elementMapper;
    private final PpapPackageMapper packageMapper;
    private final ControlPlanMapper planMapper;
    private final CpRowMapper cpRowMapper;
    private final FmeaHeaderMapper fmeaHeaderMapper;
    private final FmeaRowMapper fmeaRowMapper;
    private final FmeaStructureMapper fmeaStructureMapper;
    private final ApqpProjectMapper projectMapper;
    private final ExcelExportService excelExportService;
    private final ApqpDeliverableMapper deliverableMapper;
    private final com.apqp.tools.fmea.export.FmeaExportService fmeaExportService;
    private final ProjectLifecycleService projectLifecycleService;
    private final ProjectAccessService projectAccessService;

    public PpapView view(Long projectId) {
        projectAccessService.requireMember(projectId);
        PpapSubmission submission = requireSubmission(projectId);
        List<PpapElement> elements = elementMapper.selectList(Wrappers.<PpapElement>lambdaQuery()
                .eq(PpapElement::getProjectId, projectId)
                .orderByAsc(PpapElement::getElementNo));
        int level = submission.getLevel() == null ? 3 : submission.getLevel();

        List<String> missing = new ArrayList<>();
        int required = 0;
        int completed = 0;
        for (PpapElement element : elements) {
            boolean isRequired = element.getIsRequired() != null && element.getIsRequired() == 1
                    && level >= (element.getMinLevel() == null ? 1 : element.getMinLevel());
            if (isRequired) {
                required++;
                if ("已完成".equals(element.getStatus()) || "不适用".equals(element.getStatus())) {
                    completed++;
                } else {
                    missing.add(element.getElementNo() + " " + element.getName());
                }
            }
        }
        return new PpapView(submission, elements, required, completed, missing,
                required > 0 && missing.isEmpty());
    }

    @Transactional
    public void updateLevel(Long projectId, Integer level) {
        if (level == null || level < 1 || level > 5) {
            throw new BizException("提交等级只能是 1-5");
        }
        projectLifecycleService.beginBusinessWrite(projectId);
        PpapSubmission submission = requireSubmission(projectId);
        submission.setLevel(level);
        submissionMapper.updateById(submission);
    }

    @Transactional
    public void updateElement(Long id, String status, String evidence, String note) {
        PpapElement element = elementMapper.selectById(id);
        if (element == null) {
            throw new BizException(404, "PPAP 要素不存在");
        }
        projectLifecycleService.beginBusinessWrite(element.getProjectId());
        element = elementMapper.selectById(id);
        if (element == null) {
            throw new BizException(404, "PPAP 要素不存在");
        }
        if (status != null && !ELEMENT_STATUS.contains(status)) {
            throw new BizException("要素状态只能是 未完成 / 进行中 / 已完成 / 不适用");
        }
        if (status != null) {
            element.setStatus(status);
        }
        element.setEvidence(evidence);
        element.setNote(note);
        elementMapper.updateById(element);
    }

    @Transactional
    public void submit(Long projectId, String operator) {
        projectLifecycleService.beginBusinessWrite(projectId);
        PpapView current = view(projectId);
        if (!current.ready()) {
            throw new BizException("还有 " + current.missing().size()
                    + " 项必交要素未完成：" + String.join("；", current.missing()));
        }
        // 提交与打包的口径必须一致：前置阶段成果没归档就提交，等于给空壳 PSW 签了字
        GateState gateState = gate(projectId);
        if (!gateState.unlocked()) {
            throw new BizException(gateState.reason());
        }
        PpapSubmission submission = current.submission();
        submission.setStatus("已提交");
        submission.setRequestedBy(operator);
        submission.setRequestedAt(LocalDateTime.now());
        submissionMapper.updateById(submission);
    }

    /* ------------------------------------------------------- 门禁 */

    /**
     * PPAP 导出前的门禁。
     *
     * <p>PPAP 是「前面几个阶段的成果汇总」：阶段 1–3 的必选交付物没有全部批准归档，
     * 导出出来的 PPAP 包就是空壳——控制计划还没批、PFMEA 还没批，PSW 却已经签发。
     * 因此未满足时只开放只读预览，导出 / 打包一律拒绝。</p>
     */
    public record GateState(boolean unlocked, String reason, List<String> blocking,
                            int approvedRequired, int totalRequired) {
    }

    public GateState gate(Long projectId) {
        projectAccessService.requireMember(projectId);
        // PPAP 位于阶段 4，前置阶段为 1–3
        List<ApqpDeliverable> deliverables = deliverableMapper.selectList(
                Wrappers.<ApqpDeliverable>lambdaQuery()
                        .eq(ApqpDeliverable::getProjectId, projectId)
                        .lt(ApqpDeliverable::getPhase, 4)
                        .orderByAsc(ApqpDeliverable::getCode));
        List<ApqpDeliverable> required = deliverables.stream()
                .filter(item -> item.getIsRequired() != null && item.getIsRequired() == 1)
                .toList();
        List<String> blocking = required.stream()
                .filter(item -> !"已批准".equals(item.getStatus()))
                .map(item -> item.getCode() + " " + item.getName() + "（" + item.getStatus() + "）")
                .toList();
        int approved = required.size() - blocking.size();
        if (!blocking.isEmpty()) {
            return new GateState(false,
                    "前置阶段（P1–P3）还有 " + blocking.size() + " 项必选交付物未批准归档，"
                            + "PPAP 仅支持只读预览，导出与打包已锁定",
                    blocking, approved, required.size());
        }
        return new GateState(true, "前置阶段交付物已全部批准归档，可导出与打包",
                List.of(), approved, required.size());
    }

    /** 导出 / 打包前的硬性拦截。 */
    private void ensureExportable(Long projectId) {
        GateState state = gate(projectId);
        if (!state.unlocked()) {
            throw new BizException(state.reason() + "：" + String.join("；", state.blocking()));
        }
    }

    /* ------------------------------------------------------- 打包 */

    /** 打包结果 + 可直接下发的 ZIP 字节（一次构建，避免把文件落到临时目录）。 */
    public record PackageBuild(PackageResult result, byte[] zipBytes) {
    }

    @Transactional
    public PackageBuild buildPackage(Long projectId, String operator) {
        projectLifecycleService.beginBusinessWrite(projectId);
        ensureExportable(projectId);
        PpapView current = view(projectId);
        if (!current.ready()) {
            throw new BizException("还有 " + current.missing().size()
                    + " 项必交要素未完成，不能打包：" + String.join("；", current.missing()));
        }

        ApqpProject project = projectMapper.selectById(projectId);
        String projectCode = project == null ? "P" + projectId : project.getCode();

        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("01_控制计划_PRE_LAUNCH.xlsx", cpExcel(projectId, "PRE_LAUNCH"));
        files.put("02_PFMEA.xlsx", fmeaExcel(projectId, "PFMEA"));
        files.put("03_PPAP要素清单.xlsx", ppapExcel(projectId));

        Map<String, String> hashes = new LinkedHashMap<>();
        files.forEach((name, content) -> hashes.put(name, sha256(content)));

        StringBuilder manifest = new StringBuilder();
        manifest.append("{\n");
        manifest.append("  \"project\": \"").append(projectCode).append("\",\n");
        manifest.append("  \"level\": ").append(current.submission().getLevel()).append(",\n");
        manifest.append("  \"generatedAt\": \"").append(LocalDateTime.now()).append("\",\n");
        manifest.append("  \"files\": [\n");
        int index = 0;
        for (Map.Entry<String, String> entry : hashes.entrySet()) {
            manifest.append("    {\"name\": \"").append(entry.getKey())
                    .append("\", \"sha256\": \"").append(entry.getValue())
                    .append("\", \"bytes\": ").append(files.get(entry.getKey()).length).append("}");
            if (++index < hashes.size()) {
                manifest.append(',');
            }
            manifest.append('\n');
        }
        manifest.append("  ]\n}\n");
        byte[] manifestBytes = manifest.toString().getBytes(StandardCharsets.UTF_8);
        files.put("manifest.json", manifestBytes);
        files.put("README.txt", ("PPAP 提交包\n项目：" + projectCode
                + "\n提交等级：" + current.submission().getLevel()
                + "\n必交要素：" + current.requiredCount() + " 项，已完成 " + current.completedCount()
                + "\n生成时间：" + LocalDateTime.now()
                + "\n\n每个文件的 SHA-256 见 manifest.json；包哈希见打包记录。\n")
                .getBytes(StandardCharsets.UTF_8));

        byte[] zipBytes = zip(files);
        String pkgHash = sha256(zipBytes);
        String zipName = projectCode + "_PPAP_"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + ".zip";

        PpapPackage record = new PpapPackage();
        record.setProjectId(projectId);
        record.setLevel(current.submission().getLevel());
        record.setFileCount(files.size());
        record.setManifest(manifest.toString());
        record.setPkgHash(pkgHash);
        record.setZipName(zipName);
        record.setCreatedBy(operator);
        packageMapper.insert(record);

        return new PackageBuild(
                new PackageResult(record.getId(), zipName, files.size(), pkgHash,
                        new ArrayList<>(files.keySet())),
                zipBytes);
    }

    /* ------------------------------------------------------- Excel */

    /** 导出控制计划 Excel（供 PPAP 打包与单独下载共用）。 */
    public byte[] exportControlPlan(Long projectId, String stage) {
        ensureExportable(projectId);
        return cpExcel(projectId, stage);
    }

    /** 导出 FMEA Excel。 */
    public byte[] exportFmea(Long projectId, String type) {
        ensureExportable(projectId);
        return fmeaExcel(projectId, type);
    }

    private byte[] cpExcel(Long projectId, String stage) {
        ControlPlan plan = planMapper.selectOne(Wrappers.<ControlPlan>lambdaQuery()
                .eq(ControlPlan::getProjectId, projectId)
                .eq(ControlPlan::getStage, stage));
        // 不能跨阶段兜底取任意一份 CP：PPAP 包里装的必须是本阶段的控制计划，
        // 静默装错阶段比缺文件更糟——审阅人以为看到的是 PRE_LAUNCH，实际是试生产版。
        if (plan == null) {
            throw new BizException("未找到阶段 " + stage + " 的控制计划，不能导出或打包；"
                    + "请先完成该阶段控制计划");
        }
        List<CpExcelRow> rows = new ArrayList<>();
        List<CpRow> cpRows = cpRowMapper.selectList(Wrappers.<CpRow>lambdaQuery()
                .eq(CpRow::getCpId, plan.getId())
                .orderByAsc(CpRow::getSeq));
        for (CpRow row : cpRows) {
            CpExcelRow excel = new CpExcelRow();
            excel.setSeq(row.getSeq());
            excel.setStepNo(row.getStepNo());
            excel.setStepName(row.getStepName());
            excel.setProcessChar(row.getProcessChar());
            excel.setSpecialSymbol(row.getSpecialSymbol());
            excel.setProductChar(row.getProductChar());
            excel.setSpecTol(row.getSpecTol());
            excel.setControlMethod(row.getControlMethod());
            excel.setSampleSize(row.getSampleSize());
            excel.setFrequency(frequency(row));
            excel.setControlMethodType(row.getControlMethodType());
            excel.setSpcChartType(row.getSpcApplied() != null && row.getSpcApplied() == 1
                    ? row.getSpcChartType() : null);
            excel.setReactionPlan(row.getReactionPlan());
            rows.add(excel);
        }
        return excelExportService.export("控制计划", CpExcelRow.class, rows);
    }

    private byte[] fmeaExcel(Long projectId, String type) {
        FmeaHeader header = fmeaHeaderMapper.selectOne(Wrappers.<FmeaHeader>lambdaQuery()
                .eq(FmeaHeader::getProjectId, projectId)
                .eq(FmeaHeader::getFmeaType, type));
        // 与 FMEA 页面导出用同一套 30 列，避免两处口径分叉
        if (header == null) {
            // 空表会让 PPAP 包看起来"有这份文件"，实际上什么都没有，必须明确报错。
            throw new BizException("该项目还没有" + type + "，不能导出或打包空表；请先在 FMEA 页面完成"
                    + "并发布");
        }
        return fmeaExportService.exportWith(header, type);
    }

    private byte[] ppapExcel(Long projectId) {
        List<PpapExcelRow> rows = new ArrayList<>();
        for (PpapElement element : view(projectId).elements()) {
            PpapExcelRow excel = new PpapExcelRow();
            excel.setElementNo(element.getElementNo());
            excel.setName(element.getName());
            excel.setRequired(element.getIsRequired() != null && element.getIsRequired() == 1 ? "必交" : "选交");
            excel.setMinLevel(element.getMinLevel());
            excel.setStatus(element.getStatus());
            excel.setEvidence(StringUtils.hasText(element.getEvidence())
                    ? element.getEvidence() : element.getNote());
            rows.add(excel);
        }
        return excelExportService.export("PPAP 要素", PpapExcelRow.class, rows);
    }

    private String frequency(CpRow row) {
        if (row.getFreqValue() == null) {
            return row.getFreqTrigger();
        }
        String unit = row.getFreqUnit() == null ? "" : row.getFreqUnit();
        String base = row.getFreqValue() + unit;
        return StringUtils.hasText(row.getFreqTrigger())
                ? base + "（" + row.getFreqTrigger() + "）" : base;
    }

    private PpapSubmission requireSubmission(Long projectId) {
        PpapSubmission submission = submissionMapper.selectOne(
                Wrappers.<PpapSubmission>lambdaQuery().eq(PpapSubmission::getProjectId, projectId));
        if (submission == null) {
            throw new BizException(404, "该项目还没有 PPAP 提交记录");
        }
        return submission;
    }

    private static byte[] zip(Map<String, byte[]> files) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, byte[]> entry : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        } catch (java.io.IOException exception) {
            throw new BizException("打包失败：" + exception.getMessage());
        }
        return out.toByteArray();
    }

    private static String sha256(byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
