package com.apqp;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import com.apqp.system.service.PermissionService;
import com.apqp.tools.cp.dto.CpGenerateResult;
import com.apqp.tools.cp.dto.CpRowSaveRequest;
import com.apqp.tools.apqp.sync.DeliverableSyncService;
import com.apqp.tools.cp.service.ControlPlanService;
import com.apqp.tools.fmea.dto.FmeaRowSaveRequest;
import com.apqp.tools.fmea.dto.StructureSaveRequest;
import com.apqp.tools.fmea.service.FmeaService;
import com.apqp.tools.msa.service.MsaPlanService;
import com.apqp.tools.pfd.dto.FlowSaveRequest;
import com.apqp.tools.pfd.dto.StepSaveRequest;
import com.apqp.tools.pfd.service.PfdService;
import com.apqp.tools.product.dto.ProductNodeSaveRequest;
import com.apqp.tools.product.service.ProductStructureService;
import com.apqp.tools.project.dto.ProjectSaveRequest;
import com.apqp.tools.project.service.ApqpProjectService;
import com.apqp.tools.spc.entity.SpcMeasurement;
import com.apqp.tools.spc.service.SpcService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;

/**
 * CP 自动映射与 SPC 监控项同步回归：
 * 1. PFMEA 结构经 PFD 映射后，CP 行按结构 stepId 精确落到对应工序，特殊特性符号取 PFMEA 符号；
 * 2. 无明确特性编号、无结构来源的 PFMEA 行不得随意挂到第一道工序；
 * 3. SPC 同步使用稳定 CP 行 ID 编码，重复同步幂等，旧 hash 编码仅在同名特性下迁移。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:cp-spc-mapping;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.h2.console.enabled=false", "apqp.bootstrap.demo-data=false",
        "apqp.ai.enabled=false", "logging.level.com.apqp=warn"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CpSpcMappingTests {

    private static final long OWNER = 930001;
    private final AtomicLong seq = new AtomicLong();

    @Autowired ApqpProjectService projects;
    @Autowired PfdService pfd;
    @Autowired ProductStructureService products;
    @Autowired FmeaService fmea;
    @Autowired ControlPlanService cp;
    @Autowired SpcService spc;
    @Autowired DeliverableSyncService syncs;
    @Autowired MsaPlanService msaPlans;
    @Autowired ObjectMapper objectMapper;
    @Autowired PermissionService permissions;
    @Autowired JdbcTemplate jdbc;

    @BeforeAll
    void setupAccounts() {
        jdbc.update("INSERT INTO sys_role(id,role_code,role_name,data_scope,status,deleted) VALUES(930010,'test_mapping','Mapping test','MEMBER',1,0)");
        List<String> points = List.of(
                "project.manage", "pfd.edit", "fmea.edit", "cp.edit", "cp.approve", "spc.edit",
                "doc.view", "doc.edit");
        for (String point : points) {
            jdbc.update("INSERT INTO sys_role_permission(role_id,permission) VALUES(930010,?)", point);
        }
        jdbc.update("INSERT INTO sys_user(id,username,password,status,deleted) VALUES(?,?,?,1,0)",
                OWNER, "map-" + OWNER, "not-a-login-password");
        jdbc.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(?,930010)", OWNER);
    }

    private MockedStatic<StpUtil> as(long user) {
        MockedStatic<StpUtil> stp = Mockito.mockStatic(StpUtil.class);
        stp.when(StpUtil::isLogin).thenReturn(true);
        stp.when(StpUtil::getLoginIdAsLong).thenReturn(user);
        stp.when(StpUtil::getLoginIdAsString).thenReturn(Long.toString(user));
        SaSession session = new SaSession("map-" + user);
        session.set("username", "map-" + user);
        stp.when(StpUtil::getSession).thenReturn(session);
        stp.when(() -> StpUtil.hasRole(anyString())).thenAnswer(call -> permissions.rolesOf(user).contains(call.getArgument(0)));
        stp.when(() -> StpUtil.hasPermission(anyString())).thenAnswer(call -> {
            List<String> granted = permissions.permissionsOf(user);
            return granted.contains("*") || granted.contains(call.getArgument(0));
        });
        return stp;
    }

    private long newProject() {
        long n = seq.incrementAndGet();
        return projects.create(new ProjectSaveRequest(
                "MAP-" + n, "Mapping " + n, "Cust", "P-" + n, "Prod", null, null));
    }

    private long createFlowWithStep(long projectId) {
        long flowId = pfd.createFlow(new FlowSaveRequest(projectId, "PFD-MAP", "Flow", "PROCESS", null));
        var step = pfd.createStep(flowId, new StepSaveRequest(
                "010", "上料", "加工", null, null, null, null, null, null, null, null, null, null, null, null,
                10, 10, null, null));
        return step.getId();
    }

    private FmeaRowSaveRequest row(long structureId, String charNo, String specialSymbol) {
        return new FmeaRowSaveRequest(structureId, "FE", "FM", "FC", null, null, 5, 4, 3,
                null, null, charNo, specialSymbol, null, null, null, null, null, null,
                null, null, null, null);
    }

    private long fmeaId(long projectId) {
        return jdbc.queryForObject(
                "SELECT id FROM fmea_header WHERE project_id=? AND fmea_type='PFMEA'",
                Long.class, projectId);
    }

    @Test
    void cpGenerateMapsByStructureStepIdAndPrefersFmeaSpecialSymbol() {
        try (var ignored = as(OWNER)) {
            long projectId = newProject();
            long stepId = createFlowWithStep(projectId);
            // PFMEA 结构先从 PFD 映射，过程步骤节点带 stepId
            fmea.structureFromPfd(projectId, "PFMEA", jdbc.queryForObject(
                    "SELECT id FROM biz_process_flow WHERE project_id=? AND pfd_mode='PROCESS'",
                    Long.class, projectId));
            long structureId = jdbc.queryForObject(
                    "SELECT id FROM fmea_structure WHERE fmea_id=? AND step_id=?",
                    Long.class, fmeaId(projectId), stepId);
            long rowId = fmea.createRow(projectId, "PFMEA", row(structureId, "001", "CC"));
            assertTrue(rowId > 0);

            long planId = cp.createPlan(projectId, "PRE_LAUNCH", "P", "Prod", "Cust", "map-" + OWNER);
            CpGenerateResult first = cp.generate(planId);
            assertEquals(1, first.inserted(), first.skippedItems().toString());

            Map<String, Object> generated = jdbc.queryForMap(
                    "SELECT step_id, step_no, process_char, special_symbol FROM cp_row WHERE cp_id=?", planId);
            assertEquals(stepId, ((Number) generated.get("step_id")).longValue());
            assertEquals("010", generated.get("step_no"));
            assertEquals("001", generated.get("process_char"));
            // PFMEA 的特殊特性符号（CC）必须优先于工序关键特性
            assertEquals("CC", generated.get("special_symbol"));

            CpGenerateResult second = cp.generate(planId);
            assertEquals(0, second.inserted(), "重复映射不应新增行");
            assertEquals(1, second.updated());
        }
    }

    @Test
    void pfdStepPersistsApqpProcessInformation() {
        try (var ignored = as(OWNER)) {
            long projectId = newProject();
            long flowId = pfd.createFlow(new FlowSaveRequest(
                    projectId, "PFD-FIELDS", "Fields", "PROCESS", null));
            pfd.createStep(flowId, new StepSaveRequest(
                    "030", "电阻芯片加工", "加工", null,
                    "合金带", "激光切割机", "游标卡尺", null, null, null,
                    "阻值；外观；尺寸", "材料选择；切割参数", "Z", null, "首件确认",
                    10, 10, "草稿", null));

            var saved = pfd.canvas(flowId).steps().get(0);
            assertEquals("合金带", saved.getMaterialName());
            assertEquals("激光切割机", saved.getEquipment());
            assertEquals("游标卡尺", saved.getMeasurementEquipment());
            assertEquals("阻值；外观；尺寸", saved.getProductChar());
            assertEquals("材料选择；切割参数", saved.getProcessChar());
            assertEquals("Z", saved.getSpecialSymbol());
        }
    }

    @Test
    void dfmeaReferencesProductTreeWithSourceIdsAndIsIdempotent() {
        try (var ignored = as(OWNER)) {
            long projectId = newProject();
            long rootId = products.create(new ProductNodeSaveRequest(
                    projectId, null, "系统", "P-1", "功率电感", null,
                    null, null, null, null, null, null));
            long partId = products.create(new ProductNodeSaveRequest(
                    projectId, rootId, "零件", "P-1-BASE", "基体", null,
                    "铁氧体", "铁氧体材料", null, null, null, null));

            var first = fmea.structureFromProductTree(projectId, "DFMEA");
            assertEquals(2, first.get("inserted"));
            var root = jdbc.queryForMap(
                    "SELECT id, parent_id, node_type, product_node_id FROM fmea_structure "
                            + "WHERE product_node_id=?",
                    rootId);
            var part = jdbc.queryForMap(
                    "SELECT parent_id, node_type, product_node_id FROM fmea_structure "
                            + "WHERE product_node_id=?",
                    partId);
            assertEquals(root.get("id"), part.get("parent_id"));
            assertEquals("系统", root.get("node_type"));
            assertEquals("零件", part.get("node_type"));

            var second = fmea.structureFromProductTree(projectId, "DFMEA");
            assertEquals(0, second.get("inserted"));
            assertEquals(2, second.get("skipped"));
        }
    }

    @Test
    void cpGenerateDoesNotAttachUnmatchedRowToFirstStep() {
        try (var ignored = as(OWNER)) {
            long projectId = newProject();
            createFlowWithStep(projectId);
            // 手工节点没有 PFD 来源，且行没有特性编号 → 不能匹配任何工序
            long manualRoot = fmea.createStructure(projectId, "PFMEA",
                    new StructureSaveRequest(null, "过程项", "手工过程项", null, null, null, null));
            long manualStructure = fmea.createStructure(projectId, "PFMEA",
                    new StructureSaveRequest(manualRoot, "过程步骤", "手工节点", null, null, null, null));
            fmea.createRow(projectId, "PFMEA", row(manualStructure, null, null));

            long planId = cp.createPlan(projectId, "PRE_LAUNCH", "P", "Prod", "Cust", "map-" + OWNER);
            CpGenerateResult result = cp.generate(planId);
            assertEquals(0, result.inserted());
            assertEquals(1, result.skipped());
            assertTrue(result.skippedItems().stream().anyMatch(text -> text.contains("未匹配")),
                    result.skippedItems().toString());
            assertEquals(0L, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM cp_row WHERE cp_id=?", Long.class, planId));
        }
    }

    private long approvedPlanWithSpcRow(long projectId, String processChar) {
        return approvedPlanWithSpcRow(projectId, processChar, null, null, null);
    }

    private long approvedPlanWithSpcRow(long projectId, String processChar,
                                        BigDecimal target, BigDecimal lsl, BigDecimal usl) {
        long planId = cp.createPlan(projectId, "PRE_LAUNCH", "P", "Prod", "Cust", "map-" + OWNER);
        cp.addRow(planId, new CpRowSaveRequest(null, "010", "上料", processChar, null, null,
                null, null, "5", 1, "批", "每批", "计量", "隔离", true, "XBAR-R", null,
                target, lsl, usl));
        cp.approve(planId, "map-" + OWNER);
        return planId;
    }

    @Test
    void spcSyncUsesStableCpRowCodeAndIsIdempotent() {
        try (var ignored = as(OWNER)) {
            long projectId = newProject();
            createFlowWithStep(projectId);
            long planId = approvedPlanWithSpcRow(projectId, "特性A");
            long cpRowId = jdbc.queryForObject(
                    "SELECT id FROM cp_row WHERE cp_id=?", Long.class, planId);

            Map<String, Object> first = spc.syncFromControlPlan(projectId, null);
            assertEquals(1, first.get("inserted"), first.toString());
            Map<String, Object> stored = jdbc.queryForMap(
                    "SELECT code, cp_row_id, chart_type FROM spc_measurement WHERE project_id=?", projectId);
            assertEquals("CP-" + cpRowId, stored.get("code"));
            assertEquals(cpRowId, ((Number) stored.get("cp_row_id")).longValue());

            Map<String, Object> second = spc.syncFromControlPlan(projectId, null);
            assertEquals(0, second.get("inserted"), second.toString());
            assertEquals(1L, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM spc_measurement WHERE project_id=?", Long.class, projectId));
        }
    }

    @Test
    void spcSyncCarriesNumericLimitsAndCpkBecomesAvailable() {
        try (var ignored = as(OWNER)) {
            long projectId = newProject();
            long planId = approvedPlanWithSpcRow(projectId, "膜层厚度",
                    new BigDecimal("10"), new BigDecimal("9.9"), new BigDecimal("10.1"));

            Map<String, Object> synced = spc.syncFromControlPlan(projectId, null);
            assertEquals(0, synced.get("missingLimits"), synced.toString());
            Long measurementId = jdbc.queryForObject(
                    "SELECT id FROM spc_measurement WHERE project_id=?", Long.class, projectId);
            Map<String, Object> limits = jdbc.queryForMap(
                    "SELECT target, lsl, usl FROM spc_measurement WHERE id=?", measurementId);
            assertEquals(0, new BigDecimal("10").compareTo((BigDecimal) limits.get("target")));
            assertEquals(0, new BigDecimal("9.9").compareTo((BigDecimal) limits.get("lsl")));
            assertEquals(0, new BigDecimal("10.1").compareTo((BigDecimal) limits.get("usl")));

            spc.importSubgroups(measurementId, List.of(
                    List.of(new BigDecimal("10.00"), new BigDecimal("10.02"), new BigDecimal("9.99"),
                            new BigDecimal("10.01"), new BigDecimal("9.98")),
                    List.of(new BigDecimal("10.01"), new BigDecimal("9.99"), new BigDecimal("10.00"),
                            new BigDecimal("10.02"), new BigDecimal("9.98")),
                    List.of(new BigDecimal("9.99"), new BigDecimal("10.01"), new BigDecimal("10.00"),
                            new BigDecimal("9.98"), new BigDecimal("10.02")),
                    List.of(new BigDecimal("10.00"), new BigDecimal("9.98"), new BigDecimal("10.02"),
                            new BigDecimal("10.01"), new BigDecimal("9.99")),
                    List.of(new BigDecimal("10.02"), new BigDecimal("10.00"), new BigDecimal("9.99"),
                            new BigDecimal("10.01"), new BigDecimal("9.98"))), null);
            assertNotNull(spc.compute(measurementId).cpk());

            int subgroupsBefore = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM spc_subgroup WHERE measurement_id=?", Integer.class, measurementId);
            jdbc.update("UPDATE cp_row SET spc_lsl=?, spc_usl=? WHERE cp_id=?",
                    new BigDecimal("9.95"), new BigDecimal("10.05"), planId);
            Map<String, Object> second = spc.syncFromControlPlan(projectId, null);
            assertEquals(1, second.get("updated"), second.toString());
            Map<String, Object> updated = jdbc.queryForMap(
                    "SELECT lsl, usl FROM spc_measurement WHERE id=?", measurementId);
            assertEquals(0, new BigDecimal("9.95").compareTo((BigDecimal) updated.get("lsl")));
            assertEquals(0, new BigDecimal("10.05").compareTo((BigDecimal) updated.get("usl")));
            assertEquals(subgroupsBefore, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM spc_subgroup WHERE measurement_id=?", Integer.class, measurementId));
            assertEquals(1L, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM spc_measurement WHERE project_id=?", Long.class, projectId));
        }
    }

    @Test
    void spcSyncReportsMissingNumericLimits() {
        try (var ignored = as(OWNER)) {
            long projectId = newProject();
            approvedPlanWithSpcRow(projectId, "无规格特性");

            Map<String, Object> synced = spc.syncFromControlPlan(projectId, null);
            assertEquals(1, synced.get("missingLimits"), synced.toString());
            assertEquals(1, ((List<?>) synced.get("missingLimitItems")).size());
            Map<String, Object> stored = jdbc.queryForMap(
                    "SELECT lsl, usl FROM spc_measurement WHERE project_id=?", projectId);
            assertNull(stored.get("lsl"));
            assertNull(stored.get("usl"));
        }
    }

    private String legacyCode(String stage, String stepNo, String processChar) {
        return "CP-" + stage + "-" + stepNo + "-" + Math.abs(processChar.hashCode() % 1000);
    }

    @Test
    void spcSyncMigratesLegacyHashedCodeOnlyWhenCharacterMatches() {
        try (var ignored = as(OWNER)) {
            long projectId = newProject();
            createFlowWithStep(projectId);
            long planId = approvedPlanWithSpcRow(projectId, "特性A");
            long cpRowId = jdbc.queryForObject(
                    "SELECT id FROM cp_row WHERE cp_id=?", Long.class, planId);

            SpcMeasurement legacy = new SpcMeasurement();
            legacy.setCode(legacyCode("PRE_LAUNCH", "010", "特性A"));
            legacy.setName("特性A");
            legacy.setChartType("XBAR-R");
            long legacyId = spc.createMeasurement(projectId, legacy);

            Map<String, Object> migrated = spc.syncFromControlPlan(projectId, null);
            assertEquals(0, migrated.get("inserted"), migrated.toString());
            assertEquals(cpRowId, jdbc.queryForObject(
                    "SELECT cp_row_id FROM spc_measurement WHERE id=?", Long.class, legacyId));
            assertEquals(1L, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM spc_measurement WHERE project_id=?", Long.class, projectId));
        }
    }

    @Test
    void spcSyncDoesNotMergeLegacyMeasurementWithDifferentCharacterName() {
        try (var ignored = as(OWNER)) {
            long projectId = newProject();
            createFlowWithStep(projectId);
            approvedPlanWithSpcRow(projectId, "特性A");

            SpcMeasurement legacy = new SpcMeasurement();
            legacy.setCode(legacyCode("PRE_LAUNCH", "010", "特性A"));
            legacy.setName("特性B");
            legacy.setChartType("XBAR-R");
            spc.createMeasurement(projectId, legacy);

            Map<String, Object> result = spc.syncFromControlPlan(projectId, null);
            assertEquals(1, result.get("inserted"), result.toString());
            assertEquals(2L, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM spc_measurement WHERE project_id=?", Long.class, projectId));
        }
    }

    @Test
    void msaPlanStatusFollowsStableRowKeyAfterRowsAreSwappedAndRenumbered() throws Exception {
        try (var ignored = as(OWNER)) {
            long projectId = newProject();
            long deliverableId = jdbc.queryForObject(
                    "SELECT id FROM apqp_deliverable WHERE project_id=? AND code='P3-09'",
                    Long.class, projectId);
            jdbc.update("UPDATE apqp_deliverable SET data_json=? WHERE id=?", """
                    {"fields":{},"tables":{"plan":[
                      {"no":"1","charNo":"A","gaugeCode":"G1","gaugeName":"","type":"GR&R","status":"未开始"},
                      {"no":"2","charNo":"B","gaugeCode":"G2","gaugeName":"","type":"GR&R","status":"未开始"}]}}
                    """, deliverableId);

            Map<String, Object> push = syncs.pushMsaPlan(deliverableId);
            assertEquals(2, push.get("created"), push.toString());
            List<Map<String, Object>> plans = jdbc.queryForList(
                    "SELECT id, char_name FROM msa_plan WHERE origin_deliverable_id=? ORDER BY char_name",
                    deliverableId);
            assertEquals(2, plans.size());
            long planB = ((Number) plans.get(1).get("id")).longValue();

            // 模拟用户交换两行并重新编号：旧逻辑按 no/下标回填会把 B 的状态写到 A 那一行
            ObjectNode root = (ObjectNode) objectMapper.readTree(jdbc.queryForObject(
                    "SELECT data_json FROM apqp_deliverable WHERE id=?", String.class, deliverableId));
            ArrayNode rows = (ArrayNode) root.path("tables").path("plan");
            JsonNode first = rows.get(0);
            rows.set(0, rows.get(1));
            rows.set(1, first);
            ((ObjectNode) rows.get(0)).put("no", "1");
            ((ObjectNode) rows.get(1)).put("no", "2");
            jdbc.update("UPDATE apqp_deliverable SET data_json=? WHERE id=?",
                    objectMapper.writeValueAsString(root), deliverableId);

            msaPlans.updateStatus(planB, "已完成");
            syncs.sync(deliverableId, "overwrite");

            JsonNode after = objectMapper.readTree(jdbc.queryForObject(
                    "SELECT data_json FROM apqp_deliverable WHERE id=?", String.class, deliverableId))
                    .path("tables").path("plan");
            assertEquals("B", after.get(0).path("charNo").asText());
            assertEquals("已完成", after.get(0).path("status").asText());
            assertEquals("A", after.get(1).path("charNo").asText());
            assertEquals("未开始", after.get(1).path("status").asText());
        }
    }
}
