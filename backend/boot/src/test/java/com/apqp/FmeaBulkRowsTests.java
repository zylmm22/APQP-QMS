package com.apqp;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.tools.fmea.dto.AnalysisNodeSaveRequest;
import com.apqp.tools.fmea.dto.CharacteristicLibraryRequest;
import com.apqp.tools.fmea.dto.CharacteristicSaveRequest;
import com.apqp.tools.fmea.dto.FmeaRowBulkRequest;
import com.apqp.tools.fmea.dto.FmeaRowSaveRequest;
import com.apqp.tools.fmea.service.FmeaService;
import org.junit.jupiter.api.BeforeAll;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:fmea-bulk-rows;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.h2.console.enabled=false", "apqp.bootstrap.demo-data=false",
        "apqp.ai.enabled=false", "logging.level.com.apqp=warn"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FmeaBulkRowsTests {

    @Autowired FmeaService fmea;
    @Autowired JdbcTemplate jdbc;

    private long headerId;
    private long structureId;
    private long adminId;

    @BeforeAll
    void setUp() {
        headerId = jdbc.queryForObject(
                "SELECT id FROM fmea_header WHERE project_id=1 AND fmea_type='PFMEA'", Long.class);
        structureId = jdbc.queryForObject(
                "SELECT id FROM fmea_structure WHERE fmea_id=? ORDER BY seq, id LIMIT 1",
                Long.class, headerId);
        adminId = jdbc.queryForObject("SELECT id FROM sys_user WHERE username='admin'", Long.class);
    }

    private MockedStatic<StpUtil> asAdmin() {
        MockedStatic<StpUtil> stp = Mockito.mockStatic(StpUtil.class);
        stp.when(StpUtil::isLogin).thenReturn(true);
        stp.when(StpUtil::getLoginIdAsLong).thenReturn(adminId);
        stp.when(StpUtil::getLoginIdAsString).thenReturn(Long.toString(adminId));
        stp.when(() -> StpUtil.hasRole(anyString())).thenReturn(true);
        return stp;
    }

    @Test
    void savesAiCandidatesWithServerApAndRejectsInvalidStructureOrPublishedFmea() {
        FmeaRowSaveRequest row = new FmeaRowSaveRequest(
                structureId, "接触不良", "压接不足", "压接高度偏低",
                "点检压接机", "首件确认", 8, 6, 5,
                null, null, null, null,
                null, null, null, null, null, null,
                null, null, null, "自动化测试");
        FmeaRowBulkRequest request = new FmeaRowBulkRequest(List.of(row));

        try (var ignored = asAdmin()) {
            Map<String, Object> result = fmea.createRowsBulk(1L, "PFMEA", request);
            assertEquals(1, result.get("created"));
            Map<String, Object> saved = jdbc.queryForMap(
                    "SELECT source, ap FROM fmea_row WHERE fmea_id=? ORDER BY id DESC LIMIT 1", headerId);
            assertEquals("AI_ASSISTED", saved.get("source"));
            assertNotNull(saved.get("ap"));
            assertTrue(((String) saved.get("ap")).matches("[HML]"));

            FmeaRowSaveRequest foreign = new FmeaRowSaveRequest(
                    999999L, "FE", "FM", "FC", null, null, 5, 5, 5,
                    null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null);
            assertThrows(BizException.class, () -> fmea.createRowsBulk(1L, "PFMEA",
                    new FmeaRowBulkRequest(List.of(foreign))));

            jdbc.update("UPDATE fmea_header SET status='已发布' WHERE id=?", headerId);
            try {
                BizException published = assertThrows(BizException.class,
                        () -> fmea.createRowsBulk(1L, "PFMEA", request));
                assertEquals(409, published.getCode());
            } finally {
                jdbc.update("UPDATE fmea_header SET status='草稿' WHERE id=?", headerId);
            }
        }
    }

    @Test
    void independentAnalysisNodesAndCharacteristicsKeepTheirOwnFields() {
        try (var ignored = asAdmin()) {
            Long failureModeId = fmea.createAnalysisNode(new AnalysisNodeSaveRequest(
                    structureId, null, "failureMode", "压接不足",
                    null, null, null, null, null,
                    null, null, null, null, null, null,
                    null, null, null, null, null));
            Long preventionId = fmea.createAnalysisNode(new AnalysisNodeSaveRequest(
                    structureId, failureModeId, "preventionControl", "压接机点检",
                    null, 5, null, null, null,
                    null, null, null, null, null, null,
                    null, null, null, null, null));

            fmea.updateAnalysisNode(failureModeId, new AnalysisNodeSaveRequest(
                    structureId, null, "failureMode", "压接高度不足",
                    null, null, null, null, null,
                    null, null, null, null, null, null,
                    null, null, null, null, null));
            Map<String, Object> updated = jdbc.queryForMap(
                    "SELECT fm_desc, ap FROM fmea_row WHERE id=?", failureModeId);
            assertEquals("压接高度不足", updated.get("fm_desc"));
            assertNull(updated.get("ap"));
            Map<String, Object> independent = jdbc.queryForMap(
                    "SELECT fm_desc, pc_desc, occurrence, ap FROM fmea_row WHERE id=?",
                    preventionId);
            // PFMEA 同一失效模式分组按文本聚合，改 FM 时同组行一起改名，引用才不会断。
            assertEquals("压接高度不足", independent.get("fm_desc"));
            assertEquals("压接机点检", independent.get("pc_desc"));
            assertEquals(5, ((Number) independent.get("occurrence")).intValue());
            assertNull(independent.get("ap"));

            Long libraryId = fmea.createCharacteristicLibrary(1L, new CharacteristicLibraryRequest(
                    "PROCESS", "KCC-TEST", "压接高度", "过程特性", "1.8±0.1 mm", "KCC"));
            fmea.addCharacteristics(structureId, List.of(new CharacteristicSaveRequest(
                    libraryId, "KCC-TEST", "压接高度", "过程特性", "1.8±0.1 mm", "KCC")));
            Map<String, Object> characteristic = jdbc.queryForMap(
                    "SELECT description, technical_requirement FROM fmea_characteristic "
                            + "WHERE structure_id=? AND deleted=0 ORDER BY id DESC LIMIT 1",
                    structureId);
            assertEquals("压接高度", characteristic.get("description"));
            assertEquals("1.8±0.1 mm", characteristic.get("technical_requirement"));

            assertThrows(BizException.class, () -> fmea.deleteStructure(structureId));
        }
    }
}
