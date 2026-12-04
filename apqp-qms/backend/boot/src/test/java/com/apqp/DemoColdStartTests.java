package com.apqp;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:demo-cold-start", "spring.profiles.active=dev",
        "apqp.bootstrap.demo-data=true", "apqp.ai.enabled=false", "logging.level.com.apqp=warn"
})
class DemoColdStartTests {
    @Autowired JdbcTemplate jdbc;

    @Test
    void freshDatabaseHasNoDemoSpcDataButKeepsMsaDemo() {
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM spc_measurement WHERE project_id=1 AND code LIKE 'MON-%'
                """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM spc_subgroup s JOIN spc_measurement m ON m.id=s.measurement_id
                WHERE m.project_id=1
                """, Integer.class));
        assertEquals(2, jdbc.queryForObject("""
                SELECT COUNT(*) FROM msa_study WHERE project_id=1 AND code IN ('MSA-0001','MSA-0002')
                """, Integer.class));
    }
}
