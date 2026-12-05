-- ============================================================
-- V1 系统基础表：部门 / 用户 / 角色 / 权限
-- DDL 保持 PostgreSQL 与 H2(PostgreSQL 模式) 双兼容：
--   不使用序列、identity、jsonb、comment on 等方言语法；
--   主键由 MyBatis-Plus ASSIGN_ID（雪花）生成。
-- ============================================================

CREATE TABLE sys_dept (
    id          BIGINT       NOT NULL PRIMARY KEY,
    parent_id   BIGINT,
    ancestors   VARCHAR(255),
    dept_code   VARCHAR(64),
    dept_name   VARCHAR(128) NOT NULL,
    leader      VARCHAR(64),
    phone       VARCHAR(32),
    sort_no     INTEGER      DEFAULT 0,
    status      INTEGER      DEFAULT 1,
    created_at  TIMESTAMP,
    updated_at  TIMESTAMP,
    deleted     INTEGER      DEFAULT 0
);

CREATE TABLE sys_user (
    id            BIGINT       NOT NULL PRIMARY KEY,
    username      VARCHAR(64)  NOT NULL,
    password      VARCHAR(100) NOT NULL,
    display_name  VARCHAR(64),
    dept_id       BIGINT,
    email         VARCHAR(128),
    phone         VARCHAR(32),
    status        INTEGER      DEFAULT 1,
    last_login_at TIMESTAMP,
    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    deleted       INTEGER      DEFAULT 0
);
CREATE UNIQUE INDEX uq_sys_user_username ON sys_user (username);

CREATE TABLE sys_role (
    id          BIGINT      NOT NULL PRIMARY KEY,
    role_code   VARCHAR(64) NOT NULL,
    role_name   VARCHAR(64) NOT NULL,
    data_scope  VARCHAR(16) DEFAULT 'MEMBER',
    sort_no     INTEGER     DEFAULT 0,
    status      INTEGER     DEFAULT 1,
    created_at  TIMESTAMP,
    updated_at  TIMESTAMP,
    deleted     INTEGER     DEFAULT 0
);
CREATE UNIQUE INDEX uq_sys_role_code ON sys_role (role_code);

CREATE TABLE sys_user_role (
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    PRIMARY KEY (user_id, role_id)
);

CREATE TABLE sys_role_permission (
    role_id    BIGINT      NOT NULL,
    permission VARCHAR(64) NOT NULL,
    PRIMARY KEY (role_id, permission)
);
