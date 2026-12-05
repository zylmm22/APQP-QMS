-- AI 候选失效只有人工确认后才写入；保留来源，便于导出/详情区分。
ALTER TABLE fmea_row ADD COLUMN source VARCHAR(16) NOT NULL DEFAULT 'MANUAL';
