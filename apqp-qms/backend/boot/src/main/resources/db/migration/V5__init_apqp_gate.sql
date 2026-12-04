-- ============================================================
-- V5 Phase 3：APQP 五阶段门径与交付物
--   * apqp_stage      每个项目 5 行（Phase 1-5），记录阶段状态与门径结论
--   * apqp_deliverable 阶段交付物清单，必选交付物未批准 → 门径不可通过
-- 门径规则（服务端强制）：本阶段全部 required=1 的交付物状态为「已批准」时，
-- 才允许出具「通过」结论并推进到下一阶段。
-- ============================================================

CREATE TABLE apqp_stage (
    id                BIGINT       NOT NULL PRIMARY KEY,
    project_id        BIGINT       NOT NULL,
    phase             INTEGER      NOT NULL,
    name              VARCHAR(100) NOT NULL,
    objective         VARCHAR(500),
    status            VARCHAR(16)  DEFAULT '未开始',
    gate_status       VARCHAR(16)  DEFAULT '待评审',
    gate_reviewer     VARCHAR(64),
    gate_reviewed_at  TIMESTAMP,
    gate_comment      VARCHAR(1000),
    started_at        TIMESTAMP,
    finished_at       TIMESTAMP,
    created_at        TIMESTAMP,
    updated_at        TIMESTAMP,
    deleted           INTEGER      DEFAULT 0
);
CREATE UNIQUE INDEX uq_apqp_stage ON apqp_stage (project_id, phase);

CREATE TABLE apqp_deliverable (
    id             BIGINT       NOT NULL PRIMARY KEY,
    project_id     BIGINT       NOT NULL,
    stage_id       BIGINT,
    phase          INTEGER      NOT NULL,
    code           VARCHAR(32)  NOT NULL,
    name           VARCHAR(200) NOT NULL,
    owner          VARCHAR(64),
    is_required    INTEGER      DEFAULT 1,
    status         VARCHAR(16)  DEFAULT '未开始',
    version        VARCHAR(16)  DEFAULT 'V1.0',
    content        TEXT,
    submitted_by   VARCHAR(64),
    submitted_at   TIMESTAMP,
    approved_by    VARCHAR(64),
    approved_at    TIMESTAMP,
    reject_reason  VARCHAR(1000),
    created_at     TIMESTAMP,
    updated_at     TIMESTAMP,
    deleted        INTEGER      DEFAULT 0
);
CREATE UNIQUE INDEX uq_apqp_deliverable ON apqp_deliverable (project_id, code);
CREATE INDEX idx_apqp_deliverable_stage ON apqp_deliverable (project_id, phase);
