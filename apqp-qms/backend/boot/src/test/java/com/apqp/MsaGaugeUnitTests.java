package com.apqp;

import com.apqp.common.exception.BizException;
import com.apqp.tools.msa.entity.MsaGauge;
import com.apqp.tools.msa.service.MsaGaugeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:msa-gauge-unit", "apqp.bootstrap.demo-data=false",
        "apqp.ai.enabled=false", "logging.level.com.apqp=warn"
})
class MsaGaugeUnitTests {
    @Autowired MsaGaugeService gauges;
    @Autowired JdbcTemplate jdbc;

    @Test
    void savesAndListsUnitWithRange() {
        MsaGauge gauge = gauge("电学", "Ω", "1", "10000");
        Long id = gauges.save(gauge);

        assertEquals("Ω", jdbc.queryForObject(
                "SELECT unit FROM msa_gauge WHERE id=?", String.class, id));
        assertTrue(gauges.list(gauge.getCode(), "在用").stream()
                .anyMatch(item -> id.equals(item.getId()) && "Ω".equals(item.getUnit())));
    }

    @Test
    void rejectsMissingUnit() {
        MsaGauge gauge = gauge("质量", "  ", "0", "220");
        assertThrows(BizException.class, () -> gauges.save(gauge));
    }

    @Test
    void rejectsInvertedRange() {
        MsaGauge gauge = gauge("长度", "mm", "150", "0");
        assertThrows(BizException.class, () -> gauges.save(gauge));
    }

    private MsaGauge gauge(String type, String unit, String min, String max) {
        MsaGauge gauge = new MsaGauge();
        gauge.setCode("UT-" + System.nanoTime());
        gauge.setName("Unit test gauge");
        gauge.setGaugeType(type);
        gauge.setUnit(unit);
        gauge.setRangeMin(new BigDecimal(min));
        gauge.setRangeMax(new BigDecimal(max));
        gauge.setStatus("在用");
        return gauge;
    }
}
