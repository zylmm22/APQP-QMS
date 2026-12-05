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
        "spring.datasource.url=jdbc:h2:mem:demo-cleanup", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.h2.console.enabled=false",
        "apqp.bootstrap.demo-data=false", "apqp.ai.enabled=false",
        "logging.level.com.apqp=warn"
})
class DemoDataCleanupTests {
    @Autowired DemoDataService demoData;
    @Autowired JdbcTemplate jdbc;

    @Test
    void inspectDryRunRefusesUsedAndCleansPristineDemoProject() {
        try (MockedStatic<StpUtil> stp = Mockito.mockStatic(StpUtil.class)) {
            stp.when(() -> StpUtil.hasRole("admin")).thenReturn(true);
            stp.when(StpUtil::getLoginIdAsString).thenReturn("1");

            DemoDataService.DemoInspect inspect = demoData.inspectRaw();
            assertTrue(inspect.exists());
            assertFalse(inspect.used(), inspect.reasons().toString());
            assertTrue(inspect.counts().get("交付物") > 0);

            DemoDataService.DemoCleanResult dry = demoData.clean(null, true, false);
            assertTrue(dry.dryRun());
            assertFalse(dry.deleted());
            assertEquals(1L, count("SELECT COUNT(*) FROM apqp_project WHERE code='PRJ-RJ-001'"));

            jdbc.update("UPDATE apqp_deliverable SET data_json='{\"fields\":{}}' "
                    + "WHERE project_id=1 AND code='P1-01'");
            assertTrue(demoData.inspectRaw().used());
            assertThrows(BizException.class, () -> demoData.clean("PRJ-RJ-001", false, false));
            assertEquals(1L, count("SELECT COUNT(*) FROM apqp_project WHERE code='PRJ-RJ-001'"));

            jdbc.update("UPDATE apqp_deliverable SET data_json=NULL WHERE project_id=1 AND code='P1-01'");
            DemoDataService.DemoCleanResult result = demoData.clean("PRJ-RJ-001", false, false);
            assertTrue(result.deleted());
            assertTrue(result.totalDeleted() > 0, result.toString());
            assertEquals(0L, count("SELECT COUNT(*) FROM apqp_project WHERE code='PRJ-RJ-001'"));
            assertEquals(0L, count("SELECT COUNT(*) FROM apqp_deliverable WHERE project_id=1"));
            assertEquals(0L, count("SELECT COUNT(*) FROM msa_gauge WHERE code LIKE 'G-00%'"));
            assertTrue(count("SELECT COUNT(*) FROM sys_role") > 0);
            assertTrue(count("SELECT COUNT(*) FROM ap_matrix") > 0);
            assertFalse(demoData.inspectRaw().exists());
        }
    }

    private long count(String sql) {
        Long value = jdbc.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }
}
