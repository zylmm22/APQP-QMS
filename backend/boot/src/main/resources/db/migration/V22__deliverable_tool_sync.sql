-- ============================================================
-- V22  第四版反馈整改（批二）
--   1. 交付物 P3-09「MSA 计划」可以下发到公司级 msa_plan
--      用交付物 id + 行键做幂等，重复点击不会生成重复计划
--   2. MSA 研究完成后按来源回填 P3-09 的状态
-- ============================================================

ALTER TABLE msa_plan ADD COLUMN origin_deliverable_id BIGINT;
ALTER TABLE msa_plan ADD COLUMN origin_row_key VARCHAR(64);

CREATE INDEX idx_msa_plan_origin ON msa_plan(origin_deliverable_id, origin_row_key);
