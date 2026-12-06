-- ============================================================
-- V19  第二版开发修订 A 批
--   1. SPC：设备分辨率与显示位数（控制图与子组数据按分辨率显示）
--   2. 控制计划：是否应用统计过程控制（SPC）开关
--   3. 平面布置图：折线图元与内置图标
-- ============================================================

-- SPC：分辨率决定默认显示位数；decimal_places 人工覆盖，空表示自动
ALTER TABLE spc_measurement ADD COLUMN resolution DECIMAL(20, 6);
ALTER TABLE spc_measurement ADD COLUMN decimal_places INT;

-- 控制计划：SPC 开关。存量行默认为 1，保持「同步控制计划」原有行为不变
ALTER TABLE cp_row ADD COLUMN spc_applied SMALLINT DEFAULT 0;
ALTER TABLE cp_row ADD COLUMN spc_chart_type VARCHAR(32);
ALTER TABLE cp_row ADD COLUMN spc_note VARCHAR(500);
UPDATE cp_row SET spc_applied = 1;

-- 平面图：折线顶点（百分比坐标 [[x,y],...]）与内置图标键
ALTER TABLE biz_floor_marker ADD COLUMN points_json TEXT;
ALTER TABLE biz_floor_marker ADD COLUMN icon_key VARCHAR(32);
