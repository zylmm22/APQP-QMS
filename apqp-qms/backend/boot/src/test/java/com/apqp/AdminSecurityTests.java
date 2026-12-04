package com.apqp;

import cn.dev33.satoken.stp.StpUtil;
import com.apqp.common.exception.BizException;
import com.apqp.system.dto.RoleSaveRequest;
import com.apqp.system.dto.UserSaveRequest;
import com.apqp.system.service.SysRoleService;
import com.apqp.system.service.SysUserService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:admin-security;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.h2.console.enabled=false", "apqp.bootstrap.demo-data=false",
        "apqp.ai.enabled=false", "logging.level.com.apqp=warn"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AdminSecurityTests {

    private static final long OPERATOR = 930001;
    private static final long TARGET = 930002;

    @Autowired SysRoleService roles;
    @Autowired SysUserService users;
    @Autowired JdbcTemplate jdbc;

    private long adminRoleId;
    private long adminUserId;
    private long wildcardRoleId;

    @BeforeAll
    void setUp() {
        adminRoleId = jdbc.queryForObject(
                "SELECT id FROM sys_role WHERE role_code='admin'", Long.class);
        adminUserId = jdbc.queryForObject(
                "SELECT id FROM sys_user WHERE username='admin'", Long.class);
        jdbc.update("INSERT INTO sys_role(id,role_code,role_name,data_scope,status,deleted) "
                + "VALUES(930010,'test_user_manager','Test user manager','MEMBER',1,0)");
        jdbc.update("INSERT INTO sys_role_permission(role_id,permission) VALUES(930010,'user.manage')");
        jdbc.update("INSERT INTO sys_role(id,role_code,role_name,data_scope,status,deleted) "
                + "VALUES(930011,'test_wildcard','Test wildcard','ALL',1,0)");
        jdbc.update("INSERT INTO sys_role_permission(role_id,permission) VALUES(930011,'*')");
        jdbc.update("INSERT INTO sys_role(id,role_code,role_name,data_scope,status,deleted) "
                + "VALUES(930012,'test_all_scope','Test all scope','ALL',1,0)");
        jdbc.update("INSERT INTO sys_role_permission(role_id,permission) VALUES(930012,'project.manage')");
        jdbc.update("INSERT INTO sys_user(id,username,password,display_name,status,deleted) "
                + "VALUES(?,?,?,?,1,0)", OPERATOR, "test-operator", "not-a-login-password", "Operator");
        jdbc.update("INSERT INTO sys_user(id,username,password,display_name,status,deleted) "
                + "VALUES(?,?,?,?,1,0)", TARGET, "test-target", "not-a-login-password", "Target");
        jdbc.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(?,930010)", OPERATOR);
        wildcardRoleId = 930011;
    }

    private MockedStatic<StpUtil> as(boolean admin, long user) {
        MockedStatic<StpUtil> stp = Mockito.mockStatic(StpUtil.class);
        stp.when(StpUtil::isLogin).thenReturn(true);
        stp.when(StpUtil::getLoginIdAsLong).thenReturn(user);
        stp.when(StpUtil::getLoginIdAsString).thenReturn(Long.toString(user));
        stp.when(() -> StpUtil.hasRole(anyString())).thenReturn(admin);
        return stp;
    }

    private BizException denied(int code, org.junit.jupiter.api.function.Executable action) {
        BizException exception = assertThrows(BizException.class, action);
        assertEquals(code, exception.getCode(), exception.getMessage());
        return exception;
    }

    @Test
    @Order(1)
    void lastEnabledAdministratorCannotBeRemoved() {
        try (var ignored = as(true, adminUserId)) {
            denied(409, () -> users.delete(adminUserId));
            denied(409, () -> users.save(adminUserId, new UserSaveRequest(
                    adminUserId, "admin", null, "系统管理员", null, null, null, 0,
                    List.of(adminRoleId))));
            denied(409, () -> users.save(adminUserId, new UserSaveRequest(
                    adminUserId, "admin", null, "系统管理员", null, null, null, 1,
                    List.of())));
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sys_user WHERE id=? AND status=1 AND deleted=0",
                    Integer.class, adminUserId));
        }
    }

    @Test
    @Order(2)
    void administratorRoleCannotBeDeletedOrDisabled() {
        try (var ignored = as(true, adminUserId)) {
            denied(409, () -> roles.delete(adminRoleId));
            denied(409, () -> roles.save(new RoleSaveRequest(
                    adminRoleId, "admin", "系统管理员", "ALL", 1, 0, List.of("*"))));
        }
    }

    @Test
    @Order(3)
    void nonAdministratorCannotEscalateToAdminOrWildcard() {
        try (var ignored = as(false, OPERATOR)) {
            denied(403, () -> roles.save(new RoleSaveRequest(
                    null, "evil", "Evil", "ALL", 1, 1, List.of("*"))));
            denied(403, () -> roles.save(new RoleSaveRequest(
                    null, "all_scope", "All scope", "ALL", 1, 1, List.of("project.manage"))));
            denied(403, () -> roles.save(new RoleSaveRequest(
                    wildcardRoleId, "test_wildcard", "Test wildcard", "ALL", 1, 1, List.of("*"))));
            denied(403, () -> roles.save(new RoleSaveRequest(
                    930012L, "test_all_scope", "Test all scope", "ALL", 1, 1,
                    List.of("project.manage"))));
            denied(403, () -> roles.delete(wildcardRoleId));
            denied(403, () -> users.save(TARGET, new UserSaveRequest(
                    TARGET, "test-target", null, "Target", null, null, null, 1,
                    List.of(adminRoleId))));
            denied(403, () -> users.save(TARGET, new UserSaveRequest(
                    TARGET, "test-target", null, "Target", null, null, null, 1,
                    List.of(930012L))));
            denied(403, () -> users.save(adminUserId, new UserSaveRequest(
                    adminUserId, "admin", null, "Hacked", null, null, null, 1,
                    List.of(adminRoleId))));
            denied(403, () -> users.resetPassword(adminUserId, "12345678"));
        }
    }

    @Test
    @Order(4)
    void administratorCanCreateAnotherAdministrator() {
        try (var ignored = as(true, adminUserId)) {
            Long second = users.save(null, new UserSaveRequest(
                    null, "admin2", "Admin2@123", "Second admin", null, null, null, 1,
                    List.of(adminRoleId)));
            assertNotNull(second);
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sys_user WHERE username='admin2' AND status=1 AND deleted=0",
                    Integer.class));
            users.delete(second);
            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sys_user WHERE username='admin2' AND deleted=0",
                    Integer.class));
        }
    }
}
