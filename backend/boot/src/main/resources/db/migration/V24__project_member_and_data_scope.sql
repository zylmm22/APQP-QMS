-- ============================================================
-- V24 项目成员与数据隔离（data_scope 落地）
--
-- 背景：sys_role.data_scope 一直是 ALL / MEMBER 两个值，但系统里没有
-- 「项目成员」这个概念，MEMBER 无法解释。本迁移补上成员表，并把它接进
-- 项目级查询过滤。
--
-- 规则：
--   * 角色的 data_scope = ALL  → 可看全部项目（现有 9 个角色不变）
--   * 角色的 data_scope = MEMBER → 只能看 apqp_project_member 里自己的项目
--   * 一人多角色时取并集：只要有一个 ALL 角色就视为 ALL
--   * 没有任何角色的账号按 MEMBER 处理（看不到任何项目）
--
-- 兼容：现有项目/演示数据把所有既有有效用户回填为成员，
-- 保证升级后老账号不会突然看不到项目。
-- ============================================================

CREATE TABLE apqp_project_member (
    id         BIGINT       NOT NULL PRIMARY KEY,
    project_id BIGINT       NOT NULL,
    user_id    BIGINT       NOT NULL,
    member_role VARCHAR(32) DEFAULT '成员',
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    deleted    INTEGER      DEFAULT 0
);

CREATE UNIQUE INDEX uq_apqp_project_member ON apqp_project_member (project_id, user_id);

-- 回填：既有项目 × 既有启用用户，角色按项目 owner 是否等于用户显示名判定
INSERT INTO apqp_project_member (id, project_id, user_id, member_role, created_at, updated_at, deleted)
SELECT
    ROW_NUMBER() OVER (ORDER BY p.id, u.id) + 900000000000,
    p.id,
    u.id,
    CASE WHEN p.owner = u.display_name THEN '项目经理' ELSE '成员' END,
    now(), now(), 0
FROM apqp_project p
JOIN sys_user u ON u.deleted = 0 AND (u.status IS NULL OR u.status = 1)
WHERE p.deleted = 0;
