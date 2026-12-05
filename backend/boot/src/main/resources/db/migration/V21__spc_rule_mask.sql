-- ============================================================
-- V21  第四版反馈整改（批一）
--   1. SPC：八条判异规则按监控项独立开关
--   2. 交付物 P2-02 名称与表单模板统一
--      （模板叫「DVP&R 设计验证计划与报告」，种子行少写了「与报告」）
-- ============================================================

-- 规则掩码：bit0=规则1 … bit7=规则8；255 表示八条全开（与改造前行为一致）
ALTER TABLE spc_measurement ADD COLUMN rule_mask INT DEFAULT 255;
UPDATE spc_measurement SET rule_mask = 255;

UPDATE apqp_deliverable SET name = 'DVP&R 设计验证计划与报告' WHERE code = 'P2-02';
