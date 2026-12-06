-- ============================================================
-- V17
--   1. 平面布置图改为「空白画布手工绘图」：图元形状 / 线型 / 连线
--   2. 公司级 MSA 计划：量具台账下发计划，项目研究完成后回写
-- ============================================================

-- 图元类型：rect 矩形 / line 连线 / text 文本
ALTER TABLE biz_floor_marker ADD COLUMN shape VARCHAR(16) DEFAULT 'rect';
-- 线型：solid 实线（实墙）/ dashed 虚线（无隔墙区域）/ dotted 点线
ALTER TABLE biz_floor_marker ADD COLUMN line_style VARCHAR(16) DEFAULT 'solid';
-- 连线的终点坐标（百分比），矩形/文本不使用
ALTER TABLE biz_floor_marker ADD COLUMN x2 DOUBLE PRECISION;
ALTER TABLE biz_floor_marker ADD COLUMN y2 DOUBLE PRECISION;
-- 连线是否带箭头（产品流转方向）
ALTER TABLE biz_floor_marker ADD COLUMN arrow INT DEFAULT 0;

-- 取消底图上传：清掉演示底图，已画的房间/设备框保留，改为空白画布
UPDATE biz_floor_plan
SET image_data = NULL, image_type = NULL, image_width = NULL, image_height = NULL;

-- 补一组新绘图模型的演示图元：虚线区域 + 产品流转箭头
INSERT INTO biz_floor_marker
    (id, plan_id, shape, code, kind, name, pos_x, pos_y, width, height,
     x2, y2, line_style, arrow, info, created_at, updated_at, deleted)
VALUES
    (6, 1, 'rect', 'A-03', '区域', '物流通道', 3.3, 77.9, 92.5, 16.4,
     NULL, NULL, 'dashed', 0, '单向通行，宽 3.5 m，与其他区域之间不设隔墙。', now(), now(), 0),
    (7, 1, 'line', NULL, '区域', '产品流转方向', 14.0, 86.0, 0, 0,
     86.0, 86.0, 'solid', 1, NULL, now(), now(), 0);

CREATE TABLE msa_plan (
    id           BIGINT PRIMARY KEY,
    code         VARCHAR(64)  NOT NULL,
    gauge_id     BIGINT,
    gauge_code   VARCHAR(64),
    gauge_name   VARCHAR(128),
    char_name    VARCHAR(128),
    tolerance    DECIMAL(20, 6),
    study_type   VARCHAR(32)  DEFAULT 'GRR',
    -- 计划 / 进行中 / 已完成
    status       VARCHAR(16)  DEFAULT '计划',
    -- 台账（公司级下发）/ 项目（研究完成后回写）
    source       VARCHAR(16)  DEFAULT '台账',
    project_id   BIGINT,
    project_name VARCHAR(200),
    study_id     BIGINT,
    planned_date DATE,
    completed_at TIMESTAMP,
    owner        VARCHAR(64),
    remark       VARCHAR(512),
    created_at   TIMESTAMP,
    updated_at   TIMESTAMP,
    deleted      INT DEFAULT 0
);
CREATE UNIQUE INDEX uq_msa_plan_code ON msa_plan (code);
CREATE INDEX idx_msa_plan_status ON msa_plan (status);

INSERT INTO msa_plan
    (id, code, gauge_id, gauge_code, gauge_name, char_name, tolerance, study_type,
     status, source, planned_date, owner, remark, created_at, updated_at, deleted)
VALUES
    (1, 'MP-2026-001', 1, 'G-001', '数显千分尺', '阻值厚度', 0.020000, 'GRR',
     '计划', '台账', DATE '2026-12-15', '计量室', '2026 年度 MSA 计划（台账下发）', now(), now(), 0),
    (2, 'MP-2026-002', 4, 'G-004', '数字万用表', '阻值示值误差', 0.500000, 'GRR',
     '计划', '台账', DATE '2026-12-20', '计量室', '校准 12 月到期，先做测量系统研究', now(), now(), 0);
