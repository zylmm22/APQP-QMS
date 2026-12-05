-- 计数型控制图（P / NP / C / U）的目标不合格率
ALTER TABLE spc_measurement ADD COLUMN attribute_target DECIMAL(20, 6);
