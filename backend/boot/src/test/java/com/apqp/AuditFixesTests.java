package com.apqp;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.core.PageResult;
import com.apqp.common.exception.BizException;
import com.apqp.system.dto.RoleSaveRequest;
import com.apqp.system.dto.UserSaveRequest;
import com.apqp.system.entity.SysDept;
import com.apqp.system.service.PermissionService;
import com.apqp.system.service.SysDeptService;
import com.apqp.system.service.SysRoleService;
import com.apqp.system.service.SysUserService;
import com.apqp.tools.apqp.service.ApqpGateService;
import com.apqp.tools.apqp.service.FormDataBinder;
import com.apqp.tools.cp.dto.CpRowSaveRequest;
import com.apqp.tools.cp.service.ControlPlanService;
import com.apqp.tools.fmea.dto.CharacteristicLibraryRequest;
import com.apqp.tools.fmea.dto.FmeaCompleteness;
import com.apqp.tools.fmea.dto.FmeaRowSaveRequest;
import com.apqp.tools.fmea.dto.StructureSaveRequest;
import com.apqp.tools.fmea.service.FmeaService;
import com.apqp.tools.msa.entity.MsaGauge;
import com.apqp.tools.msa.export.MsaExportService;
import com.apqp.tools.msa.service.MsaGaugeService;
import com.apqp.tools.msa.service.MsaPlanService;
import com.apqp.tools.pfd.dto.FlowSaveRequest;
import com.apqp.tools.pfd.dto.StepSaveRequest;
import com.apqp.tools.pfd.service.PfdService;
import com.apqp.tools.ppap.service.PpapService;
import com.apqp.tools.product.dto.ProductNodeSaveRequest;
import com.apqp.tools.product.service.ProductStructureService;
import com.apqp.tools.project.dto.ProjectSaveRequest;
import com.apqp.tools.project.service.ApqpProjectService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;

/**
 * 审计修复回归：特性库项目归属、MSA 计划导出范围、部分更新不清授权、
 * GET 接口不写库、交付物部分保存不覆盖整份表单。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:audit-fixes;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.h2.console.enabled=false", "apqp.bootstrap.demo-data=false",
        "apqp.ai.enabled=false", "logging.level.com.apqp=warn"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuditFixesTests {

    private static final long OWNER = 930001;
    private static final long OUTSIDER = 930002;
    private static final long DICT_USER = 930003;
    private static final long ROLE_ID = 930010;
    private static final long DICT_ROLE_ID = 930011;
    private static final long CLEAR_ROLE_ID = 930012;
    private static final long APPROVER = 930005;
    private static final long APPROVER_ROLE_ID = 930013;

    @Autowired ApqpProjectService projects;
    @Autowired FmeaService fmea;
    @Autowired PfdService pfd;
    @Autowired MsaExportService msaExport;
    @Autowired SysRoleService roles;
    @Autowired SysUserService users;
    @Autowired SysDeptService depts;
    @Autowired ApqpGateService gates;
    @Autowired PpapService ppap;
    @Autowired ControlPlanService cp;
    @Autowired MsaGaugeService gauges;
    @Autowired MsaPlanService msaPlans;
    @Autowired ProductStructureService products;
    @Autowired FormDataBinder binder;
    @Autowired PermissionService permissions;
    @Autowired JdbcTemplate jdbc;
    @Autowired tools.jackson.databind.ObjectMapper json;

    private long projectId;

    @BeforeAll
    void setup() {
        jdbc.update("INSERT INTO sys_role(id,role_code,role_name,data_scope,status,deleted) "
                + "VALUES(?, 'af_member', 'AF member', 'MEMBER', 1, 0)", ROLE_ID);
        for (String point : List.of("project.manage", "doc.edit", "doc.view", "pfd.edit",
                "fmea.edit", "msa.edit", "spc.edit", "cp.edit")) {
            jdbc.update("INSERT INTO sys_role_permission(role_id,permission) VALUES(?,?)", ROLE_ID, point);
        }
        jdbc.update("INSERT INTO sys_role(id,role_code,role_name,data_scope,status,deleted) "
                + "VALUES(?, 'af_dict', 'AF dict', 'MEMBER', 1, 0)", DICT_ROLE_ID);
        jdbc.update("INSERT INTO sys_role_permission(role_id,permission) VALUES(?, 'dict.edit')", DICT_ROLE_ID);
        jdbc.update("INSERT INTO sys_role(id,role_code,role_name,data_scope,status,deleted) "
                + "VALUES(?, 'af_clear', 'AF clear', 'MEMBER', 1, 0)", CLEAR_ROLE_ID);
        jdbc.update("INSERT INTO sys_role_permission(role_id,permission) VALUES(?, 'doc.view')", CLEAR_ROLE_ID);
        jdbc.update("INSERT INTO sys_role(id,role_code,role_name,data_scope,status,deleted) "
                + "VALUES(?, 'af_approve', 'AF approver', 'MEMBER', 1, 0)", APPROVER_ROLE_ID);
        jdbc.update("INSERT INTO sys_role_permission(role_id,permission) VALUES(?, 'doc.view')", APPROVER_ROLE_ID);
        jdbc.update("INSERT INTO sys_role_permission(role_id,permission) VALUES(?, 'doc.approve')", APPROVER_ROLE_ID);
        for (long user : List.of(OWNER, OUTSIDER, DICT_USER, 930004L, APPROVER)) {
            jdbc.update("INSERT INTO sys_user(id,username,password,status,deleted) VALUES(?,?,?,1,0)",
                    user, "af-" + user, "not-a-login-password");
        }
        jdbc.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(?,?)", OWNER, ROLE_ID);
        jdbc.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(?,?)", OUTSIDER, ROLE_ID);
        jdbc.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(?,?)", DICT_USER, DICT_ROLE_ID);
        jdbc.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(?,?)", 930004L, CLEAR_ROLE_ID);
        jdbc.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(?,?)", APPROVER, APPROVER_ROLE_ID);

        try (var ignored = as(OWNER)) {
            projectId = projects.create(new ProjectSaveRequest(
                    "AF-1", "Audit fixes", "Cust", "P-1", "OldProd", null, null));
            projects.addMember(projectId, APPROVER, "成员");
        }
    }

    private MockedStatic<StpUtil> as(long user) {
        MockedStatic<StpUtil> stp = Mockito.mockStatic(StpUtil.class);
        stp.when(StpUtil::isLogin).thenReturn(true);
        stp.when(StpUtil::getLoginIdAsLong).thenReturn(user);
        stp.when(StpUtil::getLoginIdAsString).thenReturn(Long.toString(user));
        SaSession session = new SaSession("af-" + user);
        session.set("username", "af-" + user);
        stp.when(StpUtil::getSession).thenReturn(session);
        stp.when(() -> StpUtil.hasRole(anyString())).thenAnswer(call -> permissions.rolesOf(user).contains(call.getArgument(0)));
        stp.when(() -> StpUtil.hasPermission(anyString())).thenAnswer(call -> {
            List<String> points = permissions.permissionsOf(user);
            return points.contains("*") || points.contains(call.getArgument(0));
        });
        return stp;
    }

    /** #1 项目特性库条目：非成员不能改/删；公司级条目需要 dict.edit。 */
    @Test
    void characteristicLibraryWriteRequiresOwnership() {
        long entryId;
        try (var ignored = as(OWNER)) {
            entryId = fmea.createCharacteristicLibrary(projectId, new CharacteristicLibraryRequest(
                    "PRODUCT", "AF-C1", "特性一", null, null, null));
        }
        try (var ignored = as(OUTSIDER)) {
            assertThrows(BizException.class, () -> fmea.updateCharacteristicLibrary(entryId,
                    new CharacteristicLibraryRequest("PRODUCT", "AF-C1", "被越权修改", null, null, null)));
            assertThrows(BizException.class, () -> fmea.deleteCharacteristicLibrary(entryId));
        }
        try (var ignored = as(OWNER)) {
            fmea.updateCharacteristicLibrary(entryId,
                    new CharacteristicLibraryRequest("PRODUCT", "AF-C1", "本人可改", null, null, null));
        }

        long companyId;
        try (var ignored = as(OWNER)) {
            companyId = fmea.createCharacteristicLibrary(null, new CharacteristicLibraryRequest(
                    "PRODUCT", "AF-C2", "公司级条目", null, null, null));
            assertThrows(BizException.class, () -> fmea.deleteCharacteristicLibrary(companyId));
        }
        try (var ignored = as(DICT_USER)) {
            fmea.deleteCharacteristicLibrary(companyId);
        }
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM fmea_characteristic_library WHERE id=? AND deleted=0",
                Integer.class, companyId));
    }

    /** #2 MSA 计划导出只包含公司级与当前用户可见项目的计划。 */
    @Test
    void msaPlanExportRespectsProjectScope() {
        jdbc.update("INSERT INTO msa_plan(id,code,char_name,project_id,status,deleted) "
                + "VALUES(930020,'AF-COMPANY-PLAN','公司级',NULL,'计划',0)");
        jdbc.update("INSERT INTO msa_plan(id,code,char_name,project_id,status,deleted) "
                + "VALUES(930021,'AF-PROJECT-PLAN','项目级',?,'计划',0)", projectId);

        String outsiderText;
        try (var ignored = as(OUTSIDER)) {
            outsiderText = docxText(msaExport.exportPlans("docx").bytes());
        }
        assertTrue(outsiderText.contains("AF-COMPANY-PLAN"));
        assertTrue(!outsiderText.contains("AF-PROJECT-PLAN"));

        String ownerText;
        try (var ignored = as(OWNER)) {
            ownerText = docxText(msaExport.exportPlans("docx").bytes());
        }
        assertTrue(ownerText.contains("AF-COMPANY-PLAN"));
        assertTrue(ownerText.contains("AF-PROJECT-PLAN"));
    }

    /** #4 部分更新（permissions 为 null）不清空已有权限；显式 [] 才清空。 */
    @Test
    void partialRoleUpdateKeepsPermissions() {
        try (var ignored = as(OWNER)) {
            roles.save(new RoleSaveRequest(ROLE_ID, "af_member", "AF member renamed",
                    "MEMBER", 0, 1, null));
            assertEquals(8, permissionCount(ROLE_ID));

            roles.save(new RoleSaveRequest(CLEAR_ROLE_ID, "af_clear", "AF clear",
                    "MEMBER", 0, 1, List.of()));
            assertEquals(0, permissionCount(CLEAR_ROLE_ID));
        }
    }

    /** #4 部分更新（roleIds 为 null）不清空用户角色；显式 [] 才清空。 */
    @Test
    void partialUserUpdateKeepsRoles() {
        try (var ignored = as(OWNER)) {
            users.save(930004L, new UserSaveRequest(930004L, "af-930004", null, "AF user",
                    null, null, null, 1, null));
            assertEquals(1, roleCount(930004L));

            users.save(930004L, new UserSaveRequest(930004L, "af-930004", null, "AF user",
                    null, null, null, 1, List.of()));
            assertEquals(0, roleCount(930004L));
        }
    }

    /** #6 PFD 列表只改返回对象的版本号，不回写数据库。 */
    @Test
    void listingFlowsDoesNotRewriteVersions() {
        long first;
        long second;
        try (var ignored = as(OWNER)) {
            first = pfd.createFlow(new FlowSaveRequest(projectId, "AF-F1", "Flow 1", "PROCESS", null));
            second = pfd.createFlow(new FlowSaveRequest(projectId, "AF-F2", "Flow 2", "PROCESS", null));
        }
        jdbc.update("UPDATE biz_process_flow SET version='V1.0' WHERE id=?", second);

        List<String> shown;
        try (var ignored = as(OWNER)) {
            shown = pfd.listFlows(projectId, null).stream()
                    .filter(flow -> flow.getId() == first || flow.getId() == second)
                    .map(flow -> flow.getVersion()).toList();
        }
        assertEquals(2, shown.size());
        assertEquals(2, shown.stream().distinct().count());
        assertEquals("V1.0", jdbc.queryForObject(
                "SELECT version FROM biz_process_flow WHERE id=?", String.class, second));
    }

    /** #6 PFMEA 画布只改返回对象名，不回写数据库。 */
    @Test
    void fmeaCanvasDoesNotRenamePersistedRoot() {
        Long headerId = jdbc.queryForObject(
                "SELECT id FROM fmea_header WHERE project_id=? AND fmea_type='PFMEA'",
                Long.class, projectId);
        jdbc.update("INSERT INTO fmea_structure(id,fmea_id,parent_id,node_type,name,seq,deleted) "
                + "VALUES(930030,?,NULL,'过程项','OldProd',1,0)", headerId);
        jdbc.update("UPDATE apqp_project SET product_name='NewProd' WHERE id=?", projectId);

        String shown;
        try (var ignored = as(OWNER)) {
            shown = fmea.canvas(projectId, "PFMEA").structures().get(0).getName();
        }
        assertEquals("NewProd", shown);
        assertEquals("OldProd", jdbc.queryForObject(
                "SELECT name FROM fmea_structure WHERE id=930030", String.class));
    }

    /** #15 交付物部分保存：未带 fields/tables 时沿用旧 JSON；显式空对象才清空。 */
    @Test
    void partialDeliverableSaveKeepsFormData() {
        String oldJson = "{\"fields\":{\"a\":\"1\"},\"tables\":{\"t\":[{\"c\":\"x\"}]},\"sign\":{}}";

        String merged = binder.build(null, null, null, null, oldJson);
        assertTrue(merged.contains("\"a\":\"1\""));
        assertTrue(merged.contains("\"c\":\"x\""));

        String cleared = binder.build(null, Map.of(), Map.of(), null, oldJson);
        assertTrue(!cleared.contains("\"a\""));
        assertTrue(!cleared.contains("\"c\""));
        assertTrue(cleared.contains("\"fields\":{}"));
        assertTrue(cleared.contains("\"tables\":{}"));
    }

    /** #3 清空字段必须真正落库（结构、分析行、控制计划、量具、产品节点、部门、用户）。 */
    @Test
    void clearingFieldsWritesNull() {
        try (var ignored = as(OWNER)) {
            long rootId = fmea.createStructure(projectId, "PFMEA",
                    new StructureSaveRequest(null, "过程项", "根节点", "功能", "要求", null, null));
            long childId = fmea.createStructure(projectId, "PFMEA",
                    new StructureSaveRequest(rootId, "过程步骤", "工序 A", "功能 A", "要求 A", null, null));
            fmea.updateStructure(childId, new StructureSaveRequest(rootId, "过程步骤", "工序 A",
                    null, null, null, null));
            assertNull(jdbc.queryForObject("SELECT function_desc FROM fmea_structure WHERE id=?",
                    String.class, childId));
            assertNull(jdbc.queryForObject("SELECT requirement FROM fmea_structure WHERE id=?",
                    String.class, childId));

            long rowId = fmea.createRow(projectId, "PFMEA", new FmeaRowSaveRequest(
                    childId, "FE", "FM", "FC", "PC", "DC", 8, 5, 4, "降低", "备注", "C-1", "CC",
                    null, null, null, null, null, null, 6, 5, 4, "备注"));
            fmea.updateRow(rowId, new FmeaRowSaveRequest(
                    childId, "FE", "FM", "FC", "PC", "DC", 8, 5, 4, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null));
            assertNull(jdbc.queryForObject("SELECT decision FROM fmea_row WHERE id=?",
                    String.class, rowId));
            assertNull(jdbc.queryForObject("SELECT post_ap FROM fmea_row WHERE id=?",
                    String.class, rowId));
            assertNull(jdbc.queryForObject("SELECT post_severity FROM fmea_row WHERE id=?",
                    Integer.class, rowId));

            long planId = cp.createPlan(projectId, "PRODUCTION", null, null, null, null);
            long cpRowId = cp.addRow(planId, new CpRowSaveRequest(null, "010", "工序 A", "特性 A",
                    null, null, "10±0.1", "首件", "5", null, null, null, null, null,
                    true, "XBAR-R", null, null, null, null));
            cp.updateRow(cpRowId, new CpRowSaveRequest(null, "010", "工序 A", "特性 A",
                    null, null, "10±0.1", "首件", "5", null, null, null, null, null,
                    false, null, null, null, null, null));
            assertNull(jdbc.queryForObject("SELECT spc_chart_type FROM cp_row WHERE id=?",
                    String.class, cpRowId));
            assertEquals(0, jdbc.queryForObject("SELECT spc_applied FROM cp_row WHERE id=?",
                    Integer.class, cpRowId));

            MsaGauge gauge = new MsaGauge();
            gauge.setCode("AF-G-" + System.nanoTime());
            gauge.setName("游标卡尺");
            gauge.setGaugeType("长度");
            gauge.setUnit("mm");
            gauge.setStatus("在用");
            gauge.setCalibratedAt(LocalDate.of(2026, 1, 1));
            gauge.setNextCalibrate(LocalDate.of(2026, 12, 31));
            long gaugeId = gauges.save(gauge);
            MsaGauge patch = new MsaGauge();
            patch.setId(gaugeId);
            patch.setCode(gauge.getCode());
            patch.setName("游标卡尺");
            patch.setGaugeType("长度");
            patch.setUnit("mm");
            patch.setStatus("在用");
            gauges.save(patch);
            assertNull(jdbc.queryForObject("SELECT calibrated_at FROM msa_gauge WHERE id=?",
                    Object.class, gaugeId));
            assertNull(jdbc.queryForObject("SELECT next_calibrate FROM msa_gauge WHERE id=?",
                    Object.class, gaugeId));

            long nodeId = products.create(new ProductNodeSaveRequest(projectId, null, "系统", "SYS-1",
                    "系统节点", null, "规格", "材料", BigDecimal.ONE, 0, "CC", "备注"));
            products.update(nodeId, new ProductNodeSaveRequest(projectId, null, "系统", "SYS-1",
                    "系统节点", null, null, null, null, 0, null, null));
            assertNull(jdbc.queryForObject("SELECT spec FROM biz_product_node WHERE id=?",
                    String.class, nodeId));
            assertNull(jdbc.queryForObject("SELECT material FROM biz_product_node WHERE id=?",
                    String.class, nodeId));
            assertNull(jdbc.queryForObject("SELECT qty FROM biz_product_node WHERE id=?",
                    BigDecimal.class, nodeId));

            SysDept dept = new SysDept();
            dept.setDeptCode("AF-D");
            dept.setDeptName("测试部门");
            dept.setVpUserId(930004L);
            dept.setVpName("AF user");
            dept.setSortNo(0);
            dept.setStatus(1);
            long deptId = depts.save(dept);
            SysDept deptPatch = new SysDept();
            deptPatch.setId(deptId);
            deptPatch.setDeptCode("AF-D");
            deptPatch.setDeptName("测试部门");
            deptPatch.setSortNo(0);
            deptPatch.setStatus(1);
            depts.save(deptPatch);
            assertNull(jdbc.queryForObject("SELECT vp_user_id FROM sys_dept WHERE id=?",
                    Long.class, deptId));

            users.save(930004L, new UserSaveRequest(930004L, "af-930004", null, "AF user",
                    deptId, "af@example.com", "12345678", 1, null));
            users.save(930004L, new UserSaveRequest(930004L, "af-930004", null, "AF user",
                    null, null, null, 1, null));
            assertNull(jdbc.queryForObject("SELECT dept_id FROM sys_user WHERE id=?",
                    Long.class, 930004L));
            assertNull(jdbc.queryForObject("SELECT email FROM sys_user WHERE id=?",
                    String.class, 930004L));
        }
    }

    /** #14 DFMEA 的「特性」节点与建节点白名单一致，发布校验不再报类型不符。 */
    @Test
    void dfmeaCharacteristicNodePassesCompleteness() {
        try (var ignored = as(OWNER)) {
            long rootId = fmea.createStructure(projectId, "DFMEA",
                    new StructureSaveRequest(null, "系统", "系统节点", null, null, null, null));
            fmea.createStructure(projectId, "DFMEA",
                    new StructureSaveRequest(rootId, "特性", "特性节点", null, null, null, null));

            FmeaCompleteness completeness = fmea.completeness(projectId, "DFMEA");
            List<String> messages = new java.util.ArrayList<>(completeness.blocking());
            completeness.steps().forEach(step -> messages.addAll(step.messages()));
            assertTrue(messages.stream().noneMatch(text -> text.contains("类型不符合")));
        }
    }

    /** #5 不能把结构节点挂到自己的子孙下，沿 parentId 向上的环检测必须拦住。 */
    @Test
    void fmeaStructureCannotBeMovedUnderOwnDescendant() {
        try (var ignored = as(OWNER)) {
            long root = fmea.createStructure(projectId, "DFMEA",
                    new StructureSaveRequest(null, "系统", "循环根", null, null, null, null));
            long child = fmea.createStructure(projectId, "DFMEA",
                    new StructureSaveRequest(root, "子系统", "循环子", null, null, null, null));
            long grand = fmea.createStructure(projectId, "DFMEA",
                    new StructureSaveRequest(child, "零件", "循环孙", null, null, null, null));
            BizException error = assertThrows(BizException.class, () -> fmea.updateStructure(child,
                    new StructureSaveRequest(grand, "子系统", "循环子", null, null, null, null)));
            assertTrue(error.getMessage().contains("下级节点"));
        }
    }

    /** #7 被 PFMEA / 控制计划引用的 PFD 工序不能直接删除。 */
    @Test
    void deletingReferencedPfdStepIsBlocked() {
        long flowId;
        long stepId;
        try (var ignored = as(OWNER)) {
            flowId = pfd.createFlow(new FlowSaveRequest(projectId, "AF-REF-F", "引用流程", "PROCESS", null));
            stepId = pfd.createStep(flowId, new StepSaveRequest(null, "被引用工序", "加工",
                    null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null, "草稿", null)).getId();
        }
        Long headerId = jdbc.queryForObject(
                "SELECT id FROM fmea_header WHERE project_id=? AND fmea_type='PFMEA'", Long.class, projectId);
        jdbc.update("INSERT INTO fmea_structure(id,fmea_id,parent_id,node_type,name,step_id,deleted) "
                + "VALUES(930040,?,NULL,'过程步骤','引用节点',?,0)", headerId, stepId);
        try (var ignored = as(OWNER)) {
            BizException error = assertThrows(BizException.class, () -> pfd.deleteStep(stepId));
            assertTrue(error.getMessage().contains("PFMEA"));
        }
        jdbc.update("DELETE FROM fmea_structure WHERE id=930040");

        // cp_row 无外键：引用检查只看 step_id，不需要真的建一份控制计划。
        jdbc.update("INSERT INTO cp_row(id,cp_id,step_id,deleted) VALUES(930042,999999,?,0)", stepId);
        try (var ignored = as(OWNER)) {
            BizException error = assertThrows(BizException.class, () -> pfd.deleteStep(stepId));
            assertTrue(error.getMessage().contains("控制计划"));
        }
        jdbc.update("DELETE FROM cp_row WHERE id=930042");
        try (var ignored = as(OWNER)) {
            pfd.deleteStep(stepId);
        }
    }

    /** #11 PFMEA RESET 删除被控制计划引用的分析行后，已批准的控制计划要显示「需复核」。 */
    @Test
    void pfdResetMarksControlPlansStale() {
        long flowId;
        try (var ignored = as(OWNER)) {
            flowId = pfd.createFlow(new FlowSaveRequest(projectId, "AF-RST-F", "重建流程", "PROCESS", null));
            pfd.createStep(flowId, new StepSaveRequest(null, "重建工序", "加工",
                    null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null, "草稿", null));
            fmea.structureFromPfd(projectId, "PFMEA", flowId, "SYNC");
        }
        Long headerId = jdbc.queryForObject(
                "SELECT id FROM fmea_header WHERE project_id=? AND fmea_type='PFMEA'", Long.class, projectId);
        Long structureId = jdbc.queryForObject(
                "SELECT id FROM fmea_structure WHERE fmea_id=? AND source_pfd_id=? AND deleted=0",
                Long.class, headerId, flowId);
        jdbc.update("INSERT INTO fmea_row(id,fmea_id,structure_id,seq,fe_desc,fm_desc,fc_desc,"
                + "severity,occurrence,detection,ap,deleted) "
                + "VALUES(930050,?,?,1,'FE','FM','FC',7,4,3,'L',0)", headerId, structureId);
        jdbc.update("INSERT INTO control_plan(id,project_id,stage,status,deleted) "
                + "VALUES(930051,?,'QUALITY_TEST','已批准',0)", projectId);
        jdbc.update("INSERT INTO cp_row(id,cp_id,fmea_row_id,deleted) VALUES(930052,930051,930050,0)");

        Map<String, Object> result;
        try (var ignored = as(OWNER)) {
            result = fmea.structureFromPfd(projectId, "PFMEA", flowId, "RESET");
        }
        assertEquals(1, ((Number) result.get("referencedCpRows")).intValue());
        String reason = jdbc.queryForObject(
                "SELECT stale_reason FROM control_plan WHERE id=930051", String.class);
        assertNotNull(reason);
        assertTrue(reason.contains("重建"));
        // 引用已删除分析行的 cp_row 必须断开，草稿计划也不能留下失效的 fmea_row_id
        assertNull(jdbc.queryForObject(
                "SELECT fmea_row_id FROM cp_row WHERE id=930052", Long.class));
    }

    /** #8 成员被移出（逻辑删除）后重新添加，必须恢复旧行而不是撞唯一索引。 */
    @Test
    void logicallyDeletedMemberCanBeReAdded() {
        long userId = 930006;
        jdbc.update("INSERT INTO sys_user(id,username,password,status,deleted) VALUES(?,?,?,1,0)",
                userId, "af-" + userId, "not-a-login-password");
        try (var ignored = as(OWNER)) {
            long memberId = projects.addMember(projectId, userId, "成员");
            projects.removeMember(projectId, userId);
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM apqp_project_member "
                    + "WHERE project_id=? AND user_id=? AND deleted=0", Integer.class, projectId, userId));

            long restored = projects.addMember(projectId, userId, "只读");
            assertEquals(memberId, restored);
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM apqp_project_member "
                    + "WHERE project_id=? AND user_id=? AND deleted=0 AND member_role='只读'",
                    Integer.class, projectId, userId));
        }
    }

    /** #8 已删除用户/角色/量具仍占用唯一键，重复创建要返回 409 而不是 500。 */
    @Test
    void deletedRecordsStillReserveUniqueCodes() {
        jdbc.update("INSERT INTO sys_user(id,username,password,status,deleted) "
                + "VALUES(930007,'af-gone','x',1,1)");
        jdbc.update("INSERT INTO sys_role(id,role_code,role_name,status,deleted) "
                + "VALUES(930008,'af_gone_role','gone',1,1)");
        jdbc.update("INSERT INTO msa_gauge(id,code,name,gauge_type,unit,status,deleted) "
                + "VALUES(930009,'AF-G-GONE','卡尺','长度','mm','在用',1)");

        try (var ignored = as(OWNER)) {
            BizException username = assertThrows(BizException.class, () -> users.save(null,
                    new UserSaveRequest(null, "af-gone", "12345678", "gone", null, null, null, 1, null)));
            assertEquals(409, username.getCode());

            BizException role = assertThrows(BizException.class, () -> roles.save(
                    new RoleSaveRequest(null, "af_gone_role", "gone", "MEMBER", 0, 1, List.of())));
            assertEquals(409, role.getCode());
        }

        MsaGauge gauge = new MsaGauge();
        gauge.setCode("AF-G-GONE");
        gauge.setName("卡尺");
        gauge.setUnit("mm");
        gauge.setStatus("在用");
        BizException error = assertThrows(BizException.class, () -> gauges.save(gauge));
        assertEquals(409, error.getCode());
    }

    /** #9 仍是项目经理的用户不能直接删除，否则 guardLastManager 会把项目锁死。 */
    @Test
    void cannotDeleteUserWhoIsProjectManager() {
        try (var ignored = as(OWNER)) {
            BizException error = assertThrows(BizException.class, () -> users.delete(OWNER));
            assertTrue(error.getMessage().contains("项目经理"));
        }
    }

    /** #13 PPAP 导出找不到本阶段控制计划时必须报错，不能跨阶段兜底或装空表。 */
    @Test
    void ppapExportFailsWhenStageControlPlanMissing() {
        try (var ignored = as(OWNER)) {
            long other = projects.create(new ProjectSaveRequest(
                    "AF-PPAP-1", "PPAP 项目", null, null, null, null, null));
            jdbc.update("UPDATE apqp_deliverable SET status='已批准' "
                    + "WHERE project_id=? AND phase<4 AND is_required=1", other);
            BizException error = assertThrows(BizException.class,
                    () -> ppap.exportControlPlan(other, "PRE_LAUNCH"));
            assertTrue(error.getMessage().contains("控制计划"));
        }
    }

    /** #18 退回写 rejected_* 而不是 approved_*；批准时再清掉退回记录。 */
    @Test
    void rejectionUsesDedicatedFieldsAndApprovalClearsThem() {
        Long docId = jdbc.queryForObject(
                "SELECT id FROM apqp_deliverable WHERE project_id=? AND code='P1-01'",
                Long.class, projectId);
        jdbc.update("UPDATE apqp_deliverable SET status='待审批', submitted_by='af-930001', "
                + "submitted_at=now() WHERE id=?", docId);
        try (var ignored = as(APPROVER)) {
            gates.reject(docId, "请补充数据", "af-930005");
        }
        Map<String, Object> rejected = jdbc.queryForMap(
                "SELECT status, approved_by, rejected_by, rejected_at, reject_reason "
                        + "FROM apqp_deliverable WHERE id=?", docId);
        assertEquals("已退回", rejected.get("STATUS"));
        assertNull(rejected.get("APPROVED_BY"));
        assertEquals("af-930005", rejected.get("REJECTED_BY"));
        assertNotNull(rejected.get("REJECTED_AT"));
        assertEquals("请补充数据", rejected.get("REJECT_REASON"));

        jdbc.update("UPDATE apqp_deliverable SET status='待审批' WHERE id=?", docId);
        try (var ignored = as(APPROVER)) {
            gates.approve(docId, "af-930005");
        }
        Map<String, Object> approved = jdbc.queryForMap(
                "SELECT approved_by, rejected_by, reject_reason FROM apqp_deliverable WHERE id=?", docId);
        assertEquals("af-930005", approved.get("APPROVED_BY"));
        assertNull(approved.get("REJECTED_BY"));
        assertNull(approved.get("REJECT_REASON"));
    }

    /** #16 已删除工序的编号仍占唯一索引：不能复用，自动编号要跳过它。 */
    @Test
    void deletedStepNumberIsNotReused() {
        long flowId;
        try (var ignored = as(OWNER)) {
            flowId = pfd.createFlow(new FlowSaveRequest(projectId, "AF-STEP-F", "编号流程", "PROCESS", null));
            pfd.createStep(flowId, stepRequest("010", "工序 1"));
            long second = pfd.createStep(flowId, stepRequest("020", "工序 2")).getId();
            pfd.deleteStep(second);

            BizException duplicate = assertThrows(BizException.class,
                    () -> pfd.createStep(flowId, stepRequest("020", "工序 2b")));
            assertTrue(duplicate.getMessage().contains("占用"));

            var generated = pfd.createStep(flowId, stepRequest(null, "工序 3"));
            assertEquals("030", generated.getStepNo());
        }
    }

    /** #19 部门仍被量具引用时不能删除。 */
    @Test
    void deletingDeptReferencedByGaugeIsBlocked() {
        SysDept dept = new SysDept();
        dept.setDeptCode("AF-DEPT-DEL");
        dept.setDeptName("待删部门");
        dept.setSortNo(0);
        dept.setStatus(1);
        long deptId = depts.save(dept);
        jdbc.update("INSERT INTO msa_gauge(id,code,name,gauge_type,unit,status,dept_id,deleted) "
                + "VALUES(930060,'AF-G-DEPT','卡尺','长度','mm','在用',?,0)", deptId);
        BizException error = assertThrows(BizException.class, () -> depts.delete(deptId));
        assertTrue(error.getMessage().contains("量具"));
    }

    /** #20 分页计数保持 JSON number；雪花 ID 的 Long→String 全局策略不受影响。 */
    @Test
    void pageNumbersStayNumericInJson() {
        String body = json.writeValueAsString(new PageResult<>(12, 1, 20, List.of()));
        assertTrue(body.contains("\"total\":12"), body);
        assertTrue(body.contains("\"page\":1"), body);
        assertTrue(body.contains("\"size\":20"), body);
    }

    /** #16 MSA 编号生成走 savepoint 后仍能正常插入。 */
    @Test
    void msaPlanInsertWorksWithSavepointRetry() {
        String prefix = "MP-" + java.time.Year.now().getValue() + "-";
        Long id;
        try (var ignored = as(OWNER)) {
            id = msaPlans.addFromGauge(1L, "savepoint 特性", null, null, "tester", null);
        }
        String code = jdbc.queryForObject("SELECT code FROM msa_plan WHERE id=?", String.class, id);
        assertNotNull(code);
        assertTrue(code.startsWith(prefix), code);
    }

    /** #17 管理员重置密码要同时解除登录锁定。 */
    @Test
    void resetPasswordClearsLoginLock() {
        jdbc.update("UPDATE sys_user SET login_fail_count=5, "
                + "login_locked_until=DATEADD('MINUTE', 10, CURRENT_TIMESTAMP) WHERE id=?", 930004L);
        try (var ignored = as(OWNER)) {
            users.resetPassword(930004L, "abcdefgh");
        }
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT login_fail_count, login_locked_until FROM sys_user WHERE id=?", 930004L);
        assertEquals(0, row.get("LOGIN_FAIL_COUNT"));
        assertNull(row.get("LOGIN_LOCKED_UNTIL"));
    }

    /** #19 部门仍被平面图图元引用时不能删除。 */
    @Test
    void deletingDeptReferencedByFloorMarkerIsBlocked() {
        SysDept dept = new SysDept();
        dept.setDeptCode("AF-DEPT-MARK");
        dept.setDeptName("图元部门");
        dept.setSortNo(0);
        dept.setStatus(1);
        long deptId = depts.save(dept);
        jdbc.update("INSERT INTO biz_floor_marker"
                + "(id,plan_id,kind,name,pos_x,pos_y,width,height,dept_id,deleted) "
                + "VALUES(930061,1,'设备','测试图元',10,10,20,20,?,0)", deptId);
        BizException error = assertThrows(BizException.class, () -> depts.delete(deptId));
        assertTrue(error.getMessage().contains("平面图图元"));
    }

    /** 审计：产品结构节点不能把自己设为上级，否则节点会从树里消失且无法删除。 */
    @Test
    void productNodeCannotBeItsOwnParent() {
        long nodeId;
        try (var ignored = as(OWNER)) {
            nodeId = products.create(new ProductNodeSaveRequest(projectId, null, "系统", "AF-SELF",
                    "自环节点", null, null, null, null, 0, null, null));
        }
        try (var ignored = as(OWNER)) {
            BizException error = assertThrows(BizException.class, () -> products.update(nodeId,
                    new ProductNodeSaveRequest(projectId, nodeId, "子系统", "AF-SELF",
                            "自环节点", null, null, null, null, 0, null, null)));
            assertTrue(error.getMessage().contains("下级节点"), error.getMessage());
        }
        // 失败更新已回滚；清理节点，避免影响同库的其他测试。
        try (var ignored = as(OWNER)) {
            products.delete(nodeId);
        }
    }

    private StepSaveRequest stepRequest(String stepNo, String name) {
        return new StepSaveRequest(stepNo, name, "加工", null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, "草稿", null);
    }

    private int permissionCount(long roleId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_role_permission WHERE role_id=?", Integer.class, roleId);
    }

    private int roleCount(long userId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys_user_role WHERE user_id=?", Integer.class, userId);
    }

    private String docxText(byte[] docx) {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(docx))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if ("word/document.xml".equals(entry.getName())) {
                    return new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
        return "";
    }
}
