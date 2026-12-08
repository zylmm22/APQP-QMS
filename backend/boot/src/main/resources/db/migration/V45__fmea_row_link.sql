-- PFMEA 失效网引用：FM 引用本工序 4M 要素失效 / 上工序 FM 作为 FC，
-- FM 引用后续工序或项目/客户级 FE 作为失效后果。
-- 只存引用身份与文本快照，PC/DC/O/D/S 读取时从源分组实时解析。
CREATE TABLE fmea_row_link (
    id                  BIGINT       NOT NULL PRIMARY KEY,
    fmea_id             BIGINT       NOT NULL,
    link_type           VARCHAR(16)  NOT NULL,
    source_structure_id BIGINT       NOT NULL,
    source_row_id       BIGINT       NOT NULL,
    source_fm_desc      VARCHAR(1000),
    target_kind         VARCHAR(24)  NOT NULL,
    target_structure_id BIGINT,
    target_row_id       BIGINT,
    target_desc         VARCHAR(1000),
    target_severity     INTEGER,
    seq                 INTEGER      DEFAULT 0,
    created_at          TIMESTAMP,
    updated_at          TIMESTAMP,
    deleted             INTEGER      DEFAULT 0
);

CREATE INDEX idx_fmea_row_link_source ON fmea_row_link (fmea_id, source_row_id, link_type);
CREATE INDEX idx_fmea_row_link_target ON fmea_row_link (fmea_id, target_row_id, link_type);
CREATE INDEX idx_fmea_row_link_struct ON fmea_row_link (source_structure_id, target_structure_id);
