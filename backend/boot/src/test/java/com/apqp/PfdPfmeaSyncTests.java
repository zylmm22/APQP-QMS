package com.apqp;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.tools.fmea.service.FmeaService;
import com.apqp.tools.pfd.dto.FlowSaveRequest;
import com.apqp.tools.pfd.service.PfdService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:pfd-pfmea-sync;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.h2.console.enabled=false", "apqp.bootstrap.demo-data=false",
        "apqp.ai.enabled=false", "logging.level.com.apqp=warn"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PfdPfmeaSyncTests {

    @Autowired PfdService pfd;
    @Autowired FmeaService fmea;
    @Autowired JdbcTemplate jdbc;

    private long adminId;

    @BeforeAll
    void setUp() {
        adminId = jdbc.queryForObject("SELECT id FROM sys_user WHERE username='admin'", Long.class);
    }

    @BeforeEach
    void resetTestData() {
        jdbc.update("DELETE FROM fmea_action WHERE row_id IN (9901, 9902)");
        jdbc.update("DELETE FROM fmea_row WHERE id=9902");
        jdbc.update("DELETE FROM fmea_action WHERE row_id=9901");
        jdbc.update("DELETE FROM fmea_row WHERE id=9901");
        jdbc.update("DELETE FROM fmea_characteristic WHERE fmea_id=1");
        jdbc.update("DELETE FROM fmea_structure WHERE fmea_id=1 AND step_id IS NOT NULL");
        jdbc.update("UPDATE fmea_structure SET name='过程流程图' WHERE id=1001");
        jdbc.update("DELETE FROM biz_step_link WHERE flow_id>2");
        jdbc.update("DELETE FROM biz_process_step WHERE flow_id>2");
        jdbc.update("DELETE FROM biz_process_flow WHERE id>2");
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
    void createsProductPrefixedFlowsWithStrictlyIncreasingVersions() {
        try (var ignored = asAdmin()) {
            Long first = pfd.createFlow(new FlowSaveRequest(
                    1L, null, "过程流程图", "PROCESS", "first"));
            Long second = pfd.createFlow(new FlowSaveRequest(
                    1L, null, "过程流程图", "PROCESS", "second"));

            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT name, version FROM biz_process_flow WHERE id IN (?, ?) ORDER BY id",
                    first, second);
            assertEquals("金属膜电阻器过程流程图", rows.get(0).get("NAME"));
            assertEquals("金属膜电阻器过程流程图", rows.get(1).get("NAME"));
            assertEquals("V1.1", rows.get(0).get("VERSION"));
            assertEquals("V1.2", rows.get(1).get("VERSION"));
        }
    }

    @Test
    void resetOnlyDeletesSelectedPfdAndPreservesOtherFlowAnalysis() {
        try (var ignored = asAdmin()) {
            fmea.previewStructureFromPfd(1L, "PFMEA", 2L);
            Map<String, Object> first = fmea.structureFromPfd(1L, "PFMEA", 2L, "SYNC");
            assertEquals(8, first.get("inserted"));
            assertEquals("金属膜电阻器", jdbc.queryForObject(
                    "SELECT name FROM fmea_structure WHERE id=1001", String.class));

            Long step010 = jdbc.queryForObject(
                    "SELECT id FROM fmea_structure WHERE fmea_id=1 AND step_id=201 AND deleted=0",
                    Long.class);
            assertEquals(201L, jdbc.queryForObject(
                    "SELECT source_pfd_node_id FROM fmea_structure WHERE id=?", Long.class, step010));
            jdbc.update("UPDATE fmea_structure SET function_desc='人工分析保留' WHERE id=?", step010);
            jdbc.update("""
                    INSERT INTO fmea_characteristic
                        (id, fmea_id, structure_id, description, category, seq, created_at, updated_at, deleted)
                    VALUES (9911, 1, ?, '其他流程图特性', '过程特性', 1, now(), now(), 0)
                    """, step010);
            jdbc.update("""
                    INSERT INTO fmea_row (id, fmea_id, structure_id, seq, fe_desc, fm_desc, fc_desc,
                                          severity, occurrence, detection, ap, created_at, updated_at, deleted)
                    VALUES (9901, 1, ?, 99, '影响', '模式', '原因', 7, 4, 3, 'L', now(), now(), 0)
                    """, step010);

            Long newFlowId = pfd.createFlow(new FlowSaveRequest(
                    1L, null, "过程流程图", "PROCESS", "同步测试"));
            jdbc.update("""
                    INSERT INTO biz_process_step
                        (id, flow_id, step_no, name, step_type, seq, pos_x, pos_y, status, created_at, updated_at, deleted)
                    VALUES
                        (8010, ?, '010', '领料', '暂存', 4, 10, 10, '草稿', now(), now(), 0),
                        (8020, ?, '020', '成膜', '加工', 1, 20, 10, '草稿', now(), now(), 0),
                        (8070, ?, '070', '包装', '加工', 2, 30, 10, '草稿', now(), now(), 0),
                        (8080, ?, '080', '入库', '暂存', 3, 40, 10, '草稿', now(), now(), 0)
                    """, newFlowId, newFlowId, newFlowId, newFlowId);
            jdbc.update("""
                    INSERT INTO biz_step_link
                        (id, flow_id, source_step_id, target_step_id, label, created_at, updated_at, deleted)
                    VALUES
                        (8801, ?, 8010, 8020, '', now(), now(), 0),
                        (8802, ?, 8020, 8070, '', now(), now(), 0),
                        (8803, ?, 8070, 8080, '', now(), now(), 0)
                    """, newFlowId, newFlowId, newFlowId);

            Map<String, Object> preview = fmea.previewStructureFromPfd(1L, "PFMEA", newFlowId);
            assertEquals(0, ((Number) preview.get("existingPfdSteps")).intValue());
            assertEquals(0, ((Number) preview.get("matched")).intValue());
            assertEquals(4, ((Number) preview.get("added")).intValue());
            assertEquals(0, ((Number) preview.get("obsolete")).intValue());

            Map<String, Object> synced = fmea.structureFromPfd(1L, "PFMEA", newFlowId, "SYNC");
            List<String> names = jdbc.queryForList("""
                    SELECT name FROM fmea_structure
                    WHERE fmea_id=1 AND source_pfd_id=? AND deleted=0
                    ORDER BY seq, id
                    """, String.class, newFlowId);
            assertEquals(List.of("010 领料", "020 成膜", "070 包装", "080 入库"), names);
            assertEquals(0, ((Number) synced.get("updated")).intValue());
            assertEquals(4, ((Number) synced.get("inserted")).intValue());
            assertEquals(0, ((Number) synced.get("removed")).intValue());
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM fmea_row WHERE id=9901 AND deleted=0", Integer.class));
            assertEquals("人工分析保留", jdbc.queryForObject(
                    "SELECT function_desc FROM fmea_structure WHERE id=? AND deleted=0",
                    String.class, step010));

            Long selectedFlowStep = jdbc.queryForObject(
                    "SELECT id FROM fmea_structure WHERE fmea_id=1 AND source_pfd_id=? "
                            + "AND source_pfd_node_id=8010 AND deleted=0",
                    Long.class, newFlowId);
            jdbc.update("""
                    INSERT INTO fmea_row (id, fmea_id, structure_id, seq, fe_desc, fm_desc, fc_desc,
                                          severity, occurrence, detection, ap, created_at, updated_at, deleted)
                    VALUES (9902, 1, ?, 100, '当前流程图影响', '当前流程图模式', '当前流程图原因',
                            7, 4, 3, 'L', now(), now(), 0)
                    """, selectedFlowStep);
            jdbc.update("""
                    INSERT INTO fmea_characteristic
                        (id, fmea_id, structure_id, description, category, seq, created_at, updated_at, deleted)
                    VALUES (9912, 1, ?, '当前流程图特性', '过程特性', 1, now(), now(), 0)
                    """, selectedFlowStep);
            Map<String, Object> resetPreview = fmea.previewStructureFromPfd(1L, "PFMEA", newFlowId);
            assertEquals(1, ((Number) resetPreview.get("authoredAnalysisCount")).intValue());

            fmea.structureFromPfd(1L, "PFMEA", newFlowId, "RESET");
            assertEquals(4, jdbc.queryForObject("""
                    SELECT COUNT(*) FROM fmea_structure
                    WHERE fmea_id=1 AND source_pfd_id=? AND deleted=0
                    """, Integer.class, newFlowId));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM fmea_row WHERE id=9902 AND deleted=0", Integer.class));
            assertEquals(1, jdbc.queryForObject(
                    "SELECT deleted FROM fmea_row WHERE id=9902", Integer.class));
            assertEquals(1, jdbc.queryForObject(
                    "SELECT deleted FROM fmea_characteristic WHERE id=9912", Integer.class));
            assertEquals(1, jdbc.queryForObject(
                    "SELECT deleted FROM fmea_structure WHERE id=?", Integer.class, selectedFlowStep));
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM fmea_row WHERE id=9901 AND deleted=0", Integer.class));
            assertEquals(8, jdbc.queryForObject("""
                    SELECT COUNT(*) FROM fmea_structure
                    WHERE fmea_id=1 AND source_pfd_id=2 AND deleted=0
                    """, Integer.class));
            assertEquals(0, jdbc.queryForObject("""
                    SELECT COUNT(*) FROM fmea_structure
                    WHERE fmea_id=1 AND source_pfd_id=? AND source_pfd_node_id IS NULL AND deleted=0
                    """, Integer.class, newFlowId));
            assertEquals("人工分析保留", jdbc.queryForObject(
                    "SELECT function_desc FROM fmea_structure WHERE id=? AND deleted=0",
                    String.class, step010));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT deleted FROM fmea_characteristic WHERE id=9911", Integer.class));
        }
    }
}
