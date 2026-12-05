-- 系统管理中的 AI API 配置；单行表，id 固定为 1。
CREATE TABLE sys_ai_config (
    id              BIGINT       NOT NULL PRIMARY KEY,
    enabled         INTEGER      NOT NULL DEFAULT 0,
    base_url        VARCHAR(300),
    api_key         VARCHAR(500),
    model           VARCHAR(100),
    timeout_seconds INTEGER      DEFAULT 180,
    max_tokens      INTEGER      DEFAULT 40000,
    updated_by      VARCHAR(64),
    created_at      TIMESTAMP,
    updated_at      TIMESTAMP,
    deleted         INTEGER      NOT NULL DEFAULT 0
);
