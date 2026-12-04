package com.apqp;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.tools.pfd.entity.BizProcessFlow;
import com.apqp.tools.pfd.service.PfdService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;

/**
 * 「清除底图」必须真正落库为 NULL。
 *
 * <p>单元测试用 mock 只能看到 wrapper，看不到 MyBatis-Plus 的 SQL 策略；
 * 这里走真实 H2 + MyBatis，确认 {@code clearImage} 之后列值就是 null，
 * 刷新页面（重新 GET /image）不可能再拿到旧截图。</p>
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:pfd-image-clear;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.h2.console.enabled=false", "apqp.bootstrap.demo-data=false",
        "apqp.ai.enabled=false", "logging.level.com.apqp=warn"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PfdImageClearIntegrationTests {

    /** V4__seed_phase2.sql：project 1 的 PROCESS 流程图，初始为草稿 */
    private static final long FLOW_ID = 2L;

    @Autowired PfdService pfd;
    @Autowired JdbcTemplate jdbc;

    private long adminId;

    @BeforeAll
    void setUp() {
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

    private void seedImage(String status) {
        jdbc.update("UPDATE biz_process_flow SET status=?, image_data=?, image_width=?, image_height=? WHERE id=?",
                status, "data:" + "image/png;base64,AAAA", 1200, 800, FLOW_ID);
    }

    @Test
    void clearImageWritesNullsSoRefreshCannotResurrectTheScreenshot() {
        seedImage("草稿");

        try (var ignored = asAdmin()) {
            assertEquals("data:" + "image/png;base64,AAAA", pfd.image(FLOW_ID).getImageData());

            pfd.clearImage(FLOW_ID);

            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT image_data, image_width, image_height FROM biz_process_flow WHERE id=?", FLOW_ID);
            assertNull(row.get("image_data"), "image_data 必须落库为 NULL");
            assertNull(row.get("image_width"), "image_width 必须落库为 NULL");
            assertNull(row.get("image_height"), "image_height 必须落库为 NULL");

            BizProcessFlow afterRefresh = pfd.image(FLOW_ID);
            assertNull(afterRefresh.getImageData());
            assertNull(afterRefresh.getImageWidth());
            assertNull(afterRefresh.getImageHeight());
        }
    }

    @Test
    void clearImageIsIdempotentOnEmptyBackground() {
        seedImage("草稿");

        try (var ignored = asAdmin()) {
            pfd.clearImage(FLOW_ID);
            pfd.clearImage(FLOW_ID);

            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT image_data FROM biz_process_flow WHERE id=?", FLOW_ID);
            assertNull(row.get("image_data"));
        }
    }

    @Test
    void publishedFlowStillRejectsClearAndKeepsImage() {
        seedImage("已发布");

        try (var ignored = asAdmin()) {
            BizException error = assertThrows(BizException.class, () -> pfd.clearImage(FLOW_ID));
            assertEquals("流程图已发布，请先撤回发布再改底图", error.getMessage());
        }

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT image_data FROM biz_process_flow WHERE id=?", FLOW_ID);
        assertEquals("data:" + "image/png;base64,AAAA", row.get("image_data"));
    }
}
