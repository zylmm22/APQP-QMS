-- ============================================================
-- V3 Phase 2：项目（最小集）/ 工艺流程图 PFD / 工序 / 工序连线 / 产品结构树 BOM
-- 说明：
--   * apqp_project 在 Phase 2 只建最小字段，Phase 3 再扩展阶段与交付物；
--   * PFD 分 INITIAL（初始流程图）与 PROCESS（过程流程图）两种模式，
--     与旧系统 process_step.pfd_mode 语义一致；
--   * 工序类型沿用旧系统词表：加工 / 检验 / 搬运 / 暂存；
--   * biz_process_step.id 将在 Phase 4 被 FMEA 行与控制计划行引用（强绑定）。
-- DDL 保持 PostgreSQL 与 H2 双兼容（不使用序列 / jsonb / 部分索引）。
-- ============================================================

CREATE TABLE apqp_project (
    id           BIGINT       NOT NULL PRIMARY KEY,
    code         VARCHAR(64)  NOT NULL,
    name         VARCHAR(200) NOT NULL,
    customer     VARCHAR(200),
    part_no      VARCHAR(100),
    product_name VARCHAR(200),
    owner        VARCHAR(64),
    status       VARCHAR(32)  DEFAULT '进行中',
    start_date   DATE,
    created_at   TIMESTAMP,
    updated_at   TIMESTAMP,
    deleted      INTEGER      DEFAULT 0
);
CREATE UNIQUE INDEX uq_apqp_project_code ON apqp_project (code);

CREATE TABLE biz_process_flow (
    id           BIGINT       NOT NULL PRIMARY KEY,
    project_id   BIGINT       NOT NULL,
    code         VARCHAR(64),
    name         VARCHAR(200) NOT NULL,
    pfd_mode     VARCHAR(16)  NOT NULL DEFAULT 'PROCESS',
    version      VARCHAR(16)  DEFAULT 'V1.0',
    status       VARCHAR(16)  DEFAULT '草稿',
    description  VARCHAR(500),
    published_at TIMESTAMP,
    published_by VARCHAR(64),
    created_at   TIMESTAMP,
    updated_at   TIMESTAMP,
    deleted      INTEGER      DEFAULT 0
);
CREATE INDEX idx_pfd_flow_project ON biz_process_flow (project_id, pfd_mode);

CREATE TABLE biz_process_step (
    id             BIGINT       NOT NULL PRIMARY KEY,
    flow_id        BIGINT       NOT NULL,
    parent_step_id BIGINT,
    step_no        VARCHAR(32)  NOT NULL,
    name           VARCHAR(200) NOT NULL,
    step_type      VARCHAR(16)  NOT NULL DEFAULT '加工',
    seq            INTEGER      DEFAULT 0,
    equipment      VARCHAR(200),
    fixture        VARCHAR(200),
    input_desc     VARCHAR(500),
    output_desc    VARCHAR(500),
    key_char       VARCHAR(300),
    control_method VARCHAR(300),
    pos_x          INTEGER      DEFAULT 0,
    pos_y          INTEGER      DEFAULT 0,
    status         VARCHAR(16)  DEFAULT '草稿',
    remark         VARCHAR(500),
    created_at     TIMESTAMP,
    updated_at     TIMESTAMP,
    deleted        INTEGER      DEFAULT 0
);
CREATE INDEX idx_pfd_step_flow ON biz_process_step (flow_id, seq);
CREATE INDEX idx_pfd_step_parent ON biz_process_step (parent_step_id);

CREATE TABLE biz_step_link (
    id             BIGINT      NOT NULL PRIMARY KEY,
    flow_id        BIGINT      NOT NULL,
    source_step_id BIGINT      NOT NULL,
    target_step_id BIGINT      NOT NULL,
    label          VARCHAR(64),
    created_at     TIMESTAMP,
    updated_at     TIMESTAMP,
    deleted        INTEGER     DEFAULT 0
);
CREATE INDEX idx_pfd_link_flow ON biz_step_link (flow_id);
CREATE INDEX idx_pfd_link_source ON biz_step_link (source_step_id);

CREATE TABLE biz_product_node (
    id             BIGINT       NOT NULL PRIMARY KEY,
    project_id     BIGINT       NOT NULL,
    parent_id      BIGINT,
    node_type      VARCHAR(16)  NOT NULL,
    code           VARCHAR(64),
    name           VARCHAR(200) NOT NULL,
    seq            INTEGER      DEFAULT 0,
    spec           VARCHAR(300),
    material       VARCHAR(100),
    qty            DECIMAL(12, 4),
    is_special     INTEGER      DEFAULT 0,
    special_symbol VARCHAR(16),
    remark         VARCHAR(500),
    created_at     TIMESTAMP,
    updated_at     TIMESTAMP,
    deleted        INTEGER      DEFAULT 0
);
CREATE INDEX idx_product_node_project ON biz_product_node (project_id, parent_id);
