-- ============================================================
-- V8 Phase 4 演示数据：项目 1 的 PFMEA 结构树 / 分析行 / 控制计划
-- AP 矩阵 1000 格由 ApMatrixBootstrap 在启动时按内置规则补齐（与旧系统同源）。
-- ============================================================

INSERT INTO fmea_header (id, project_id, fmea_type, title, status, revision, created_at, updated_at, deleted) VALUES
(1, 1, 'PFMEA', 'RJ 系列过程 FMEA', '草稿', 'r1', now(), now(), 0),
(2, 1, 'DFMEA', 'RJ 系列设计 FMEA', '草稿', 'r1', now(), now(), 0);

-- PFMEA 结构树：过程项 → 过程步骤 → 过程工作要素
INSERT INTO fmea_structure (id, fmea_id, parent_id, node_type, name, function_desc, seq, created_at, updated_at, deleted) VALUES
(1001, 1, NULL, '过程项',   'RJ 系列成膜至入库全流程', '稳定产出阻值精度 ±1%、耐压 ≥500V 的金属膜电阻器', 1, now(), now(), 0),
(1002, 1, 1001, '过程步骤', '成膜',   '在瓷棒表面形成均匀致密的镍铬电阻膜层', 1, now(), now(), 0),
(1003, 1, 1002, '工作要素', '真空溅射机', '', 1, now(), now(), 0),
(1004, 1, 1002, '工作要素', '溅射靶材',   '', 2, now(), now(), 0),
(1005, 1, 1001, '过程步骤', '调阻',   '通过激光刻槽把阻值调整到目标值 ±1%', 2, now(), now(), 0),
(1006, 1, 1005, '工作要素', '激光调阻机', '', 1, now(), now(), 0),
(1007, 1, 1001, '过程步骤', '点焊',   '把引线帽可靠焊接到瓷棒端头，拉力 ≥30N', 3, now(), now(), 0),
(1008, 1, 1007, '工作要素', '自动点焊机', '', 1, now(), now(), 0),
(1009, 1, 1001, '过程步骤', '涂装',   '形成致密涂层，保证绝缘耐压与防潮', 4, now(), now(), 0),
(1010, 1, 1001, '过程步骤', '终检',   '100% 电性能测试剔除不合格品', 5, now(), now(), 0);

-- DFMEA 结构树：系统 → 子系统 → 零件
INSERT INTO fmea_structure (id, fmea_id, parent_id, node_type, name, function_desc, seq, created_at, updated_at, deleted) VALUES
(2001, 2, NULL, '系统',   '金属膜电阻器 RJ 系列', '在额定功率下提供稳定的 ±1% 阻值', 1, now(), now(), 0),
(2002, 2, 2001, '子系统', '电阻芯体', '承载电阻体并决定阻值', 1, now(), now(), 0),
(2003, 2, 2002, '零件',   '白瓷棒',   '提供机械支撑与电气绝缘', 1, now(), now(), 0),
(2004, 2, 2002, '零件',   '电阻膜层', '形成电阻体，方阻决定阻值', 2, now(), now(), 0),
(2005, 2, 2001, '子系统', '引出端',   '实现电气连接与机械固定', 2, now(), now(), 0),
(2006, 2, 2005, '零件',   '引线帽',   '实现端头电气连接与机械固定', 1, now(), now(), 0);

-- PFMEA 分析行（S/O/D → AP 由服务端查表得出）
INSERT INTO fmea_row (id, fmea_id, structure_id, seq, fe_desc, fm_desc, fc_desc, pc_desc, dc_desc, severity, occurrence, detection, ap, char_no, special_symbol, created_at, updated_at, deleted) VALUES
(3001, 1, 1002, 1, '阻值超出规格，客户端整批退货', '膜层厚度不均', '溅射功率漂移', '每批校核溅射功率；功率闭环监控', '在线测厚 + 首件检验', 9, 4, 3, NULL, 'CTQ-01', 'CC', now(), now(), 0),
(3002, 1, 1002, 2, '阻值偏低，功率承受能力下降',     '膜层附着不良', '基底清洁度不足', '来料清洁度验收；溅射前等离子清洗', '附着力抽检', 7, 3, 4, NULL, 'CTQ-02', '', now(), now(), 0),
(3003, 1, 1005, 3, '阻值精度不合格',                 '调阻过量',     '刻槽步距参数错误', '调阻程序版本受控；首件确认', '阻值 100% 测试', 8, 3, 2, NULL, 'CTQ-03', 'CC', now(), now(), 0),
(3004, 1, 1007, 4, '引线脱落，现场失效',             '焊接强度不足', '焊接温度/压力不足', '焊接参数监控；每班参数点检', '拉力抽检 5 只/批', 10, 2, 3, NULL, 'CTQ-04', 'SC', now(), now(), 0),
(3005, 1, 1009, 5, '耐压不合格，存在安全风险',       '涂层存在针孔', '喷涂黏度异常', '涂料黏度每批检测；喷涂参数固化', '耐压 100% 测试', 10, 3, 2, NULL, 'CTQ-05', 'SC', now(), now(), 0);

-- DFMEA 分析行
INSERT INTO fmea_row (id, fmea_id, structure_id, seq, fe_desc, fm_desc, fc_desc, pc_desc, dc_desc, severity, occurrence, detection, ap, char_no, special_symbol, created_at, updated_at, deleted) VALUES
(3101, 2, 2004, 1, '阻值漂移，超出精度要求', '膜层成分偏析', '靶材纯度不足', '靶材入厂成分分析', '膜层成分抽检', 8, 3, 4, NULL, 'D-01', 'CC', now(), now(), 0),
(3102, 2, 2006, 2, '引线断裂，产品失效',     '焊点强度不足', '镀锡层厚度不足', '镀锡层厚度进厂检验', '拉力试验', 9, 2, 3, NULL, 'D-02', 'SC', now(), now(), 0);

-- 控制计划
INSERT INTO control_plan (id, project_id, stage, version, status, part_no, part_name, customer, prepared_by, created_at, updated_at, deleted) VALUES
(1, 1, 'PRE_LAUNCH', 'V1.0', '草稿', 'RJ-1/4W-100R', '金属膜电阻器', '示例客户', 'admin', now(), now(), 0),
(2, 1, 'PRODUCTION', 'V1.0', '草稿', 'RJ-1/4W-100R', '金属膜电阻器', '示例客户', 'admin', now(), now(), 0);

INSERT INTO cp_row (id, cp_id, seq, step_id, step_no, step_name, process_char, special_symbol, product_char, spec_tol, control_method, sample_size, freq_value, freq_unit, freq_trigger, control_method_type, reaction_plan, fmea_row_id, manual_override, created_at, updated_at, deleted) VALUES
(4001, 1, 1, 202, '020', '成膜', '膜层厚度', 'CC', '阻值', '目标 ±1%', '真空度 + 溅射时间 + 在线测厚', '5', 1, '批', '每批首件', '计量', '隔离本批并追溯上一次合格点', 3001, 0, now(), now(), 0),
(4002, 1, 2, 203, '030', '调阻', '阻值精度', 'CC', '阻值', '±1%', '激光刻槽 + 首件确认', '3', 2, '小时', '每 2 小时', '计量', '停机校准调阻程序并复检', 3003, 0, now(), now(), 0),
(4003, 1, 3, 204, '040', '点焊', '引线拉力', 'SC', '拉力', '≥30N', '焊接参数监控 + 拉力抽检', '5', 1, '班', '每班', '计数', '停线排查焊接参数', 3004, 0, now(), now(), 0),
(4004, 1, 4, 207, '060', '终检', '耐压', 'SC', '耐压', '≥500V AC', '100% 电性能测试', '全部', 1, '批', '连续', '计数', '隔离不合格品并通报质量', 3005, 0, now(), now(), 0);
