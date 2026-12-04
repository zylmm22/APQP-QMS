package com.apqp;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.tools.basedata.dto.BaseDataRequest;
import com.apqp.tools.basedata.service.BaseDataService;
import com.apqp.tools.fmea.dto.CharacteristicLibraryRequest;
import com.apqp.tools.fmea.service.FmeaService;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:base-data;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.h2.console.enabled=false", "apqp.bootstrap.demo-data=false",
        "apqp.ai.enabled=false", "logging.level.com.apqp=warn"
})
class BaseDataTests {

    @Autowired BaseDataService service;
    @Autowired FmeaService fmeaService;
    @Autowired JdbcTemplate jdbc;

    @Test
    void baseDataCrudProtectsSystemDictionaryAndUsesLogicalDelete() {
        assertEquals(5, service.options("要素分类").size());
        Long productId = service.save(null, new BaseDataRequest(
                "PRODUCT", null, null, "测试产品", "产品描述", "车规", null,
                "客户A,平台B", null, 10, 1), "tester");
        assertNotNull(productId);
        assertEquals("tester", jdbc.queryForObject(
                "SELECT created_by FROM fmea_base_data_item WHERE id=?", String.class, productId));
        assertEquals("PT-", jdbc.queryForObject(
                "SELECT LEFT(code, 3) FROM fmea_base_data_item WHERE id=?", String.class, productId));
        service.save(productId, new BaseDataRequest(
                "PRODUCT", null, null, "测试产品（更新）", "产品描述", "车规", null,
                "客户A,平台B", null, 10, 1), "tester");
        assertEquals("PT-", jdbc.queryForObject(
                "SELECT LEFT(code, 3) FROM fmea_base_data_item WHERE id=?", String.class, productId));

        Long categoryId = service.save(null, new BaseDataRequest(
                "DICT_CATEGORY", null, null, "测试字典", "测试分类", null, null,
                null, null, 1, 1), "tester");
        Long itemId = service.save(null, new BaseDataRequest(
                "DICT_ITEM", categoryId, null, "测试字典项", "说明", null, null,
                null, null, 1, 1), "tester");
        assertThrows(BizException.class, () -> service.delete(categoryId));
        service.delete(itemId);
        service.delete(categoryId);
        assertEquals(1, jdbc.queryForObject(
                "SELECT deleted FROM fmea_base_data_item WHERE id=?", Integer.class, categoryId));

        assertThrows(BizException.class, () -> service.delete(40002L));
    }

    @Test
    void characteristicLibraryCanBeUpdatedAndLogicallyDeleted() {
        try (MockedStatic<StpUtil> stp = Mockito.mockStatic(StpUtil.class)) {
            stp.when(StpUtil::isLogin).thenReturn(true);
            stp.when(StpUtil::getLoginIdAsString).thenReturn("1");
            // 公司级特性库条目属于基础数据，改删需要 dict.edit
            stp.when(() -> StpUtil.hasPermission("dict.edit")).thenReturn(true);
            Long id = fmeaService.createCharacteristicLibrary(null, new CharacteristicLibraryRequest(
                    "PRODUCT", "TEST-P-001", "测试产品特性", "产品特性", "10±0.1", "CC"));
            assertEquals("1", jdbc.queryForObject(
                    "SELECT created_by FROM fmea_characteristic_library WHERE id=?", String.class, id));
            fmeaService.updateCharacteristicLibrary(id, new CharacteristicLibraryRequest(
                    "PRODUCT", "TEST-P-001", "更新产品特性", "特殊特性", "12±0.2", "SC"));
            fmeaService.deleteCharacteristicLibrary(id);
            assertEquals(1, jdbc.queryForObject(
                    "SELECT deleted FROM fmea_characteristic_library WHERE id=?", Integer.class, id));
        }
    }
}
