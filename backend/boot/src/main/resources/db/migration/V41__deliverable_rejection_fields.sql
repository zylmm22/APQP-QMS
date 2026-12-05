-- 退回与批准字段分离：退回不再占用 approved_by / approved_at。
-- H2 与 PostgreSQL 均支持 ALTER TABLE ... ADD COLUMN。
ALTER TABLE apqp_deliverable ADD COLUMN rejected_by VARCHAR(64);
ALTER TABLE apqp_deliverable ADD COLUMN rejected_at TIMESTAMP;

-- 历史数据回填：已退回的交付物原来把退回人/时间写在审批字段里，迁移后归位。
UPDATE apqp_deliverable
SET rejected_by = approved_by, rejected_at = approved_at
WHERE status = '已退回' AND approved_by IS NOT NULL;

UPDATE apqp_deliverable
SET approved_by = NULL, approved_at = NULL
WHERE status = '已退回';
