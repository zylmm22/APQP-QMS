-- ============================================================
-- V14
--   1. 平面布置图：底图 + 坐标热区
--   2. 公司级量具台账，MSA 研究引用台账
--   3. SPC 监控项关联控制计划行（只同步已发布 CP）
--   4. 部门改为平级结构，增加分管副总
-- ============================================================

CREATE TABLE biz_floor_plan (
    id           BIGINT PRIMARY KEY,
    project_id   BIGINT       NOT NULL,
    name         VARCHAR(128) NOT NULL,
    image_data   TEXT,
    image_type   VARCHAR(16),
    image_width  INT,
    image_height INT,
    remark       VARCHAR(512),
    created_at   TIMESTAMP,
    updated_at   TIMESTAMP,
    deleted      INT DEFAULT 0
);
CREATE INDEX idx_floor_plan_project ON biz_floor_plan (project_id);

CREATE TABLE biz_floor_marker (
    id             BIGINT PRIMARY KEY,
    plan_id        BIGINT       NOT NULL,
    code           VARCHAR(64),
    kind           VARCHAR(16)  NOT NULL,
    name           VARCHAR(128) NOT NULL,
    pos_x          DOUBLE PRECISION NOT NULL,
    pos_y          DOUBLE PRECISION NOT NULL,
    width          DOUBLE PRECISION NOT NULL,
    height         DOUBLE PRECISION NOT NULL,
    dept_id        BIGINT,
    equipment_code VARCHAR(64),
    owner          VARCHAR(64),
    info           TEXT,
    created_at     TIMESTAMP,
    updated_at     TIMESTAMP,
    deleted        INT DEFAULT 0
);
CREATE INDEX idx_floor_marker_plan ON biz_floor_marker (plan_id);

-- 公司级量具台账：项目 MSA 计划从这里拉取，避免每个项目重复录入量具信息
CREATE TABLE msa_gauge (
    id             BIGINT PRIMARY KEY,
    code           VARCHAR(64)  NOT NULL,
    name           VARCHAR(128) NOT NULL,
    gauge_type     VARCHAR(32),
    range_min      DECIMAL(20, 6),
    range_max      DECIMAL(20, 6),
    resolution     VARCHAR(32),
    accuracy       VARCHAR(32),
    dept_id        BIGINT,
    owner          VARCHAR(64),
    status         VARCHAR(16) DEFAULT '在用',
    calibrated_at  DATE,
    next_calibrate DATE,
    remark         VARCHAR(512),
    created_at     TIMESTAMP,
    updated_at     TIMESTAMP,
    deleted        INT DEFAULT 0
);
CREATE UNIQUE INDEX uq_msa_gauge_code ON msa_gauge (code);

INSERT INTO msa_gauge (id, code, name, gauge_type, range_min, range_max, resolution, accuracy, owner, status, calibrated_at, next_calibrate, remark, created_at, updated_at, deleted) VALUES
(1, 'G-001', '数显千分尺',   '长度', 0, 25,   '0.001 mm', '±0.002 mm', '计量室', '在用', DATE '2026-03-12', DATE '2027-03-11', '阻值 / 厚度测量', now(), now(), 0),
(2, 'G-002', '游标卡尺',     '长度', 0, 150,  '0.02 mm',  '±0.03 mm',  '计量室', '在用', DATE '2026-03-12', DATE '2027-03-11', '外形与安装尺寸', now(), now(), 0),
(3, 'G-003', '电子天平',     '质量', 0, 220,  '0.0001 g', '±0.0002 g', '计量室', '在用', DATE '2026-01-20', DATE '2027-01-19', '零件重量', now(), now(), 0),
(4, 'G-004', '数字万用表',   '电学', 0, 1000, '0.001 Ω',  '±0.05%',    '计量室', '在用', CURRENT_DATE - 355, CURRENT_DATE + 12, '阻值精度（校准即将到期）', now(), now(), 0),
(5, 'G-005', '拉力试验机',   '力学', 0, 500,  '0.1 N',    '±0.5%',     '试验室', '在用', DATE '2026-04-02', DATE '2027-04-01', '引线拉力', now(), now(), 0),
(6, 'G-006', '高低温试验箱', '环境', -70, 150, '0.1 ℃',    '±1 ℃',      '试验室', '在用', DATE '2026-04-02', DATE '2027-04-01', '环境试验', now(), now(), 0),
(7, 'G-007', '读数显微镜',   '光学', 0, 10,   '0.01 mm',  '±0.01 mm',  '计量室', '在用', CURRENT_DATE - 375, CURRENT_DATE - 8, '校准已逾期', now(), now(), 0);

ALTER TABLE msa_study ADD COLUMN gauge_id BIGINT;
ALTER TABLE msa_study ADD COLUMN grr_method VARCHAR(16) DEFAULT 'XR';
ALTER TABLE msa_study ADD COLUMN anova_json TEXT;

-- spc_measurement.cp_row_id 在 V11 中已建，此处不重复添加

-- 部门平级化：不再使用上下级层级
ALTER TABLE sys_dept ADD COLUMN vp_user_id BIGINT;
ALTER TABLE sys_dept ADD COLUMN vp_name VARCHAR(64);
UPDATE sys_dept SET parent_id = NULL, ancestors = '0';
