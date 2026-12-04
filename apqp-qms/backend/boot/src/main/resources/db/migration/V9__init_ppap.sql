-- ============================================================
-- V9 Phase 5：PPAP 交付物引擎
--   * ppap_submission  提交等级（1-5）与状态
--   * ppap_element     18 项要素清单与证据
--   * ppap_package     打包记录（清单 + 逐文件 SHA-256 + ZIP 哈希）
-- ============================================================

CREATE TABLE ppap_submission (
    id                  BIGINT       NOT NULL PRIMARY KEY,
    project_id          BIGINT       NOT NULL,
    level               INTEGER      DEFAULT 3,
    submission_reason   VARCHAR(200),
    customer            VARCHAR(200),
    organization        VARCHAR(200),
    part_revision       VARCHAR(50),
    status              VARCHAR(16)  DEFAULT '准备中',
    requested_by        VARCHAR(64),
    requested_at        TIMESTAMP,
    approved_by         VARCHAR(64),
    approved_at         TIMESTAMP,
    created_at          TIMESTAMP,
    updated_at          TIMESTAMP,
    deleted             INTEGER      DEFAULT 0
);
CREATE UNIQUE INDEX uq_ppap_submission ON ppap_submission (project_id);

CREATE TABLE ppap_element (
    id           BIGINT       NOT NULL PRIMARY KEY,
    project_id   BIGINT       NOT NULL,
    element_no   INTEGER      NOT NULL,
    name         VARCHAR(200) NOT NULL,
    is_required  INTEGER      DEFAULT 1,
    min_level    INTEGER      DEFAULT 3,
    status       VARCHAR(16)  DEFAULT '未完成',
    evidence     VARCHAR(1000),
    note         VARCHAR(1000),
    created_at   TIMESTAMP,
    updated_at   TIMESTAMP,
    deleted      INTEGER      DEFAULT 0
);
CREATE UNIQUE INDEX uq_ppap_element ON ppap_element (project_id, element_no);

CREATE TABLE ppap_package (
    id           BIGINT       NOT NULL PRIMARY KEY,
    project_id   BIGINT       NOT NULL,
    level        INTEGER,
    file_count   INTEGER      DEFAULT 0,
    manifest     TEXT,
    pkg_hash     VARCHAR(64),
    zip_name     VARCHAR(200),
    created_by   VARCHAR(64),
    created_at   TIMESTAMP,
    updated_at   TIMESTAMP,
    deleted      INTEGER      DEFAULT 0
);
CREATE INDEX idx_ppap_package ON ppap_package (project_id, created_at);
