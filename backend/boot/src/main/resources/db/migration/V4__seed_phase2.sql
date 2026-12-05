-- ============================================================
-- V4 Phase 2 演示数据：RJ 系列金属膜电阻器项目 / PFD / 产品结构树
-- 数据模型与旧系统演示数据同名同义，便于 Phase 7 迁移比对。
-- ============================================================

INSERT INTO apqp_project (id, code, name, customer, part_no, product_name, owner, status, start_date, created_at, updated_at, deleted)
VALUES (1, 'PRJ-RJ-001', 'RJ 系列 1/4W 金属膜电阻器', '示例客户', 'RJ-1/4W-100R', '金属膜电阻器', '张工', '进行中', DATE '2026-01-05', now(), now(), 0);

-- 初始流程图（Phase 1 初始流程图）
INSERT INTO biz_process_flow (id, project_id, code, name, pfd_mode, version, status, description, created_at, updated_at, deleted)
VALUES (1, 1, 'PFD-RJ-INIT', 'RJ 系列 · 初始流程图', 'INITIAL', 'V1.0', '草稿', '策划阶段的初始流程，用于确定过程方向与产能', now(), now(), 0);

INSERT INTO biz_process_step (id, flow_id, step_no, name, step_type, seq, equipment, input_desc, output_desc, pos_x, pos_y, status, created_at, updated_at, deleted) VALUES
(101, 1, '010', '领料',   '暂存', 1, '',           '瓷棒、膜料、引线帽', '待加工物料', 40, 80, '草稿', now(), now(), 0),
(102, 1, '020', '成膜',   '加工', 2, '真空溅射机', '白瓷棒',             '镀膜瓷棒',   230, 80, '草稿', now(), now(), 0),
(103, 1, '030', '终检',   '检验', 3, '综合测试台', '成品电阻器',         '合格品',     420, 80, '草稿', now(), now(), 0),
(104, 1, '040', '入库',   '暂存', 4, '',           '合格品',             '成品库存',   610, 80, '草稿', now(), now(), 0);

-- 过程流程图（Phase 3 过程流程图，含分支检验）
INSERT INTO biz_process_flow (id, project_id, code, name, pfd_mode, version, status, description, created_at, updated_at, deleted)
VALUES (2, 1, 'PFD-RJ-PROC', 'RJ 系列 · 过程流程图', 'PROCESS', 'V1.0', '草稿', '量产过程流程图，工序与 PFMEA、控制计划一一对应', now(), now(), 0);

INSERT INTO biz_process_step (id, flow_id, step_no, name, step_type, seq, equipment, fixture, input_desc, output_desc, key_char, control_method, pos_x, pos_y, status, created_at, updated_at, deleted) VALUES
(201, 2, '010', '领料',   '暂存', 1, '',             '',           '白瓷棒、镍铬靶材、引线帽', '待加工物料',   '',            '按批次卡验收',                 40,  80, '草稿', now(), now(), 0),
(202, 2, '020', '成膜',   '加工', 2, '真空溅射机',   '溅射夹具',   '白瓷棒',                   '镀膜瓷棒',     '膜层厚度',    '真空度 + 溅射时间 + 在线测厚', 230, 80, '草稿', now(), now(), 0),
(203, 2, '030', '调阻',   '加工', 3, '激光调阻机',   '调阻工装',   '镀膜瓷棒',                 '阻值合格瓷棒', '阻值精度',    '激光刻槽 + 首件检验',          420, 80, '草稿', now(), now(), 0),
(204, 2, '040', '点焊',   '加工', 4, '自动点焊机',   '焊接夹具',   '调阻后瓷棒、引线帽',       '焊接半成品',   '引线拉力',    '焊接参数监控',                 610, 80, '草稿', now(), now(), 0),
(205, 2, '045', '拉力抽检', '检验', 5, '拉力试验机', '',           '焊接半成品',               '拉力检验记录', '引线拉力',    '每批抽样 5 只，≥30N',          610, 200, '草稿', now(), now(), 0),
(206, 2, '050', '涂装',   '加工', 6, '涂装线',       '喷涂治具',   '焊接半成品',               '涂装半成品',   '涂层厚度',    '喷涂参数 + 外观检验',          800, 80, '草稿', now(), now(), 0),
(207, 2, '060', '终检',   '检验', 7, '综合测试台',   '',           '涂装半成品',               '合格成品',     '阻值/耐压',   '100% 电性能测试',              990, 80, '草稿', now(), now(), 0),
(208, 2, '070', '入库',   '暂存', 8, '',             '',           '合格成品',                 '成品库存',     '',            '按批次标识入库',               1180, 80, '草稿', now(), now(), 0);

INSERT INTO biz_step_link (id, flow_id, source_step_id, target_step_id, label, created_at, updated_at, deleted) VALUES
(1001, 2, 201, 202, '', now(), now(), 0),
(1002, 2, 202, 203, '', now(), now(), 0),
(1003, 2, 203, 204, '', now(), now(), 0),
(1004, 2, 204, 205, '', now(), now(), 0),
(1005, 2, 205, 206, '', now(), now(), 0),
(1006, 2, 206, 207, '', now(), now(), 0),
(1007, 2, 207, 208, '', now(), now(), 0);

-- 产品结构树：系统 → 子系统 → 零件 / 特性
INSERT INTO biz_product_node (id, project_id, parent_id, node_type, code, name, seq, spec, material, qty, is_special, special_symbol, remark, created_at, updated_at, deleted) VALUES
(301, 1, NULL, '系统',   'RJ-1/4W',   '金属膜电阻器 RJ 系列', 1, '1/4W，10Ω~1MΩ', '',        1,    0, '',   '产品总成', now(), now(), 0),
(302, 1, 301,  '子系统', 'SS-CORE',   '电阻芯体',             1, '承载电阻体，决定阻值', '',  1,    0, '',   '',         now(), now(), 0),
(303, 1, 302,  '零件',   'PT-CERAMIC','白瓷棒',               1, 'φ3.2×9.0mm', '高铝陶瓷',  1,    0, '',   '机械支撑与绝缘载体', now(), now(), 0),
(304, 1, 302,  '零件',   'PT-FILM',   '电阻膜层',             2, '方阻 50Ω/□',  '镍铬合金',  1,    0, '',   '形成电阻体', now(), now(), 0),
(305, 1, 302,  '零件',   'PT-GROOVE', '螺旋槽',               3, '调阻精度 ±0.5%', '',      1,    0, '',   '激光调阻刻槽', now(), now(), 0),
(306, 1, 302,  '特性',   'CH-R',      '阻值精度',             4, '±1%',          '',        NULL, 1, 'CC', '关键特性', now(), now(), 0),
(307, 1, 301,  '子系统', 'SS-PROT',   '保护层',               2, '隔离环境，保证耐压', '',  1,    0, '',   '',         now(), now(), 0),
(308, 1, 307,  '零件',   'PT-VARNISH','清漆涂层',             1, '层间绝缘与防潮', '环氧清漆', 1,  0, '',   '',         now(), now(), 0),
(309, 1, 307,  '零件',   'PT-BUFFER', '缓冲层',               2, '吸收热应力与机械应力', '', 1,  0, '',   '',         now(), now(), 0),
(310, 1, 307,  '零件',   'PT-MOLD',   '塑封层',               3, '机械保护与环境隔离', '环氧塑封料', 1, 0, '', '',   now(), now(), 0),
(311, 1, 301,  '子系统', 'SS-LEAD',   '引出端',               3, '实现电气连接与机械固定', '', 1, 0, '', '',      now(), now(), 0),
(312, 1, 311,  '零件',   'PT-CAP',    '引线帽',               1, '镀锡铜帽',     '镀锡铜',    2,    0, '',   '',         now(), now(), 0),
(313, 1, 311,  '特性',   'CH-V',      '耐压',                 2, '≥500V AC',     '',        NULL, 1, 'SC', '安全特性', now(), now(), 0),
(314, 1, 311,  '特性',   'CH-PULL',   '引线拉力',             3, '≥30N',         '',        NULL, 0, '',   '',         now(), now(), 0);
