-- 管理员受控强制删除项目：审计记录独立于项目数据，删除项目后仍保留。
CREATE TABLE project_force_delete_audit (
    id             BIGINT       NOT NULL PRIMARY KEY,
    project_id     BIGINT       NOT NULL,
    project_code   VARCHAR(64)  NOT NULL,
    project_name   VARCHAR(200),
    operator       VARCHAR(64)  NOT NULL,
    deleted_counts VARCHAR(4000),
    reason         VARCHAR(500),
    created_at     TIMESTAMP,
    updated_at     TIMESTAMP,
    deleted        INTEGER      NOT NULL DEFAULT 0
);
CREATE INDEX idx_project_force_delete_audit ON project_force_delete_audit (project_id);
