package com.apqp;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.system.service.PermissionService;
import com.apqp.tools.ai.AiRecognitionService;
import com.apqp.tools.apqp.dto.DeliverableSaveRequest;
import com.apqp.tools.apqp.service.ApqpGateService;
import com.apqp.tools.apqp.sync.DeliverableSyncService;
import com.apqp.tools.cp.dto.CpRowSaveRequest;
import com.apqp.tools.cp.service.ControlPlanService;
import com.apqp.tools.floor.dto.FloorMarkerRequest;
import com.apqp.tools.floor.service.FloorPlanService;
import com.apqp.tools.fmea.dto.FmeaPlanRequest;
import com.apqp.tools.fmea.dto.FmeaRowSaveRequest;
import com.apqp.tools.fmea.dto.StructureSaveRequest;
import com.apqp.tools.fmea.export.FmeaExportService;
import com.apqp.tools.fmea.service.FmeaService;
import com.apqp.tools.msa.export.MsaExportService;
import com.apqp.tools.msa.service.MsaPlanService;
import com.apqp.tools.pfd.dto.FlowSaveRequest;
import com.apqp.tools.pfd.dto.LinkSaveRequest;
import com.apqp.tools.pfd.dto.StepSaveRequest;
import com.apqp.tools.pfd.service.PfdService;
import com.apqp.tools.ppap.service.PpapService;
import com.apqp.tools.product.dto.ProductNodeSaveRequest;
import com.apqp.tools.product.service.ProductStructureService;
import com.apqp.tools.project.dto.ProjectSaveRequest;
import com.apqp.tools.project.service.ApqpProjectService;
import com.apqp.tools.spc.entity.SpcMeasurement;
import com.apqp.tools.spc.export.SpcExportService;
import com.apqp.tools.spc.service.MsaService;
import com.apqp.tools.spc.service.SpcService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;

/**
 * P0 安全回归测试：
 * 1. 非项目成员即使拥有全部工具全局权限点，也不能通过子资源 ID / Body projectId 越权读写他人项目；
 * 2. 项目中的「只读」成员可读取项目全部模块数据与设置个人隐藏偏好，但所有业务写操作均应被拦截（403）。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:project-isolation;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.h2.console.enabled=false", "apqp.bootstrap.demo-data=false",
        "apqp.ai.enabled=false", "logging.level.com.apqp=warn"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProjectAccessIsolationTests {

    private static final long OWNER = 920001;
    private static final long OUTSIDER = 920002;
    private static final long READONLY_MEMBER = 920003;
    private final AtomicLong seq = new AtomicLong();

    @Autowired ApqpProjectService projects;
    @Autowired com.apqp.flowable.service.ApqpFlowService flows;
    @Autowired ApqpGateService gates;
    @Autowired DeliverableSyncService syncs;
    @Autowired PfdService pfd;
    @Autowired ProductStructureService products;
    @Autowired FloorPlanService floor;
    @Autowired FmeaService fmea;
    @Autowired FmeaExportService fmeaExport;
    @Autowired ControlPlanService cp;
    @Autowired SpcService spc;
    @Autowired SpcExportService spcExport;
    @Autowired MsaService msa;
    @Autowired MsaPlanService msaPlans;
    @Autowired MsaExportService msaExport;
    @Autowired PpapService ppap;
    @Autowired AiRecognitionService ai;
    @Autowired PermissionService permissions;
    @Autowired JdbcTemplate jdbc;

    private record Fixture(
            long projectId,
            long stageId,
            long deliverableId,
            long p309Id,
            long flowId,
            long step1Id,
            long step2Id,
            long linkId,
            long bomNodeId,
            long floorPlanId,
            long floorMarkerId,
            long fmeaStructId,
            long fmeaRowId,
            long cpPlanId,
            long cpRowId,
            long spcMeasurementId,
            long msaStudyId,
            long ppapElementId
    ) {
    }

    @BeforeAll
    void setupAccounts() {
        jdbc.update("INSERT INTO sys_role(id,role_code,role_name,data_scope,status,deleted) VALUES(920010,'test_full_member','Test full member','MEMBER',1,0)");
        List<String> fullPoints = List.of(
                "project.manage", "doc.view", "doc.edit", "doc.approve", "gate.decide",
                "pfd.edit", "bom.edit", "floor.edit", "fmea.edit", "fmea.approve",
                "cp.edit", "cp.approve", "spc.edit", "msa.edit", "ppap.edit", "ppap.approve"
        );
        for (String point : fullPoints) {
            jdbc.update("INSERT INTO sys_role_permission(role_id,permission) VALUES(920010,?)", point);
        }
        for (long user : List.of(OWNER, OUTSIDER, READONLY_MEMBER)) {
            jdbc.update("INSERT INTO sys_user(id,username,password,status,deleted) VALUES(?,?,?,1,0)",
                    user, "iso-" + user, "not-a-login-password");
            jdbc.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(?,920010)", user);
        }
    }

    private MockedStatic<StpUtil> as(long user) {
        MockedStatic<StpUtil> stp = Mockito.mockStatic(StpUtil.class);
        stp.when(StpUtil::isLogin).thenReturn(true);
        stp.when(StpUtil::getLoginIdAsLong).thenReturn(user);
        stp.when(StpUtil::getLoginIdAsString).thenReturn(Long.toString(user));
        SaSession session = new SaSession("iso-" + user);
        session.set("username", "iso-" + user);
        stp.when(StpUtil::getSession).thenReturn(session);
        stp.when(() -> StpUtil.hasRole(anyString())).thenAnswer(call -> permissions.rolesOf(user).contains(call.getArgument(0)));
        stp.when(() -> StpUtil.hasPermission(anyString())).thenAnswer(call -> {
            List<String> points = permissions.permissionsOf(user);
            return points.contains("*") || points.contains(call.getArgument(0));
        });
        return stp;
    }

    private Fixture createFixture() {
        long n = seq.incrementAndGet();
        try (var ignored = as(OWNER)) {
            long projectId = projects.create(new ProjectSaveRequest(
                    "ISO-" + n, "Isolation " + n, "Cust", "P-" + n, "Prod", null, null));
            projects.addMember(projectId, READONLY_MEMBER, "只读");

            long stageId = jdbc.queryForObject("SELECT id FROM apqp_stage WHERE project_id=? AND phase=1", Long.class, projectId);
            long docId = jdbc.queryForObject("SELECT id FROM apqp_deliverable WHERE project_id=? AND code='P1-01'", Long.class, projectId);
            long p309Id = jdbc.queryForObject("SELECT id FROM apqp_deliverable WHERE project_id=? AND code='P3-09'", Long.class, projectId);

            long flowId = pfd.createFlow(new FlowSaveRequest(projectId, "PFD-" + n, "Flow " + n, "PROCESS", null));
            var step1 = pfd.createStep(flowId, new StepSaveRequest("010", "上料", "加工", null, null, null, null, null, null, null, null, null, null, null, null, 10, 10, null, null));
            var step2 = pfd.createStep(flowId, new StepSaveRequest("020", "检验", "检验", null, null, null, null, null, null, null, null, null, null, null, null, 100, 10, null, null));
            var link = pfd.createLink(flowId, new LinkSaveRequest(step1.getId(), step2.getId(), null));

            long bomNodeId = products.create(new ProductNodeSaveRequest(projectId, null, "系统", "SYS-1", "系统节点", null, null, null, null, null, null, null));

            long floorPlanId = floor.createPlan(projectId, "Workshop " + n);
            long floorMarkerId = floor.createMarker(floorPlanId, new FloorMarkerRequest(
                    "rect", "区域", "Zone A", null, 10.0, 10.0, 20.0, 20.0, null, null, null, null, "solid", false, null, null, null, null));

            long fmeaStructId = fmea.createStructure(projectId, "PFMEA", new StructureSaveRequest(null, "过程项", "Process " + n, "组织过程并满足产品要求", "过程输出符合规范", null, null));
            fmea.updatePlan(projectId, "PFMEA", new FmeaPlanRequest("Isolation PFMEA", "跨职能团队", "上料至检验过程", "本轮项目计划", "PFD、FMEA、控制计划", "验证过程风险并形成受控结果", "测试项目已完成风险验证，遗留风险为零"));
            long fmeaRowId = fmea.createRow(projectId, "PFMEA", new FmeaRowSaveRequest(
                    fmeaStructId, "FE", "FM", "FC", null, null, 5, 4, 3, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null));

            long cpPlanId = cp.createPlan(projectId, "PRE_LAUNCH", "P-" + n, "Prod", "Cust", "iso-" + OWNER);
            long cpRowId = cp.addRow(cpPlanId, new CpRowSaveRequest(
                    step1.getId(), "010", "上料", "特性A", null, null, null, null, "5", 1, "批", "每批", "计量", "隔离", false, null, null, null, null, null));

            SpcMeasurement m = new SpcMeasurement();
            m.setCode("SPC-" + n);
            m.setName("Monitor " + n);
            m.setLsl(new BigDecimal("9.0"));
            m.setUsl(new BigDecimal("11.0"));
            long spcId = spc.createMeasurement(projectId, m);
            spc.importSubgroups(spcId, List.of(
                    List.of(new BigDecimal("10.0"), new BigDecimal("10.1")),
                    List.of(new BigDecimal("9.9"), new BigDecimal("10.0"))
            ), List.of("S1", "S2"));

            var study = msa.runGrr(projectId, "MSA-" + n, "Gauge", "G-" + n, "Char " + n,
                    new BigDecimal("2.0"), null, "XR", msa.demoData(10.0, 0.3, 0.03, 7L), "iso-" + OWNER);

            long ppapElementId = jdbc.queryForObject("SELECT id FROM ppap_element WHERE project_id=? AND element_no=1", Long.class, projectId);

            return new Fixture(projectId, stageId, docId, p309Id, flowId, step1.getId(), step2.getId(), link.getId(),
                    bomNodeId, floorPlanId, floorMarkerId, fmeaStructId, fmeaRowId, cpPlanId, cpRowId,
                    spcId, study.getId(), ppapElementId);
        }
    }

    private void denied403(org.junit.jupiter.api.function.Executable action) {
        BizException exception = assertThrows(BizException.class, action);
        assertEquals(403, exception.getCode(), exception.getMessage());
    }

    @Test
    void outsiderCannotAccessOrMutateOtherProjectViaResourceIdsOrBody() {
        Fixture f = createFixture();
        try (var ignored = as(OUTSIDER)) {
            // 列表查询不能泄漏他人项目数据
            assertTrue(pfd.listFlows(null, null).stream().noneMatch(item -> item.getId().equals(f.flowId())));
            assertTrue(msaPlans.list(null, null).stream().noneMatch(item -> Long.valueOf(f.projectId()).equals(item.getProjectId())));

            // 按 projectId 的读入口（纵深防御）
            denied403(() -> pfd.listFlows(f.projectId(), null));
            denied403(() -> products.tree(f.projectId()));
            denied403(() -> floor.plans(f.projectId()));
            denied403(() -> fmea.canvas(f.projectId(), "PFMEA"));
            denied403(() -> fmeaExport.export(f.projectId(), "PFMEA"));
            denied403(() -> cp.plans(f.projectId()));
            denied403(() -> cp.plan(f.projectId(), "PRE_LAUNCH"));
            denied403(() -> spc.measurements(f.projectId()));
            denied403(() -> spc.summary(f.projectId()));
            denied403(() -> msa.studies(f.projectId()));
            denied403(() -> ppap.view(f.projectId()));
            denied403(() -> ppap.gate(f.projectId()));
            denied403(() -> gates.overview(f.projectId()));

            // 按子资源 ID 越权读取（IDOR 核心修复点）
            denied403(() -> pfd.canvas(f.flowId()));
            denied403(() -> pfd.image(f.flowId()));
            denied403(() -> products.get(f.bomNodeId()));
            denied403(() -> floor.detail(f.floorPlanId()));
            denied403(() -> spc.measurement(f.spcMeasurementId()));
            denied403(() -> spc.subgroups(f.spcMeasurementId()));
            denied403(() -> spc.compute(f.spcMeasurementId()));
            denied403(() -> spcExport.export(f.spcMeasurementId(), "xlsx"));
            denied403(() -> msa.study(f.msaStudyId()));
            denied403(() -> msa.recompute(f.msaStudyId()));
            denied403(() -> msaExport.exportStudy(f.msaStudyId(), "xlsx"));
            denied403(() -> gates.deliverableDetail(f.deliverableId()));
            denied403(() -> gates.export(f.deliverableId(), "docx"));

            // 通过 Body projectId 或子资源 ID 越权写入
            denied403(() -> pfd.createFlow(new FlowSaveRequest(f.projectId(), "X", "X", "PROCESS", null)));
            denied403(() -> pfd.updateStep(f.step1Id(), new StepSaveRequest("010", "篡改", "加工", null, null, null, null, null, null, null, null, null, null, null, null, 0, 0, null, null)));
            denied403(() -> pfd.moveStep(f.step1Id(), 50, 50));
            denied403(() -> pfd.deleteStep(f.step1Id()));
            denied403(() -> pfd.deleteLink(f.linkId()));
            denied403(() -> products.create(new ProductNodeSaveRequest(f.projectId(), null, "系统", "X", "篡改", null, null, null, null, null, null, null)));
            denied403(() -> products.update(f.bomNodeId(), new ProductNodeSaveRequest(f.projectId(), null, "系统", "X", "篡改", null, null, null, null, null, null, null)));
            denied403(() -> products.delete(f.bomNodeId()));
            denied403(() -> floor.updateMarker(f.floorMarkerId(), new FloorMarkerRequest("rect", "区域", "篡改", null, 1.0, 1.0, 10.0, 10.0, null, null, null, null, "solid", false, null, null, null, null)));
            denied403(() -> floor.deleteMarker(f.floorMarkerId()));
            denied403(() -> fmea.updateStructure(f.fmeaStructId(), new StructureSaveRequest(null, "过程项", "篡改", null, null, null, null)));
            denied403(() -> fmea.updateRow(f.fmeaRowId(), new FmeaRowSaveRequest(f.fmeaStructId(), null, null, "篡改", null, null, 5, 5, 5, null, null, null, null, null, null, null, null, null, null, null, null, null, null)));
            denied403(() -> cp.addRow(f.cpPlanId(), new CpRowSaveRequest(null, "030", "X", "X", null, null, null, null, "5", 1, "批", "每批", "计量", "X", false, null, null, null, null, null)));
            denied403(() -> cp.updateRow(f.cpRowId(), new CpRowSaveRequest(null, "010", "上料", "篡改", null, null, null, null, "5", 1, "批", "每批", "计量", "X", false, null, null, null, null, null)));
            denied403(() -> spc.updateMeasurement(f.spcMeasurementId(), new SpcMeasurement()));
            denied403(() -> msa.delete(f.msaStudyId()));
            denied403(() -> ppap.updateElement(f.ppapElementId(), "已完成", "x", "x"));
            denied403(() -> gates.reviewGate(f.stageId(), "已通过", "ok", "iso-" + OUTSIDER));
            denied403(() -> ai.recognizePfd(f.flowId()));
            denied403(() -> ai.recognizeFmeaStructure(f.projectId(), "DFMEA"));
        }
    }

    @Test
    void flowableStartRequiresWritableProjectMembership() {
        Fixture f = createFixture();
        try (var ignored = as(OUTSIDER)) {
            // 非项目成员即使有 gate.decide / project.manage 也不能启动流程实例
            denied403(() -> flows.start("apqp-any", "project:" + f.projectId() + ":DOC", Map.of()));
        }
    }

    @Test
    void projectCandidateUsersAreScopedToProjectManagers() {
        Fixture f = createFixture();
        try (var ignored = as(OWNER)) {
            var candidates = projects.candidateUsers(f.projectId(), "iso-");
            assertTrue(candidates.stream().anyMatch(candidate -> candidate.id().equals(OUTSIDER)));
            assertTrue(candidates.stream().allMatch(candidate -> candidate.id() != null
                    && candidate.username() != null));
        }
        try (var ignored = as(OUTSIDER)) {
            denied403(() -> projects.candidateUsers(f.projectId(), null));
        }
        try (var ignored = as(READONLY_MEMBER)) {
            denied403(() -> projects.candidateUsers(f.projectId(), null));
        }
    }

    @Test
    void publishedFmeaIsReadOnlyUntilWithdrawnAndActionOwnerIsPreserved() {
        Fixture f = createFixture();
        try (var ignored = as(OWNER)) {
            long stepId = fmea.createStructure(f.projectId(), "PFMEA", new StructureSaveRequest(
                    f.fmeaStructId(), "过程步骤", "010 上料", "完成上料", "上料正确",
                    null, null));
            fmea.updateRow(f.fmeaRowId(), new FmeaRowSaveRequest(
                    stepId, "FE", "FM", "FC", null, null, 2, 2, 2, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null));
            long actionId = fmea.addAction(f.fmeaRowId(), "预防", "改进措施", "responsible-user", null, "operator-user");
            assertEquals("responsible-user", jdbc.queryForObject(
                    "SELECT owner FROM fmea_action WHERE id=?", String.class, actionId));

            fmea.publish(f.projectId(), "PFMEA", "iso-" + OWNER);
            BizException exception = assertThrows(BizException.class,
                    () -> fmea.updatePlan(f.projectId(), "PFMEA",
                            new FmeaPlanRequest(null, "变更团队", null, null, null, null, null)));
            assertEquals(409, exception.getCode());

            fmea.withdraw(f.projectId(), "PFMEA");
            assertDoesNotThrow(() -> fmea.updatePlan(f.projectId(), "PFMEA",
                    new FmeaPlanRequest(null, "修订团队", null, null, null, null, null)));
        }
    }

    @Test
    void readonlyMemberCanReadAndHideButCannotWriteAnyModule() {
        Fixture f = createFixture();
        // 构造一条历史缺 AP 的 FMEA 行，验证只读成员读取 canvas 时仍可放行而非被写校验拦截
        jdbc.update("UPDATE fmea_row SET ap=NULL WHERE id=?", f.fmeaRowId());

        try (var ignored = as(READONLY_MEMBER)) {
            // 读取全部允许
            assertNotNull(projects.get(f.projectId()));
            assertFalse(pfd.listFlows(f.projectId(), null).isEmpty());
            assertNotNull(pfd.canvas(f.flowId()));
            assertFalse(products.tree(f.projectId()).isEmpty());
            assertNotNull(products.get(f.bomNodeId()));
            assertNotNull(floor.detail(f.floorPlanId()));
            var canvas = fmea.canvas(f.projectId(), "PFMEA");
            assertEquals(1, canvas.rows().size());
            assertNotNull(canvas.rows().get(0).ap());
            assertTrue(fmeaExport.export(f.projectId(), "PFMEA").length > 0);
            assertNotNull(cp.plan(f.projectId(), "PRE_LAUNCH"));
            assertNotNull(spc.compute(f.spcMeasurementId()));
            assertEquals(2, spc.subgroups(f.spcMeasurementId()).size());
            assertNotNull(msa.study(f.msaStudyId()));
            assertNotNull(ppap.view(f.projectId()));
            assertNotNull(gates.overview(f.projectId()));
            assertNotNull(gates.deliverableDetail(f.deliverableId()));

            // 个人隐藏/恢复偏好允许
            projects.setVisibility(f.projectId(), true);
            projects.setVisibility(f.projectId(), false);

            // 所有业务写操作全部拒绝（403）
            denied403(() -> pfd.createFlow(new FlowSaveRequest(f.projectId(), "X", "X", "PROCESS", null)));
            denied403(() -> pfd.updateStep(f.step1Id(), new StepSaveRequest("010", "改", "加工", null, null, null, null, null, null, null, null, null, null, null, null, 0, 0, null, null)));
            denied403(() -> pfd.moveStep(f.step1Id(), 20, 20));
            denied403(() -> pfd.deleteStep(f.step1Id()));
            denied403(() -> products.create(new ProductNodeSaveRequest(f.projectId(), null, "系统", "X", "改", null, null, null, null, null, null, null)));
            denied403(() -> products.update(f.bomNodeId(), new ProductNodeSaveRequest(f.projectId(), null, "系统", "X", "改", null, null, null, null, null, null, null)));
            denied403(() -> floor.createPlan(f.projectId(), "New Floor"));
            denied403(() -> floor.updateMarker(f.floorMarkerId(), new FloorMarkerRequest("rect", "区域", "改", null, 1.0, 1.0, 10.0, 10.0, null, null, null, null, "solid", false, null, null, null, null)));
            denied403(() -> fmea.updatePlan(f.projectId(), "PFMEA", new FmeaPlanRequest(null, "team", null, null, null, null, null)));
            denied403(() -> fmea.createStructure(f.projectId(), "PFMEA", new StructureSaveRequest(null, "过程项", "X", null, null, null, null)));
            denied403(() -> fmea.updateRow(f.fmeaRowId(), new FmeaRowSaveRequest(f.fmeaStructId(), null, null, "改", null, null, 5, 5, 5, null, null, null, null, null, null, null, null, null, null, null, null, null, null)));
            denied403(() -> cp.addRow(f.cpPlanId(), new CpRowSaveRequest(null, "030", "X", "X", null, null, null, null, "5", 1, "批", "每批", "计量", "X", false, null, null, null, null, null)));
            denied403(() -> cp.updateRow(f.cpRowId(), new CpRowSaveRequest(null, "010", "上料", "改", null, null, null, null, "5", 1, "批", "每批", "计量", "X", false, null, null, null, null, null)));
            denied403(() -> spc.createMeasurement(f.projectId(), new SpcMeasurement()));
            denied403(() -> spc.updateMeasurement(f.spcMeasurementId(), new SpcMeasurement()));
            denied403(() -> msa.delete(f.msaStudyId()));
            denied403(() -> ppap.updateLevel(f.projectId(), 2));
            denied403(() -> ppap.updateElement(f.ppapElementId(), "已完成", "x", "x"));
            denied403(() -> gates.updateDeliverable(f.deliverableId(), new DeliverableSaveRequest(null, "只读", "改", Map.of(), Map.of(), Map.of()), "iso-" + READONLY_MEMBER));
            denied403(() -> gates.submit(f.deliverableId(), "iso-" + READONLY_MEMBER));
            denied403(() -> gates.reviewGate(f.stageId(), "已通过", "ok", "iso-" + READONLY_MEMBER));
            denied403(() -> syncs.sync(f.p309Id(), "fill"));
            denied403(() -> ai.recognizePfd(f.flowId()));
            denied403(() -> ai.recognizeFmeaStructure(f.projectId(), "DFMEA"));
        }
    }
}
