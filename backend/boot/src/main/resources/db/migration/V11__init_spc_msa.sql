-- ============================================================
-- V11 Phase 6：SPC / MSA
--   * spc_measurement  监控项（引用控制计划行）与控制图类型
--   * spc_subgroup     子组数据（JSON 存观测值数组，便于一次导入一批）
--   * msa_study        GR&R 研究（原始数据 JSON + 结果）
-- 所有质量指标计算在服务端用 BigDecimal 完成并落库，前端只展示。
-- ============================================================

CREATE TABLE spc_measurement (
    id             BIGINT       NOT NULL PRIMARY KEY,
    project_id     BIGINT       NOT NULL,
    cp_row_id      BIGINT,
    code           VARCHAR(32)  NOT NULL,
    name           VARCHAR(200) NOT NULL,
    chart_type     VARCHAR(16)  DEFAULT 'XBAR-R',
    unit           VARCHAR(32),
    target         DECIMAL(18, 4),
    lsl            DECIMAL(18, 4),
    usl            DECIMAL(18, 4),
    subgroup_size  INTEGER      DEFAULT 5,
    cpk_target     DECIMAL(8, 4) DEFAULT 1.3300,
    before_sort    INTEGER      DEFAULT 1,
    created_at     TIMESTAMP,
    updated_at     TIMESTAMP,
    deleted        INTEGER      DEFAULT 0
);
CREATE UNIQUE INDEX uq_spc_measurement ON spc_measurement (project_id, code);

CREATE TABLE spc_subgroup (
    id             BIGINT       NOT NULL PRIMARY KEY,
    measurement_id BIGINT       NOT NULL,
    seq            INTEGER      NOT NULL,
    batch_no       VARCHAR(64),
    sampled_at     TIMESTAMP,
    values_json    TEXT,
    mean_value     DECIMAL(18, 6),
    range_value    DECIMAL(18, 6),
    std_value      DECIMAL(18, 6),
    created_at     TIMESTAMP,
    updated_at     TIMESTAMP,
    deleted        INTEGER      DEFAULT 0
);
CREATE INDEX idx_spc_subgroup ON spc_subgroup (measurement_id, seq);

CREATE TABLE msa_study (
    id             BIGINT       NOT NULL PRIMARY KEY,
    project_id     BIGINT       NOT NULL,
    code           VARCHAR(32)  NOT NULL,
    gauge_name     VARCHAR(200),
    gauge_code     VARCHAR(64),
    char_name      VARCHAR(200),
    study_type     VARCHAR(16)  DEFAULT 'GRR',
    parts          INTEGER,
    operators      INTEGER,
    trials         INTEGER,
    tolerance      DECIMAL(18, 4),
    data_json      TEXT,
    ev_value       DECIMAL(18, 6),
    av_value       DECIMAL(18, 6),
    grr_value      DECIMAL(18, 6),
    pv_value       DECIMAL(18, 6),
    tv_value       DECIMAL(18, 6),
    pct_ev         DECIMAL(8, 4),
    pct_av         DECIMAL(8, 4),
    pct_grr        DECIMAL(8, 4),
    pct_tol        DECIMAL(8, 4),
    pct_overall    DECIMAL(8, 4),
    ndc            INTEGER,
    judgment       VARCHAR(16),
    judgment_reason VARCHAR(500),
    studied_by     VARCHAR(64),
    studied_at     TIMESTAMP,
    created_at     TIMESTAMP,
    updated_at     TIMESTAMP,
    deleted        INTEGER      DEFAULT 0
);
CREATE UNIQUE INDEX uq_msa_study ON msa_study (project_id, code);
