-- ============================================================
-- V7 Phase 4：AIAG-VDA FMEA 七步法 + 控制计划
--   * ap_matrix         S/O/D → AP 查表（1000 格，启动时自愈补齐）
--   * fmea_header       每项目每类型（DFMEA / PFMEA）一份分析头
--   * fmea_structure    结构树节点（系统/子系统/特性/零件，对应七步法第 1-2 步）
--   * fmea_row          分析行：结构节点 + 功能 + 失效影响/模式/原因 + S/O/D + AP
--   * fmea_action       预防/探测措施
--   * control_plan      控制计划头（样件 PROTOTYPE / 试生产 PRE_LAUNCH / 量产 PRODUCTION）
--   * cp_row            控制计划行，引用 PFD 工序与 PFMEA 行
-- ============================================================

CREATE TABLE ap_matrix (
    k INTEGER NOT NULL PRIMARY KEY,
    s INTEGER NOT NULL,
    o INTEGER NOT NULL,
    d INTEGER NOT NULL,
    ap VARCHAR(4) NOT NULL
);

CREATE TABLE fmea_header (
    id           BIGINT       NOT NULL PRIMARY KEY,
    project_id   BIGINT       NOT NULL,
    fmea_type    VARCHAR(16)  NOT NULL,
    title        VARCHAR(200) NOT NULL,
    ap_version   VARCHAR(16)  DEFAULT 'AP-2019',
    status       VARCHAR(16)  DEFAULT '草稿',
    revision     VARCHAR(16)  DEFAULT 'r1',
    approved_by  VARCHAR(64),
    approved_at  TIMESTAMP,
    created_at   TIMESTAMP,
    updated_at   TIMESTAMP,
    deleted      INTEGER      DEFAULT 0
);
CREATE UNIQUE INDEX uq_fmea_header ON fmea_header (project_id, fmea_type);

CREATE TABLE fmea_structure (
    id          BIGINT       NOT NULL PRIMARY KEY,
    fmea_id     BIGINT       NOT NULL,
    parent_id   BIGINT,
    node_type   VARCHAR(16)  NOT NULL,
    name        VARCHAR(200) NOT NULL,
    function_desc VARCHAR(1000),
    seq         INTEGER      DEFAULT 0,
    created_at  TIMESTAMP,
    updated_at  TIMESTAMP,
    deleted     INTEGER      DEFAULT 0
);
CREATE INDEX idx_fmea_structure ON fmea_structure (fmea_id, parent_id);

CREATE TABLE fmea_row (
    id              BIGINT       NOT NULL PRIMARY KEY,
    fmea_id         BIGINT       NOT NULL,
    structure_id    BIGINT,
    seq             INTEGER      DEFAULT 0,
    fe_desc         VARCHAR(1000),
    fm_desc         VARCHAR(1000),
    fc_desc         VARCHAR(1000),
    pc_desc         VARCHAR(1000),
    dc_desc         VARCHAR(1000),
    severity        INTEGER      DEFAULT 5,
    occurrence      INTEGER      DEFAULT 5,
    detection       INTEGER      DEFAULT 5,
    ap              VARCHAR(4),
    decision        VARCHAR(16),
    decision_note   VARCHAR(1000),
    char_no         VARCHAR(32),
    special_symbol  VARCHAR(16),
    created_at      TIMESTAMP,
    updated_at      TIMESTAMP,
    deleted         INTEGER      DEFAULT 0
);
CREATE INDEX idx_fmea_row_header ON fmea_row (fmea_id, seq);

CREATE TABLE fmea_action (
    id          BIGINT       NOT NULL PRIMARY KEY,
    row_id      BIGINT       NOT NULL,
    action_type VARCHAR(16)  NOT NULL,
    description VARCHAR(1000),
    owner       VARCHAR(64),
    due_date    DATE,
    status      VARCHAR(16)  DEFAULT '未开始',
    created_at  TIMESTAMP,
    updated_at  TIMESTAMP,
    deleted     INTEGER      DEFAULT 0
);
CREATE INDEX idx_fmea_action ON fmea_action (row_id);

CREATE TABLE control_plan (
    id           BIGINT       NOT NULL PRIMARY KEY,
    project_id   BIGINT       NOT NULL,
    stage        VARCHAR(16)  NOT NULL,
    version      VARCHAR(16)  DEFAULT 'V1.0',
    status       VARCHAR(16)  DEFAULT '草稿',
    part_no      VARCHAR(100),
    part_name    VARCHAR(200),
    customer     VARCHAR(200),
    prepared_by  VARCHAR(64),
    approved_by  VARCHAR(64),
    approved_at  TIMESTAMP,
    created_at   TIMESTAMP,
    updated_at   TIMESTAMP,
    deleted      INTEGER      DEFAULT 0
);
CREATE UNIQUE INDEX uq_control_plan ON control_plan (project_id, stage);

CREATE TABLE cp_row (
    id              BIGINT       NOT NULL PRIMARY KEY,
    cp_id           BIGINT       NOT NULL,
    seq             INTEGER      DEFAULT 0,
    step_id         BIGINT,
    step_no         VARCHAR(32),
    step_name       VARCHAR(200),
    process_char    VARCHAR(300),
    special_symbol  VARCHAR(16),
    product_char    VARCHAR(300),
    spec_tol        VARCHAR(200),
    control_method  VARCHAR(500),
    sample_size     VARCHAR(32),
    freq_value      INTEGER,
    freq_unit       VARCHAR(16),
    freq_trigger    VARCHAR(64),
    control_method_type VARCHAR(16) DEFAULT '计量',
    reaction_plan   VARCHAR(500),
    fmea_row_id     BIGINT,
    manual_override INTEGER      DEFAULT 0,
    created_at      TIMESTAMP,
    updated_at      TIMESTAMP,
    deleted         INTEGER      DEFAULT 0
);
CREATE INDEX idx_cp_row ON cp_row (cp_id, seq);
