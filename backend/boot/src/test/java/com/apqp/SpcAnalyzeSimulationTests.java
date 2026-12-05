package com.apqp;

import com.apqp.common.exception.BizException;
import com.apqp.tools.spc.service.SpcAnalyzeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:spc-analyze-sim", "apqp.bootstrap.demo-data=false",
        "apqp.ai.enabled=false", "logging.level.com.apqp=warn"
})
class SpcAnalyzeSimulationTests {
    @Autowired SpcAnalyzeService analyze;
    @Autowired JdbcTemplate jdbc;

    @Test
    void variableSimulationIsNotPersisted() {
        int measurements = count("spc_measurement");
        int subgroups = count("spc_subgroup");

        SpcAnalyzeService.Result result = analyze.simulate(new SpcAnalyzeService.SimulateRequest(
                "XBAR-R", new BigDecimal("9"), new BigDecimal("11"), new BigDecimal("1.33"),
                new BigDecimal("0.01"), 30, 5, 0, 42L, "IID", "UP", null, null, null));

        assertEquals("SIMULATED", result.source());
        assertFalse(result.attribute());
        assertEquals(30, result.rowCount());
        assertNotNull(result.variable());
        assertEquals("XBAR-R", result.variable().chartType().toUpperCase());
        assertEquals(measurements, count("spc_measurement"));
        assertEquals(subgroups, count("spc_subgroup"));
    }

    @Test
    void attributeSimulationProducesValidSamples() {
        SpcAnalyzeService.Result result = analyze.simulate(new SpcAnalyzeService.SimulateRequest(
                "P", null, null, null, null, 20, null, 0, 7L, null, null, null,
                200, new BigDecimal("0.01")));

        assertEquals("SIMULATED", result.source());
        assertTrue(result.attribute());
        assertEquals(20, result.rowCount());
        assertNotNull(result.attributeResult());
        assertEquals(20, result.attributeResult().subgroupCount());
        assertEquals(0, count("spc_measurement"));
        assertEquals(0, count("spc_subgroup"));
    }

    @Test
    void invalidSpecificationIsRejected() {
        assertThrows(BizException.class, () -> analyze.simulate(new SpcAnalyzeService.SimulateRequest(
                "XBAR-R", new BigDecimal("11"), new BigDecimal("9"), new BigDecimal("1.33"),
                new BigDecimal("0.01"), 25, 5, 0, 1L, "IID", "UP", null, null, null)));
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }
}
