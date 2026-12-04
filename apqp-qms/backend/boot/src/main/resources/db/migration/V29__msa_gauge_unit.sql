-- 量具量程单位：下限/上限使用同一单位，例如 1 – 10000 Ω。
-- 精度仍为自由文本（可写 ±0.02 或 ±0.5%FS），不强制使用该单位。
ALTER TABLE msa_gauge ADD COLUMN unit VARCHAR(16);

-- 演示量具按已知量程补单位；用户自建量具留空，编辑时要求补选。
UPDATE msa_gauge SET unit = 'mm' WHERE code IN ('G-001', 'G-002') AND gauge_type = '长度';
UPDATE msa_gauge SET unit = 'mm' WHERE code = 'G-007' AND gauge_type = '光学';
UPDATE msa_gauge SET unit = 'g'  WHERE code = 'G-003' AND gauge_type = '质量';
UPDATE msa_gauge SET unit = 'Ω'  WHERE code = 'G-004' AND gauge_type = '电学';
UPDATE msa_gauge SET unit = 'N'  WHERE code = 'G-005' AND gauge_type = '力学';
UPDATE msa_gauge SET unit = '℃' WHERE code = 'G-006' AND gauge_type = '环境';
