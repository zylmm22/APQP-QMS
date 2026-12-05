package com.apqp;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.system.service.PermissionService;
import com.apqp.tools.apqp.dto.DeliverableSaveRequest;
import com.apqp.tools.apqp.service.ApqpGateService;
import com.apqp.tools.apqp.service.FormSchemaService;
import com.apqp.tools.product.dto.ProductNodeSaveRequest;
import com.apqp.tools.product.service.ProductStructureService;
import com.apqp.tools.project.dto.ProjectSaveRequest;
import com.apqp.tools.project.service.ApqpProjectService;
import com.apqp.tools.project.service.ProjectAccessService;
import com.apqp.tools.project.service.ProjectLifecycleService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:project-management;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.h2.console.enabled=false", "apqp.bootstrap.demo-data=false",
        "apqp.ai.enabled=false", "logging.level.com.apqp=warn"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProjectManagementTests {
    private static final long ADMIN = 910001, CREATOR = 910002, OTHER = 910003, ALL = 910004, WILDCARD = 910005;
    private final AtomicLong sequence = new AtomicLong();
    @Autowired ApqpProjectService projects;
    @Autowired ProjectAccessService access;
    @Autowired ProjectLifecycleService lifecycle;
    @Autowired ProductStructureService products;
    @Autowired ApqpGateService gates;
    @Autowired PermissionService permissions;
    @Autowired com.apqp.tools.fmea.service.FmeaService fmea;
    @Autowired com.apqp.tools.ppap.service.PpapService ppap;
    @Autowired com.apqp.tools.pfd.service.PfdService pfd;
    @Autowired com.apqp.tools.cp.service.ControlPlanService cp;
    @Autowired com.apqp.tools.floor.service.FloorPlanService floor;
    @Autowired com.apqp.tools.spc.service.SpcService spc;
    @Autowired com.apqp.tools.msa.service.MsaPlanService msa;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;
    @MockitoSpyBean FormSchemaService schemas;
    private long adminRole;

    @BeforeAll
    void accounts() {
        adminRole = jdbc.queryForObject("SELECT id FROM sys_role WHERE role_code='admin'", Long.class);
        jdbc.update("INSERT INTO sys_role(id,role_code,role_name,data_scope,status,deleted) VALUES(910010,'test_creator','Test creator','MEMBER',1,0)");
        jdbc.update("INSERT INTO sys_role(id,role_code,role_name,data_scope,status,deleted) VALUES(910011,'test_all','Test ALL','ALL',1,0)");
        jdbc.update("INSERT INTO sys_role(id,role_code,role_name,data_scope,status,deleted) VALUES(910012,'test_wildcard','Test wildcard','ALL',1,0)");
        for (String point : List.of("project.manage", "doc.view", "doc.edit", "doc.approve")) {
            jdbc.update("INSERT INTO sys_role_permission(role_id,permission) VALUES(910010,?)", point);
        }
        jdbc.update("INSERT INTO sys_role_permission(role_id,permission) VALUES(910012,'*')");
        for (long user : List.of(ADMIN, CREATOR, OTHER, ALL, WILDCARD)) {
            jdbc.update("INSERT INTO sys_user(id,username,password,status,deleted) VALUES(?,?,?,1,0)", user, "test-" + user, "not-a-login-password");
        }
        for (long[] pair : List.of(new long[]{ADMIN, adminRole}, new long[]{CREATOR, 910010}, new long[]{ALL, 910011}, new long[]{WILDCARD, 910012})) {
            jdbc.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(?,?)", pair[0], pair[1]);
        }
    }

    private MockedStatic<StpUtil> as(long user) {
        MockedStatic<StpUtil> stp = Mockito.mockStatic(StpUtil.class);
        stp.when(StpUtil::isLogin).thenReturn(true);
        stp.when(StpUtil::getLoginIdAsLong).thenReturn(user);
        stp.when(StpUtil::getLoginIdAsString).thenReturn(Long.toString(user));
        SaSession session = new SaSession("test-" + user);
        session.set("username", "test-" + user);
        stp.when(StpUtil::getSession).thenReturn(session);
        stp.when(() -> StpUtil.hasRole(anyString())).thenAnswer(call -> permissions.rolesOf(user).contains(call.getArgument(0)));
        stp.when(() -> StpUtil.hasPermission(anyString())).thenAnswer(call -> {
            List<String> points = permissions.permissionsOf(user);
            return points.contains("*") || points.contains(call.getArgument(0));
        });
        return stp;
    }

    private ProjectSaveRequest request(String code) {
        return new ProjectSaveRequest(code, " Test project ", null, null, null, null, null);
    }

    private Long create() {
        return projects.create(request("TEST-" + sequence.incrementAndGet()));
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private BizException denied(int code, org.junit.jupiter.api.function.Executable action) {
        BizException exception = assertThrows(BizException.class, action);
        assertEquals(code, exception.getCode(), exception.getMessage());
        return exception;
    }

    @Test
    void createInitializesCompleteBlankWorkspaceAndManager() {
        for (long user : List.of(ADMIN, CREATOR)) try (var ignored = as(user)) {
            long id = create();
            assertEquals("Test project", projects.get(id).getName());
            assertEquals(0, count("SELECT business_started FROM apqp_project WHERE id=?", id));
            assertEquals(5, count("SELECT COUNT(*) FROM apqp_stage WHERE project_id=?", id));
            assertEquals(63, count("SELECT COUNT(*) FROM apqp_deliverable WHERE project_id=? AND status='未开始' AND data_json IS NULL", id));
            assertEquals(5, count("SELECT COUNT(*) FROM apqp_deliverable WHERE project_id=? AND is_required=0", id));
            assertEquals(2, count("SELECT COUNT(*) FROM fmea_header WHERE project_id=? AND approved_at IS NULL", id));
            assertEquals(18, count("SELECT COUNT(*) FROM ppap_element WHERE project_id=? AND status='未完成'", id));
            assertEquals(1, count("SELECT COUNT(*) FROM apqp_project_member WHERE project_id=? AND user_id=? AND member_role='项目经理'", id, user));
            assertTrue(projects.list(null).stream().anyMatch(p -> p.getId().equals(id)));
        }
    }

    @Test
    void readOnlyWorkspaceDoesNotMarkBlankProjectAsUsed() {
        try (var ignored = as(ADMIN)) {
            long id = create();
            gates.overview(id);
            fmea.canvas(id, "DFMEA");
            fmea.canvas(id, "PFMEA");
            ppap.view(id);
            assertEquals(0, count("SELECT business_started FROM apqp_project WHERE id=?", id));
            projects.delete(id);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"apqp", "fmea", "pfd", "cp", "ppap", "floor", "spc", "msa"})
    void moduleWritesMarkProjectUsedInTheirTransaction(String module) {
        try (var ignored = as(ADMIN)) {
            long id = create();
            switch (module) {
                case "apqp" -> {
                    long doc = jdbc.queryForObject("SELECT id FROM apqp_deliverable WHERE project_id=? AND code='P1-01'", Long.class, id);
                    gates.updateDeliverable(doc, new DeliverableSaveRequest(null, "项目经理", "test", Map.of(), Map.of(), Map.of()), "test");
                }
                case "fmea" -> fmea.updatePlan(id, "DFMEA", new com.apqp.tools.fmea.dto.FmeaPlanRequest(null, "team", null, null, null, null, null));
                case "pfd" -> pfd.createFlow(new com.apqp.tools.pfd.dto.FlowSaveRequest(id, "PFD", "flow", "PROCESS", null));
                case "cp" -> cp.createPlan(id, "PRE_LAUNCH", null, null, null, "test");
                case "ppap" -> ppap.updateLevel(id, 2);
                case "floor" -> floor.createPlan(id, "floor");
                case "spc" -> {
                    var item = new com.apqp.tools.spc.entity.SpcMeasurement();
                    item.setCode("monitor"); item.setName("monitor");
                    spc.createMeasurement(id, item);
                }
                case "msa" -> {
                    long doc = jdbc.queryForObject("SELECT id FROM apqp_deliverable WHERE project_id=? AND code='P3-09'", Long.class, id);
                    msa.upsertFromDeliverable(doc, "row1", id, "project", null, null, "gauge", "characteristic", "GRR", null, null, null, null);
                }
                default -> fail(module);
            }
            assertEquals(1, count("SELECT business_started FROM apqp_project WHERE id=?", id));
            denied(409, () -> projects.delete(id));
        }
    }

    @Test
    void enabledAdministratorKeepsCrossProjectAccessEvenWithMemberScope() {
        long id;
        try (var ignored = as(CREATOR)) { id = create(); }
        jdbc.update("UPDATE sys_role SET data_scope='MEMBER' WHERE id=?", adminRole);
        try (var ignored = as(ADMIN)) {
            assertTrue(access.seesAllProjects());
            assertNotNull(projects.get(id));
            projects.delete(id);
        } finally {
            jdbc.update("UPDATE sys_role SET data_scope='ALL' WHERE id=?", adminRole);
        }
    }

    @Test
    void creationRequiresManageNotJustAllDataScope() {
        for (long user : List.of(OTHER, ALL)) try (var ignored = as(user)) {
            denied(403, this::create);
        }
    }

    @Test
    void initializerFailureRollsBackProjectAndMember() {
        String code = "ROLLBACK-" + sequence.incrementAndGet();
        try (var ignored = as(ADMIN)) {
            doThrow(new BizException(500, "initialization failed")).when(schemas).all();
            try {
                denied(500, () -> projects.create(request(code)));
                assertEquals(0, count("SELECT COUNT(*) FROM apqp_project WHERE code=?", code));
                assertEquals(0, count("SELECT COUNT(*) FROM apqp_project_member m WHERE NOT EXISTS(SELECT 1 FROM apqp_project p WHERE p.id=m.project_id)"));
            } finally {
                Mockito.reset(schemas);
            }
        }
    }

    @Test
    void hidingIsPerAccountPersistentIdempotentAndDoesNotRevokeAccess() {
        long id;
        try (var ignored = as(CREATOR)) {
            id = create();
            projects.addMember(id, OTHER, "成员");
            projects.setVisibility(id, true);
            projects.setVisibility(id, true);
            assertFalse(projects.list(null).stream().anyMatch(p -> p.getId().equals(id)));
            assertTrue(projects.list(null, true).stream().anyMatch(p -> p.getId().equals(id) && p.isHidden()));
            assertNotNull(projects.get(id));
        }
        try (var ignored = as(OTHER)) {
            assertTrue(projects.list(null).stream().anyMatch(p -> p.getId().equals(id)));
            projects.setVisibility(id, true);
            projects.setVisibility(id, false);
            projects.setVisibility(id, false);
        }
        try (var ignored = as(CREATOR)) {
            assertFalse(projects.list(null).stream().anyMatch(p -> p.getId().equals(id)));
            projects.setVisibility(id, false);
            assertTrue(projects.list(null).stream().anyMatch(p -> p.getId().equals(id)));
        }
        assertEquals(2, count("SELECT COUNT(*) FROM apqp_project_visibility WHERE project_id=?", id));
    }

    @Test
    void includeHiddenAndRestoreCannotGrantAccess() {
        long id;
        try (var ignored = as(ADMIN)) { id = create(); }
        try (var ignored = as(OTHER)) {
            denied(403, () -> projects.setVisibility(id, true));
            denied(403, () -> projects.setVisibility(id, false));
            assertTrue(projects.list(null, true).stream().noneMatch(p -> p.getId().equals(id)));
        }
    }

    @Test
    void onlyAdminCanDeleteAndDeletedCodesStayReserved() {
        long id;
        String code = "RESERVED-" + sequence.incrementAndGet();
        try (var ignored = as(ADMIN)) { id = projects.create(request(code)); }
        for (long user : List.of(CREATOR, ALL, WILDCARD)) try (var ignored = as(user)) {
            denied(403, () -> projects.delete(id));
        }
        try (var ignored = as(ADMIN)) {
            projects.delete(id);
            assertEquals(1, count("SELECT deleted FROM apqp_project WHERE id=?", id));
            assertEquals(0, count("SELECT COUNT(*) FROM apqp_deliverable WHERE project_id=? AND deleted=0", id));
            denied(404, () -> projects.get(id));
            denied(404, () -> projects.setVisibility(id, false));
            assertFalse(access.canAccess(id));
            denied(409, () -> projects.create(request(code)));
            denied(409, () -> projects.delete(1L));
        }
    }

    @Test
    void businessUseCannotBeErasedAndFailedWritesRollbackMarker() {
        try (var ignored = as(ADMIN)) {
            long id = create();
            var invalid = new ProductNodeSaveRequest(id, null, "零件", "P", "part", null, null, null, null, null, null, null);
            denied(400, () -> products.create(invalid));
            assertEquals(0, count("SELECT business_started FROM apqp_project WHERE id=?", id));
            var valid = new ProductNodeSaveRequest(id, null, "系统", "P", "part", null, null, null, null, null, null, null);
            long node = products.create(valid);
            products.delete(node);
            assertEquals(1, count("SELECT business_started FROM apqp_project WHERE id=?", id));
            denied(409, () -> projects.delete(id));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"stage", "deliverable", "fmea", "ppap", "pfd", "bom", "cp", "spc", "msa", "floor", "msa-origin", "package", "fmea-row"})
    void currentAndHistoricalBusinessRecordsAreNeverDeleted(String kind) {
        try (var ignored = as(ADMIN)) {
            long id = create();
            long record = 9900000 + sequence.incrementAndGet();
            switch (kind) {
                case "stage" -> jdbc.update("UPDATE apqp_stage SET gate_status='已退回' WHERE project_id=? AND phase=1", id);
                case "deliverable" -> jdbc.update("UPDATE apqp_deliverable SET content='filled' WHERE project_id=? AND code='P1-01'", id);
                case "fmea" -> jdbc.update("UPDATE fmea_header SET plan_team='team' WHERE project_id=?", id);
                case "ppap" -> jdbc.update("UPDATE ppap_element SET evidence='evidence' WHERE project_id=? AND element_no=1", id);
                case "pfd" -> jdbc.update("INSERT INTO biz_process_flow(id,project_id,name,deleted) VALUES(?,?,'flow',1)", record, id);
                case "bom" -> jdbc.update("INSERT INTO biz_product_node(id,project_id,node_type,name,deleted) VALUES(?,?,'系统','node',1)", record, id);
                case "cp" -> jdbc.update("INSERT INTO control_plan(id,project_id,stage,deleted) VALUES(?,?,'PRODUCTION',1)", record, id);
                case "spc" -> jdbc.update("INSERT INTO spc_measurement(id,project_id,code,name,deleted) VALUES(?,?,'M','monitor',1)", record, id);
                case "msa" -> jdbc.update("INSERT INTO msa_study(id,project_id,code,deleted) VALUES(?,?,'M',1)", record, id);
                case "floor" -> jdbc.update("INSERT INTO biz_floor_plan(id,project_id,name,deleted) VALUES(?,?,'floor',1)", record, id);
                case "msa-origin" -> jdbc.update("INSERT INTO msa_plan(id,code,origin_deliverable_id,deleted) VALUES(?,?,(SELECT id FROM apqp_deliverable WHERE project_id=? AND code='P3-09'),1)", record, "MP-" + record, id);
                case "package" -> jdbc.update("INSERT INTO ppap_package(id,project_id,zip_name,deleted) VALUES(?,?,'PK',1)", record, id);
                case "fmea-row" -> jdbc.update("INSERT INTO fmea_row(id,fmea_id,deleted) VALUES(?,(SELECT id FROM fmea_header WHERE project_id=? AND fmea_type='PFMEA'),1)", record, id);
                default -> fail(kind);
            }
            denied(409, () -> projects.delete(id));
            assertEquals(0, count("SELECT deleted FROM apqp_project WHERE id=?", id));
        }
    }

    @Test
    void administratorSelfApprovalExceptionStillEnforcesStateAndReason() {
        long id;
        try (var ignored = as(ADMIN)) { id = create(); projects.addMember(id, CREATOR, "成员"); }
        long doc = jdbc.queryForObject("SELECT id FROM apqp_deliverable WHERE project_id=? AND code='P1-01'", Long.class, id);
        jdbc.update("UPDATE apqp_deliverable SET status='待审批',submitted_by=? WHERE id=?", "test-" + CREATOR, doc);
        try (var ignored = as(CREATOR)) {
            denied(403, () -> gates.approve(doc, "test-" + CREATOR));
            denied(403, () -> gates.reject(doc, "reason", "test-" + CREATOR));
        }
        jdbc.update("UPDATE apqp_deliverable SET submitted_by=? WHERE id=?", "test-" + ADMIN, doc);
        try (var ignored = as(ADMIN)) {
            gates.approve(doc, "test-" + ADMIN);
            denied(400, () -> gates.approve(doc, "test-" + ADMIN));
            jdbc.update("UPDATE apqp_deliverable SET status='待审批' WHERE id=?", doc);
            denied(400, () -> gates.reject(doc, "", "test-" + ADMIN));
            gates.reject(doc, "correction required", "test-" + ADMIN);
            assertEquals(1, count("SELECT COUNT(*) FROM apqp_deliverable WHERE id=? AND status='已退回' AND reject_reason='correction required'", doc));
            denied(400, () -> gates.submit(doc, "test-" + ADMIN));
            long stage = jdbc.queryForObject("SELECT id FROM apqp_stage WHERE project_id=? AND phase=1", Long.class, id);
            denied(400, () -> gates.reviewGate(stage, "已通过", "", "test-" + ADMIN));
        }
        jdbc.update("UPDATE apqp_deliverable SET status='待审批' WHERE id=?", doc);
        jdbc.update("UPDATE sys_role SET status=0 WHERE id=?", adminRole);
        try (var ignored = as(ADMIN)) {
            assertFalse(StpUtil.hasRole("admin"));
            denied(403, () -> gates.approve(doc, "test-" + ADMIN));
        } finally {
            jdbc.update("UPDATE sys_role SET status=1 WHERE id=?", adminRole);
        }
    }

    @Test
    void duplicateCreationIsAtomicUnderConcurrency() throws Exception {
        String code = "RACE-CODE-" + sequence.incrementAndGet();
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Integer> create = () -> {
                try (var ignored = as(ADMIN)) {
                    start.await(5, TimeUnit.SECONDS);
                    try { projects.create(request(code)); return 200; }
                    catch (BizException exception) { return exception.getCode(); }
                }
            };
            var a = pool.submit(create); var b = pool.submit(create); start.countDown();
            assertEquals(List.of(200, 409), java.util.stream.Stream.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS)).sorted().toList());
        }
    }

    @Test
    void deleteAndSaveSerializeOnTheProjectRow() throws Exception {
        for (boolean deleteFirst : List.of(true, false)) {
            long id;
            try (var ignored = as(ADMIN)) { id = create(); }
            var locked = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            var attempted = new CountDownLatch(1);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var first = pool.submit(() -> {
                    try (var ignored = as(ADMIN)) {
                        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                            lifecycle.lockAlive(id);
                            locked.countDown();
                            await(release);
                            if (deleteFirst) projects.delete(id);
                            else products.create(new ProductNodeSaveRequest(id, null, "系统", null, "node", null, null, null, null, null, null, null));
                        });
                    }
                });
                assertTrue(locked.await(5, TimeUnit.SECONDS));
                var second = pool.submit(() -> {
                    try (var ignored = as(ADMIN)) {
                        attempted.countDown();
                        return denied(deleteFirst ? 404 : 409, () -> {
                            if (deleteFirst) products.create(new ProductNodeSaveRequest(id, null, "系统", null, "node", null, null, null, null, null, null, null));
                            else projects.delete(id);
                        }).getCode();
                    }
                });
                assertTrue(attempted.await(5, TimeUnit.SECONDS));
                release.countDown();
                first.get(15, TimeUnit.SECONDS);
                assertEquals(deleteFirst ? 404 : 409, second.get(15, TimeUnit.SECONDS));
                assertEquals(deleteFirst ? 0 : 1, count("SELECT COUNT(*) FROM biz_product_node WHERE project_id=?", id));
            } finally {
                release.countDown();
            }
        }
    }

    private void await(CountDownLatch latch) {
        try { assertTrue(latch.await(10, TimeUnit.SECONDS)); }
        catch (InterruptedException exception) { Thread.currentThread().interrupt(); throw new IllegalStateException(exception); }
    }
}
