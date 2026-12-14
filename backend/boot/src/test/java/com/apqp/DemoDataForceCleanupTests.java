package com.apqp;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.tools.project.service.DemoDataService;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:demo-force-cleanup", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.h2.console.enabled=false",
        "apqp.bootstrap.demo-data=false", "apqp.ai.enabled=false",
        "logging.level.com.apqp=warn"
})
class DemoDataForceCleanupTests {
    @Autowired DemoDataService demoData;
    @Autowired JdbcTemplate jdbc;

    @Test
    void forceCleanupRequiresAdminAndExactCode() {
        try (MockedStatic<StpUtil> stp = Mockito.mockStatic(StpUtil.class)) {
            stp.when(() -> StpUtil.hasRole("admin")).thenReturn(false);
            assertThrows(BizException.class, () -> demoData.clean("PRJ-RJ-001", false, true));
        }

        jdbc.update("UPDATE apqp_deliverable SET data_json='{\"fields\":{}}' "
                + "WHERE project_id=1 AND code='P1-01'");
        // 关联表没有 project_id；用户建立过关联也算“已使用”，只有强制清理才会删除。
        jdbc.update("INSERT INTO fmea_row_link"
                + "(id,fmea_id,link_type,source_structure_id,source_row_id,source_fm_desc,"
                + "target_kind,target_structure_id,target_row_id,target_desc,seq,deleted) "
                + "VALUES(990003,1,'FAILURE',1002,3001,'测试失效','ELEMENT',1003,3002,"
                + "'测试后果',0,0)");
        jdbc.update("INSERT INTO fmea_relation_link"
                + "(id,fmea_id,link_kind,source_type,source_id,target_type,target_id,"
                + "direction,seq,deleted) VALUES(990004,1,'FUNCTION','STRUCTURE',1001,"
                + "'STRUCTURE',1002,'DOWN',0,0)");
        assertTrue(demoData.inspectRaw().used());

        try (MockedStatic<StpUtil> stp = Mockito.mockStatic(StpUtil.class)) {
            stp.when(() -> StpUtil.hasRole("admin")).thenReturn(true);
            stp.when(StpUtil::getLoginIdAsString).thenReturn("1");

            assertThrows(BizException.class, () -> demoData.clean("WRONG", false, true));
            assertThrows(BizException.class, () -> demoData.clean("PRJ-RJ-001", false, false));
            assertEquals(1L, count("SELECT COUNT(*) FROM apqp_project WHERE code='PRJ-RJ-001'"));

            DemoDataService.DemoCleanResult result = demoData.clean("PRJ-RJ-001", false, true);
            assertTrue(result.deleted());
            assertTrue(result.totalDeleted() > 0);
            assertEquals(0L, count("SELECT COUNT(*) FROM apqp_project WHERE code='PRJ-RJ-001'"));
            assertEquals(0L, count("SELECT COUNT(*) FROM fmea_row_link WHERE id=990003"));
            assertEquals(0L, count("SELECT COUNT(*) FROM fmea_relation_link WHERE id=990004"));
            assertTrue(count("SELECT COUNT(*) FROM sys_role") > 0);
            assertFalse(demoData.inspectRaw().exists());
        }
    }

    private long count(String sql) {
        Long value = jdbc.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }
}
