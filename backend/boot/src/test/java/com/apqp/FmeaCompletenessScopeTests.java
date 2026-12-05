package com.apqp;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.tools.fmea.dto.FmeaCompleteness;
import com.apqp.tools.fmea.service.FmeaService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.anyString;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:fmea-completeness-scope;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.h2.console.enabled=false", "apqp.bootstrap.demo-data=false",
        "apqp.ai.enabled=false", "logging.level.com.apqp=warn"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Transactional
class FmeaCompletenessScopeTests {

    @Autowired FmeaService fmea;
    @Autowired JdbcTemplate jdbc;

    private long adminId;

    @BeforeAll
    void setUpAdmin() {
        adminId = jdbc.queryForObject("SELECT id FROM sys_user WHERE username='admin'", Long.class);
    }

    @BeforeEach
    void setUpTwoPfdScopes() {
        jdbc.update("DELETE FROM fmea_action WHERE row_id IN (9711, 9712)");
        jdbc.update("DELETE FROM fmea_row WHERE fmea_id=1");
        jdbc.update("DELETE FROM fmea_structure WHERE fmea_id=1");
        jdbc.update("""
                UPDATE fmea_header
                SET title='超低阻精密片式固定电阻器', plan_team='跨职能小组', plan_scope='当前流程图范围',
                    plan_schedule='2026-12', plan_tools='AP 矩阵', plan_task='完成 PFMEA',
                    summary='结果总结', status='草稿'
                WHERE id=1
                """);
        jdbc.update("""
                INSERT INTO biz_process_flow
                    (id, project_id, code, name, pfd_mode, version, status, created_at, updated_at, deleted)
                VALUES
                    (9100, 1, 'PFD-TEST-B', '040 分粒过程图', 'PROCESS', 'V1.0',
                     '草稿', now(), now(), 0)
                """);
        jdbc.update("""
                INSERT INTO fmea_structure
                    (id, fmea_id, parent_id, node_type, name, function_desc, requirement,
                     step_id, source_pfd_id, source_pfd_node_id, seq, created_at, updated_at, deleted)
                VALUES
                    (9701, 1, NULL, '过程项', '超低阻精密片式固定电阻器', NULL, NULL,
                     NULL, NULL, NULL, 1, now(), now(), 0),
                    (9702, 1, 9701, '过程步骤', '040 电阻膜形成检验', '检验电阻膜层', '膜层完整',
                     201, 2, 201, 2, now(), now(), 0),
                    (9703, 1, 9701, '过程步骤', '040 分粒', NULL, NULL,
                     204, 9100, 204, 3, now(), now(), 0),
                    (9704, 1, 9702, '工作要素', '检验员', NULL, NULL,
                     NULL, NULL, NULL, 1, now(), now(), 0)
                """);
        jdbc.update("""
                INSERT INTO fmea_row
                    (id, fmea_id, structure_id, seq, fe_desc, fm_desc, fc_desc, pc_desc, dc_desc,
                     severity, occurrence, detection, ap, decision, created_at, updated_at, deleted)
                VALUES
                    (9711, 1, 9704, 1, '漏检', '膜层缺陷', '照明不足', '首件确认', '在线检验',
                     2, 2, 2, 'L', NULL, now(), now(), 0),
                    (9712, 1, 9703, 2, '崩边', '分粒开裂', '刀压过大', '刀压监控', '外观检验',
                     2, 2, 2, 'L', NULL, now(), now(), 0)
                """);
    }

    private MockedStatic<StpUtil> asAdmin() {
        MockedStatic<StpUtil> stp = Mockito.mockStatic(StpUtil.class);
        stp.when(StpUtil::isLogin).thenReturn(true);
        stp.when(StpUtil::getLoginIdAsLong).thenReturn(adminId);
        stp.when(StpUtil::getLoginIdAsString).thenReturn(Long.toString(adminId));
        stp.when(() -> StpUtil.hasRole(anyString())).thenReturn(true);
        stp.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
        return stp;
    }

    @Test
    void currentPfdOnlyCountsItsOwnStepsAndLowRiskNeedsNoOptimization() {
        try (var ignored = asAdmin()) {
            FmeaCompleteness result = fmea.completeness(1L, "PFMEA", 2L);

            FmeaCompleteness.Step function = step(result, 3);
            FmeaCompleteness.Step failure = step(result, 4);
            FmeaCompleteness.Step optimize = step(result, 6);

            assertEquals(1, function.total());
            assertEquals(1, failure.total());
            assertEquals(1, failure.completed());
            assertEquals(0, optimize.total());
            assertTrue(optimize.complete());
            assertTrue(result.publishable());
            assertTrue(result.warnings().stream().anyMatch(message -> message.contains("仅作为结构容器")));
            assertFalse(result.blocking().stream().anyMatch(message -> message.contains("040 分粒")));
            assertDoesNotThrow(() -> fmea.publish(1L, "PFMEA", 2L, "test-admin"));
        }
    }

    @Test
    void highRiskRowRequiresOptimizationFields() {
        jdbc.update("""
                UPDATE fmea_row
                SET severity=9, occurrence=4, detection=3, ap='H', decision='降低'
                WHERE id=9711
                """);
        try (var ignored = asAdmin()) {
            FmeaCompleteness result = fmea.completeness(1L, "PFMEA", 2L);
            FmeaCompleteness.Step optimize = step(result, 6);

            assertEquals(1, optimize.total());
            assertEquals(0, optimize.completed());
            assertFalse(optimize.complete());
            assertTrue(result.blocking().stream().anyMatch(message -> message.startsWith("第 6 步优化未完成")));
        }
    }

    @Test
    void lowRiskMarkedForOptimizationStillRequiresOptimizationFields() {
        jdbc.update("UPDATE fmea_row SET decision='降低' WHERE id=9711");
        try (var ignored = asAdmin()) {
            FmeaCompleteness result = fmea.completeness(1L, "PFMEA", 2L);
            FmeaCompleteness.Step optimize = step(result, 6);

            assertEquals(1, optimize.total());
            assertEquals(0, optimize.completed());
            assertFalse(optimize.complete());
        }
    }

    private FmeaCompleteness.Step step(FmeaCompleteness result, int number) {
        return result.steps().stream().filter(item -> item.number() == number).findFirst().orElseThrow();
    }
}
