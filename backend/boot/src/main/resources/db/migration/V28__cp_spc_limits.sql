-- 控制计划行的数值规格：同步到 SPC 监控项后用于计算 Cp/Cpk。
-- spec_tol 仍保留自由文本（如“目标 ±1%”），数值字段由工程师按实际标称值与公差填写。
ALTER TABLE cp_row ADD COLUMN spc_target DECIMAL(20, 6);
ALTER TABLE cp_row ADD COLUMN spc_lsl DECIMAL(20, 6);
ALTER TABLE cp_row ADD COLUMN spc_usl DECIMAL(20, 6);
