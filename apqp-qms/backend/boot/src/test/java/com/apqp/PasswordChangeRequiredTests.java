package com.apqp;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.system.dto.LoginRequest;
import com.apqp.system.dto.LoginResult;
import com.apqp.system.service.AuthService;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:password-change", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.h2.console.enabled=false",
        "apqp.bootstrap.demo-data=false", "apqp.ai.enabled=false",
        "logging.level.com.apqp=warn"
})
class PasswordChangeRequiredTests {
    @Autowired AuthService authService;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwordEncoder;

    @Test
    void initialAdminMustChangePasswordBeforeNormalUse() {
        Long adminId = jdbc.queryForObject(
                "SELECT id FROM sys_user WHERE username='admin'", Long.class);
        assertEquals(1, jdbc.queryForObject(
                "SELECT must_change_password FROM sys_user WHERE id=?", Integer.class, adminId));

        try (MockedStatic<StpUtil> stp = Mockito.mockStatic(StpUtil.class)) {
            SaSession session = new SaSession("test-session");
            stp.when(StpUtil::getTokenName).thenReturn("satoken");
            stp.when(StpUtil::getTokenValue).thenReturn("test-token");
            stp.when(StpUtil::getSession).thenReturn(session);
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(adminId);

            LoginResult first = authService.login(new LoginRequest("admin", "Admin@123"));
            assertTrue(first.mustChangePassword());

            authService.changePassword("Admin@123", "NewPass#123");
            assertEquals(0, jdbc.queryForObject(
                    "SELECT must_change_password FROM sys_user WHERE id=?", Integer.class, adminId));

            LoginResult second = authService.login(new LoginRequest("admin", "NewPass#123"));
            assertFalse(second.mustChangePassword());
        }
    }

    @Test
    void accountLocksAfterFiveFailedLogins() {
        long userId = 920001L;
        jdbc.update("INSERT INTO sys_user(id,username,password,display_name,status,deleted) "
                        + "VALUES(?,?,?,?,1,0)", userId, "lock-target",
                passwordEncoder.encode("Correct#123"), "Lock target");
        for (int i = 0; i < 5; i++) {
            BizException error = assertThrows(BizException.class,
                    () -> authService.login(new LoginRequest("lock-target", "wrong-pass")));
            assertEquals(401, error.getCode());
        }
        BizException locked = assertThrows(BizException.class,
                () -> authService.login(new LoginRequest("lock-target", "Correct#123")));
        assertEquals(423, locked.getCode());
        assertEquals(5, jdbc.queryForObject(
                "SELECT login_fail_count FROM sys_user WHERE id=?", Integer.class, userId));
    }
}
