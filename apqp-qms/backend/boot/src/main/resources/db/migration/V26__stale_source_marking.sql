-- 上游数据变更后，让下游已批准的结论显示「来源已变更」。
--
-- 为什么不是自动退回草稿：自动改状态会把 approved_by / approved_at 冲掉，
-- 审批记录本身是质量体系要留档的证据。这里只加标记，状态不变，
-- 由人看过之后决定是重新批准还是继续用。
ALTER TABLE control_plan    ADD COLUMN stale_reason VARCHAR(200);
ALTER TABLE spc_measurement ADD COLUMN stale_reason VARCHAR(200);

-- 存量数据无从判断上游改动过没有，一律按「未变更」处理（NULL），
-- 从下一次上游改动开始产生标记。
