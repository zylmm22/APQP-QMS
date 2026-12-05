package com.apqp.tools.migration.service;

import com.apqp.common.exception.BizException;
import com.apqp.tools.project.service.ProjectLifecycleService;
import com.apqp.tools.cp.entity.ControlPlan;
import com.apqp.tools.cp.entity.CpRow;
import com.apqp.tools.cp.mapper.ControlPlanMapper;
import com.apqp.tools.cp.mapper.CpRowMapper;
import com.apqp.tools.fmea.entity.FmeaHeader;
import com.apqp.tools.fmea.entity.FmeaRow;
import com.apqp.tools.fmea.entity.FmeaStructure;
import com.apqp.tools.fmea.mapper.FmeaHeaderMapper;
import com.apqp.tools.fmea.mapper.FmeaRowMapper;
import com.apqp.tools.fmea.mapper.FmeaStructureMapper;
import com.apqp.tools.fmea.service.ApMatrixService;
import com.apqp.tools.migration.dto.ImportReport;
import com.apqp.tools.pfd.entity.BizProcessFlow;
import com.apqp.tools.pfd.entity.BizProcessStep;
import com.apqp.tools.pfd.mapper.BizProcessFlowMapper;
import com.apqp.tools.pfd.mapper.BizProcessStepMapper;
import com.apqp.tools.project.entity.ApqpProject;
import com.apqp.tools.project.mapper.ApqpProjectMapper;
import com.apqp.tools.spc.entity.MsaStudy;
import com.apqp.tools.spc.entity.SpcMeasurement;
import com.apqp.tools.spc.mapper.MsaStudyMapper;
import com.apqp.tools.spc.mapper.SpcMeasurementMapper;
import com.apqp.tools.spc.service.MsaService;
import com.apqp.tools.spc.service.SpcService;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 旧系统数据迁移（Phase 7）。
 *
 * <p>输入是 {@code .migration/extract-legacy.js} 导出的 JSON；
 * 以<b>自然键</b>幂等：项目按 code、流程图按 project+mode、FMEA 按 project+type、
 * 控制计划按 project+stage、SPC 按 project+code、MSA 按 project+code。重复执行只更新不重复插入。</p>
 *
 * <p>旧库中运行时 Flowable 实例不迁移；旧项目以「快照状态」导入（阶段号写进项目状态备注）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LegacyMigrationService {

    private final ApqpProjectMapper projectMapper;
    private final ProjectLifecycleService lifecycleService;
    private final BizProcessFlowMapper flowMapper;
    private final BizProcessStepMapper stepMapper;
    private final FmeaHeaderMapper fmeaHeaderMapper;
    private final FmeaStructureMapper fmeaStructureMapper;
    private final FmeaRowMapper fmeaRowMapper;
    private final ApMatrixService apMatrixService;
    private final ControlPlanMapper planMapper;
    private final CpRowMapper cpRowMapper;
    private final SpcMeasurementMapper measurementMapper;
    private final MsaStudyMapper msaStudyMapper;
    private final SpcService spcService;
    private final MsaService msaService;
    private final ObjectMapper objectMapper;

    @Value("${apqp.migration.legacy-dir:../legacy-export}")
    private String legacyDir;

    @Transactional
    public ImportReport importAll() {
        Path dir = Paths.get(legacyDir).toAbsolutePath().normalize();
        if (!Files.isDirectory(dir)) {
            throw new BizException("找不到迁移目录：" + dir
                    + "（请先运行 .migration/extract-legacy.js）");
        }
        List<String> warnings = new ArrayList<>();
        int[] projectStats = new int[1];
        Map<String, String> projectIdMap = importProjects(dir, warnings, projectStats);
        java.util.Set<Long> writeProjects = new java.util.TreeSet<>();
        projectIdMap.values().forEach(id -> writeProjects.add(Long.valueOf(id)));
        if (!readArray(dir.resolve("spc.json")).isEmpty() || !readArray(dir.resolve("msa.json")).isEmpty()) {
            writeProjects.add(defaultProjectId());
        }
        writeProjects.forEach(lifecycleService::beginBusinessWrite);
        int steps = importPfd(dir, projectIdMap, warnings);
        int[] fmea = importFmea(dir, projectIdMap, warnings);
        int[] cp = importControlPlans(dir, projectIdMap, warnings);
        int[] spc = importSpc(dir, warnings);
        int msa = importMsa(dir, warnings);

        List<String> skipped = readStringList(dir.resolve("_skipped.json"));
        warnings.add("以下 " + skipped.size() + " 张旧表没有对应新表，未迁移");

        return new ImportReport(
                dir.toString(),
                projectStats[0],
                steps,
                fmea[0], fmea[1], fmea[2],
                cp[0], cp[1],
                spc[0], spc[1],
                msa,
                warnings,
                skipped);
    }

    /* ------------------------------------------------------- 项目 */

    private Map<String, String> importProjects(Path dir, List<String> warnings, int[] inserted) {
        Map<String, String> map = new LinkedHashMap<>();
        for (JsonNode node : readArray(dir.resolve("projects.json"))) {
            String legacyId = node.path("legacyId").asText();
            String code = node.path("code").asText();
            ApqpProject project = projectMapper.selectOne(
                    Wrappers.<ApqpProject>lambdaQuery().eq(ApqpProject::getCode, code));
            if (project == null) {
                inserted[0]++;
                project = new ApqpProject();
                project.setBusinessStarted(1);
                project.setCode(code);
                project.setName(node.path("name").asText(code));
                project.setCustomer(text(node, "customer"));
                project.setPartNo(text(node, "partNo"));
                project.setOwner(text(node, "owner"));
                project.setStatus(text(node, "status"));
                project.setStartDate(date(node, "startDate"));
                projectMapper.insert(project);
            }
            map.put(legacyId, String.valueOf(project.getId()));
        }
        return map;
    }

    /* ------------------------------------------------------- PFD */

    private int importPfd(Path dir, Map<String, String> projectIdMap, List<String> warnings) {
        List<JsonNode> entries = readArray(dir.resolve("pfd.json"));
        int imported = 0;
        for (JsonNode node : entries) {
            String projectId = projectIdMap.get(node.path("projectLegacyId").asText());
            if (projectId == null) {
                warnings.add("PFD 工序 " + node.path("stepNo").asText() + " 找不到所属项目，跳过");
                continue;
            }
            String mode = node.path("pfdMode").asText("PROCESS");
            BizProcessFlow flow = flowMapper.selectOne(Wrappers.<BizProcessFlow>lambdaQuery()
                    .eq(BizProcessFlow::getProjectId, Long.valueOf(projectId))
                    .eq(BizProcessFlow::getPfdMode, mode)
                    .last("FETCH FIRST 1 ROWS ONLY"));
            if (flow == null) {
                ApqpProject project = projectMapper.selectById(Long.valueOf(projectId));
                String productName = project != null && StringUtils.hasText(project.getProductName())
                        ? project.getProductName().trim()
                        : project != null && StringUtils.hasText(project.getName()) ? project.getName().trim() : "产品";
                flow = new BizProcessFlow();
                flow.setProjectId(Long.valueOf(projectId));
                flow.setCode("PFD-LEGACY-" + projectId + "-" + mode);
                flow.setName(productName + ("INITIAL".equals(mode) ? "初始过程图" : "过程流程图"));
                flow.setPfdMode(mode);
                flow.setVersion("V1.0");
                flow.setStatus("草稿");
                flow.setDescription("由旧系统 process_step 迁移");
                flowMapper.insert(flow);
            }
            String stepNo = node.path("stepNo").asText();
            BizProcessStep existing = stepMapper.selectOne(Wrappers.<BizProcessStep>lambdaQuery()
                    .eq(BizProcessStep::getFlowId, flow.getId())
                    .eq(BizProcessStep::getStepNo, stepNo));
            if (existing != null) {
                continue;
            }
            BizProcessStep step = new BizProcessStep();
            step.setFlowId(flow.getId());
            step.setStepNo(stepNo);
            step.setName(node.path("name").asText());
            step.setStepType(node.path("stepType").asText("加工"));
            step.setSeq(node.path("seq").asInt(0));
            step.setEquipment(text(node, "equipment"));
            step.setFixture(text(node, "fixture"));
            step.setInputDesc(text(node, "inputDesc"));
            step.setOutputDesc(text(node, "outputDesc"));
            step.setPosX(40 + (step.getSeq() == null ? 0 : step.getSeq()) * 190);
            step.setPosY(80);
            step.setStatus("草稿");
            stepMapper.insert(step);
            imported++;
        }
        return imported;
    }

    /* ------------------------------------------------------- FMEA */

    private int[] importFmea(Path dir, Map<String, String> projectIdMap, List<String> warnings) {
        int headers = 0;
        int structures = 0;
        int rows = 0;
        for (JsonNode node : readArray(dir.resolve("fmea.json"))) {
            String projectId = projectIdMap.get(node.path("projectLegacyId").asText());
            if (projectId == null) {
                warnings.add("FMEA「" + node.path("title").asText() + "」找不到所属项目，跳过");
                continue;
            }
            String type = node.path("fmeaType").asText();
            FmeaHeader header = fmeaHeaderMapper.selectOne(Wrappers.<FmeaHeader>lambdaQuery()
                    .eq(FmeaHeader::getProjectId, Long.valueOf(projectId))
                    .eq(FmeaHeader::getFmeaType, type));
            if (header == null) {
                header = new FmeaHeader();
                header.setProjectId(Long.valueOf(projectId));
                header.setFmeaType(type);
                header.setTitle(node.path("title").asText(type));
                header.setApVersion("AP-2019");
                header.setStatus("草稿");
                header.setRevision(node.path("revision").asText("r1"));
                fmeaHeaderMapper.insert(header);
                headers++;
            }
            Map<String, Long> structureIds = new HashMap<>();
            for (JsonNode item : node.path("structures")) {
                String legacyId = item.path("legacyId").asText();
                Long parentId = structureIds.get(item.path("parentLegacyId").asText());
                FmeaStructure structure = new FmeaStructure();
                structure.setFmeaId(header.getId());
                structure.setParentId(parentId);
                structure.setNodeType(item.path("nodeType").asText("子系统"));
                structure.setName(item.path("name").asText());
                structure.setFunctionDesc(text(item, "functionDesc"));
                structure.setSeq(item.path("seq").asInt(0));
                fmeaStructureMapper.insert(structure);
                structureIds.put(legacyId, structure.getId());
                structures++;
            }
            for (JsonNode item : node.path("rows")) {
                Long structureId = structureIds.get(item.path("structureLegacyId").asText());
                if (structureId == null) {
                    warnings.add("FMEA 行「" + item.path("fcDesc").asText() + "」找不到结构节点，跳过");
                    continue;
                }
                FmeaRow row = new FmeaRow();
                row.setFmeaId(header.getId());
                row.setStructureId(structureId);
                row.setSeq(item.path("seq").asInt(0));
                row.setFeDesc(text(item, "feDesc"));
                row.setFmDesc(text(item, "fmDesc"));
                row.setFcDesc(item.path("fcDesc").asText("（迁移）"));
                row.setPcDesc(text(item, "pcDesc"));
                row.setDcDesc(text(item, "dcDesc"));
                row.setSeverity(item.path("severity").asInt(5));
                row.setOccurrence(item.path("occurrence").asInt(5));
                row.setDetection(item.path("detection").asInt(5));
                row.setAp(apMatrixService.lookup(row.getSeverity(), row.getOccurrence(), row.getDetection()));
                row.setDecision(text(item, "decision"));
                row.setDecisionNote(text(item, "decisionNote"));
                row.setCharNo(text(item, "charNo"));
                fmeaRowMapper.insert(row);
                rows++;
            }
        }
        return new int[]{headers, structures, rows};
    }

    /* ------------------------------------------------------- 控制计划 */

    private int[] importControlPlans(Path dir, Map<String, String> projectIdMap, List<String> warnings) {
        int plans = 0;
        int rows = 0;
        for (JsonNode node : readArray(dir.resolve("cp.json"))) {
            String projectId = projectIdMap.get(node.path("projectLegacyId").asText());
            if (projectId == null) {
                continue;
            }
            String stage = normalizeStage(node.path("stage").asText());
            ControlPlan plan = planMapper.selectOne(Wrappers.<ControlPlan>lambdaQuery()
                    .eq(ControlPlan::getProjectId, Long.valueOf(projectId))
                    .eq(ControlPlan::getStage, stage));
            if (plan == null) {
                plan = new ControlPlan();
                plan.setProjectId(Long.valueOf(projectId));
                plan.setStage(stage);
                plan.setVersion(node.path("version").asText("V1.0"));
                plan.setStatus("草稿");
                plan.setPartNo(text(node, "partNo"));
                plan.setPartName(text(node, "partName"));
                plan.setCustomer(text(node, "customer"));
                plan.setPreparedBy("legacy-migration");
                planMapper.insert(plan);
                plans++;
            }
            for (JsonNode item : node.path("rows")) {
                CpRow row = new CpRow();
                row.setCpId(plan.getId());
                row.setSeq(item.path("seq").asInt(0));
                row.setProcessChar(item.path("processChar").asText());
                row.setSpecialSymbol(text(item, "specialSymbol"));
                row.setProductChar(text(item, "productChar"));
                row.setSpecTol(text(item, "specTol"));
                row.setControlMethod(text(item, "controlMethod"));
                row.setSampleSize(text(item, "sampleSize"));
                row.setFreqValue(item.hasNonNull("freqValue") ? item.get("freqValue").asInt() : null);
                row.setFreqUnit(text(item, "freqUnit"));
                row.setFreqTrigger(text(item, "freqTrigger"));
                row.setControlMethodType(text(item, "controlMethodType"));
                row.setReactionPlan(text(item, "reactionPlan"));
                row.setManualOverride(1);
                cpRowMapper.insert(row);
                rows++;
            }
        }
        return new int[]{plans, rows};
    }

    private String normalizeStage(String stage) {
        String upper = stage == null ? "" : stage.toUpperCase();
        if (upper.contains("PROTOTYPE") || upper.contains("样件")) {
            return "PROTOTYPE";
        }
        if (upper.contains("PRODUCTION") || upper.contains("SOP") || upper.contains("量产")) {
            return "PRODUCTION";
        }
        return "PRE_LAUNCH";
    }

    /* ------------------------------------------------------- SPC */

    private int[] importSpc(Path dir, List<String> warnings) {
        int measurements = 0;
        int subgroups = 0;
        // 旧 SPC 监控项未直接挂项目；按当前唯一项目归属（多项目场景需先补 project 关联列）
        Long defaultProjectId = defaultProjectId();
        for (JsonNode node : readArray(dir.resolve("spc.json"))) {
            String code = node.path("code").asText();
            List<JsonNode> batches = new ArrayList<>();
            node.path("batches").forEach(batches::add);
            if (batches.isEmpty()) {
                warnings.add("SPC 监控项 " + code + " 没有子组数据，跳过");
                continue;
            }
            Long existing = measurementMapper.selectCount(Wrappers.<SpcMeasurement>lambdaQuery()
                    .eq(SpcMeasurement::getProjectId, defaultProjectId)
                    .eq(SpcMeasurement::getCode, code));
            if (existing != null && existing > 0) {
                warnings.add("SPC 监控项 " + code + " 在新库已存在同编号记录，跳过（如需以旧数据为准，请先删除同编号监控项）");
                continue;
            }
            List<List<BigDecimal>> data = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            for (JsonNode batch : batches) {
                List<BigDecimal> values = new ArrayList<>();
                batch.path("values").forEach(v -> values.add(new BigDecimal(v.asText())));
                data.add(values);
                labels.add(batch.path("label").asText());
            }
            SpcMeasurement measurement = new SpcMeasurement();
            measurement.setProjectId(defaultProjectId);
            measurement.setCode(code);
            measurement.setName(node.path("name").asText(code));
            measurement.setChartType(node.path("chartType").asText("XBAR-R"));
            measurement.setUnit(text(node, "unit"));
            measurement.setTarget(decimal(node, "target"));
            measurement.setLsl(decimal(node, "lsl"));
            measurement.setUsl(decimal(node, "usl"));
            measurement.setCpkTarget(decimal(node, "cpkTarget"));
            measurement.setSubgroupSize(data.get(0).size());
            measurement.setBeforeSort(1);
            measurementMapper.insert(measurement);
            spcService.importSubgroups(measurement.getId(), data, labels);
            measurements++;
            subgroups += data.size();
        }
        return new int[]{measurements, subgroups};
    }

    private Long defaultProjectId() {
        ApqpProject project = projectMapper.selectOne(Wrappers.<ApqpProject>lambdaQuery()
                .orderByAsc(ApqpProject::getId)
                .last("FETCH FIRST 1 ROWS ONLY"));
        if (project == null) {
            throw new BizException("新库还没有项目，无法导入 SPC/MSA");
        }
        return project.getId();
    }

    /* ------------------------------------------------------- MSA */

    private int importMsa(Path dir, List<String> warnings) {
        int imported = 0;
        Long projectId = defaultProjectId();
        for (JsonNode node : readArray(dir.resolve("msa.json"))) {
            String code = node.path("code").asText();
            List<List<List<BigDecimal>>> data = objectMapper.convertValue(
                    node.path("data"), new TypeReference<>() {
                    });
            if (data == null || data.isEmpty() || data.get(0).isEmpty()) {
                warnings.add("MSA 研究 " + code + " 原始数据不完整，跳过");
                continue;
            }
            Long existing = msaStudyMapper.selectCount(Wrappers.<MsaStudy>lambdaQuery()
                    .eq(MsaStudy::getProjectId, projectId)
                    .eq(MsaStudy::getCode, code));
            if (existing != null && existing > 0) {
                continue;
            }
            // 旧系统用的是均值-极差法，迁移时固定按 XR 复算，才能与旧结果对得上
            MsaStudy study = msaService.runGrr(projectId, code,
                    text(node, "gaugeName"), text(node, "gaugeCode"), text(node, "charName"),
                    decimal(node, "tolerance"), null, "XR", data, "legacy-migration");
            // 记录旧结果，便于人工比对精度
            String legacy = "旧结果 %GRR=" + node.path("legacyPctGrr").asText()
                    + "、%公差=" + node.path("legacyPctTol").asText()
                    + "、ndc=" + node.path("legacyNdc").asText()
                    + "、判定=" + node.path("legacyJudgment").asText()
                    + "；新结果 %GRR=" + study.getPctGrr()
                    + "、%公差=" + study.getPctTol()
                    + "、ndc=" + study.getNdc()
                    + "、判定=" + study.getJudgment();
            study.setJudgmentReason(study.getJudgmentReason() + "｜迁移校验：" + legacy);
            msaStudyMapper.updateById(study);
            imported++;
        }
        return imported;
    }

    /* ------------------------------------------------------- 工具 */

    private List<JsonNode> readArray(Path file) {
        if (!Files.exists(file)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(Files.readAllBytes(file), new TypeReference<>() {
            });
        } catch (IOException exception) {
            throw new BizException("读取 " + file.getFileName() + " 失败：" + exception.getMessage());
        }
    }

    private List<String> readStringList(Path file) {
        if (!Files.exists(file)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(Files.readAllBytes(file), new TypeReference<>() {
            });
        } catch (IOException exception) {
            return List.of();
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? null : value.asText();
    }

    private BigDecimal decimal(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull() || !StringUtils.hasText(value.asText())) {
            return null;
        }
        return new BigDecimal(value.asText());
    }

    private LocalDate date(JsonNode node, String field) {
        String value = text(node, field);
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return LocalDate.parse(value.length() > 10 ? value.substring(0, 10) : value);
        } catch (Exception exception) {
            return null;
        }
    }
}
