package com.apqp;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.tools.project.service.ApqpProjectService;
import com.apqp.tools.project.service.ProjectForceDeleteService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:project-force-delete;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.h2.console.enabled=false", "apqp.bootstrap.demo-data=false",
        "apqp.ai.enabled=false", "logging.level.com.apqp=warn"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProjectForceDeleteTests {

    @Autowired ProjectForceDeleteService forceDelete;
    @Autowired ApqpProjectService projects;
    @Autowired JdbcTemplate jdbc;

    private long adminId;

    @BeforeAll
    void setUp() {
        adminId = jdbc.queryForObject("SELECT id FROM sys_user WHERE username='admin'", Long.class);
    }

    private MockedStatic<StpUtil> as(boolean admin) {
        MockedStatic<StpUtil> stp = Mockito.mockStatic(StpUtil.class);
        stp.when(StpUtil::isLogin).thenReturn(true);
        stp.when(StpUtil::getLoginIdAsLong).thenReturn(adminId);
        stp.when(StpUtil::getLoginIdAsString).thenReturn(Long.toString(adminId));
        stp.when(() -> StpUtil.hasRole(anyString())).thenReturn(admin);
        SaSession session = new SaSession("test-admin");
        session.set("username", "admin");
        stp.when(StpUtil::getSession).thenReturn(session);
        return stp;
    }

    private BizException denied(int code, org.junit.jupiter.api.function.Executable action) {
        BizException exception = assertThrows(BizException.class, action);
        assertEquals(code, exception.getCode(), exception.getMessage());
        return exception;
    }

    @Test
    void previewThenForceDeleteRequiresExactCodeAndLeavesAudit() {
        try (var ignored = as(true)) {
            denied(409, () -> projects.delete(1L));

            ProjectForceDeleteService.Preview preview = forceDelete.preview(1L);
            assertEquals("PRJ-RJ-001", preview.code());
            assertTrue(preview.total() > 0);
            assertTrue(preview.counts().get("交付物") > 0);

            denied(400, () -> forceDelete.forceDelete(1L, "WRONG", null));
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM apqp_project WHERE id=1", Integer.class));

            // 关联表按 fmea_id 挂载，没有 project_id；强删必须一并清掉。
            jdbc.update("INSERT INTO fmea_row_link"
                    + "(id,fmea_id,link_type,source_structure_id,source_row_id,source_fm_desc,"
                    + "target_kind,target_structure_id,target_row_id,target_desc,seq,deleted) "
                    + "VALUES(990001,1,'FAILURE',1002,3001,'测试失效','ELEMENT',1003,3002,"
                    + "'测试后果',0,0)");
            jdbc.update("INSERT INTO fmea_relation_link"
                    + "(id,fmea_id,link_kind,source_type,source_id,target_type,target_id,"
                    + "direction,seq,deleted) VALUES(990002,1,'FUNCTION','STRUCTURE',1001,"
                    + "'STRUCTURE',1002,'DOWN',0,0)");

            ProjectForceDeleteService.Result result =
                    forceDelete.forceDelete(1L, "PRJ-RJ-001", "自动化测试");
            assertTrue(result.totalDeleted() > 0);
            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM apqp_project WHERE id=1", Integer.class));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM apqp_deliverable WHERE project_id=1", Integer.class));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM fmea_row WHERE fmea_id IN "
                            + "(SELECT id FROM fmea_header WHERE project_id=1)", Integer.class));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM fmea_row_link WHERE id=990001", Integer.class));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM fmea_relation_link WHERE id=990002", Integer.class));
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM project_force_delete_audit WHERE project_id=1", Integer.class));
            assertTrue(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sys_role", Integer.class) > 0);
            denied(404, () -> forceDelete.preview(1L));
        }
    }

    @Test
    void nonAdministratorCannotPreviewOrForceDelete() {
        try (var ignored = as(false)) {
            denied(403, () -> forceDelete.preview(1L));
            denied(403, () -> forceDelete.forceDelete(1L, "PRJ-RJ-001", null));
        }
    }
}
