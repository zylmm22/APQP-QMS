-- ============================================================
-- V12 交付物结构化表单
--   * data_json  表单数据：{"fields":{...},"tables":{...},"sign":{...}}
--   * form_rev   生成该数据所用的表单模板版本；模板升级后可识别待填/待复核
--   * 原 content 列保留：用于一句话结论与旧数据的兼容读取
-- ============================================================

ALTER TABLE apqp_deliverable ADD COLUMN data_json TEXT;
ALTER TABLE apqp_deliverable ADD COLUMN form_rev VARCHAR(16);
