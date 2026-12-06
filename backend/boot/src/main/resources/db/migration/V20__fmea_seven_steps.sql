-- ============================================================
-- V20  B 批：FMEA 七步法重构 + PFD 截图底图
--   1. fmea_header：第 1 步「规划和准备」（团队 / 范围 / 进度 / 工具 / 任务）
--      与第 7 步「结果文件」结论；DFMEA 结构图
--   2. fmea_structure：功能要求 + 关联 PFD 工序（PFMEA 一键映射）
--   3. fmea_row：第 6 步「优化」的建议措施字段与措施后 S/O/D 重评
--   4. biz_process_flow：截图底图（data URL），用于描点建工序
-- ============================================================

-- ---------- 第 1 步 规划和准备 ----------
ALTER TABLE fmea_header ADD COLUMN plan_team VARCHAR(500);
ALTER TABLE fmea_header ADD COLUMN plan_scope VARCHAR(1000);
ALTER TABLE fmea_header ADD COLUMN plan_schedule VARCHAR(500);
ALTER TABLE fmea_header ADD COLUMN plan_tools VARCHAR(500);
ALTER TABLE fmea_header ADD COLUMN plan_task VARCHAR(1000);
-- 第 7 步 结果文件：结论与遗留风险
ALTER TABLE fmea_header ADD COLUMN summary VARCHAR(2000);
-- DFMEA 结构图（截图描点用，data URL）
ALTER TABLE fmea_header ADD COLUMN structure_image TEXT;

-- ---------- 第 2、3 步 结构 / 功能分析 ----------
-- 功能要求（手册里「功能 + 要求」是两列，function_desc 只覆盖功能）
ALTER TABLE fmea_structure ADD COLUMN requirement VARCHAR(500);
-- PFMEA 从 PFD 映射时记录来源工序，用于幂等与回溯
ALTER TABLE fmea_structure ADD COLUMN step_id BIGINT;
CREATE INDEX idx_fmea_structure_step ON fmea_structure (step_id);
-- DFMEA 结构图描点位置（百分比 0–100）；为空表示不在结构图上显示
ALTER TABLE fmea_structure ADD COLUMN pos_x DOUBLE PRECISION;
ALTER TABLE fmea_structure ADD COLUMN pos_y DOUBLE PRECISION;

-- ---------- 第 6 步 优化 ----------
ALTER TABLE fmea_row ADD COLUMN action_desc VARCHAR(1000);
ALTER TABLE fmea_row ADD COLUMN action_owner VARCHAR(64);
ALTER TABLE fmea_row ADD COLUMN action_due DATE;
ALTER TABLE fmea_row ADD COLUMN action_status VARCHAR(16) DEFAULT '未开始';
ALTER TABLE fmea_row ADD COLUMN action_taken VARCHAR(1000);
ALTER TABLE fmea_row ADD COLUMN action_done_at DATE;
ALTER TABLE fmea_row ADD COLUMN post_severity INT;
ALTER TABLE fmea_row ADD COLUMN post_occurrence INT;
ALTER TABLE fmea_row ADD COLUMN post_detection INT;
ALTER TABLE fmea_row ADD COLUMN post_ap VARCHAR(4);
ALTER TABLE fmea_row ADD COLUMN remark VARCHAR(500);

-- ---------- PFD 截图底图 ----------
ALTER TABLE biz_process_flow ADD COLUMN image_data TEXT;
ALTER TABLE biz_process_flow ADD COLUMN image_width INT;
ALTER TABLE biz_process_flow ADD COLUMN image_height INT;
