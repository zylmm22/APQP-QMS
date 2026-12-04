-- FMEA 表单拆分：结构、功能分类、分析节点上下文与特性库。
ALTER TABLE fmea_structure ADD COLUMN function_category VARCHAR(64);
ALTER TABLE fmea_structure ADD COLUMN work_element_category VARCHAR(32);
ALTER TABLE fmea_row ADD COLUMN impact_scope VARCHAR(64);
ALTER TABLE fmea_row ADD COLUMN cause_category VARCHAR(32);

CREATE TABLE fmea_characteristic_library (
    id BIGINT NOT NULL PRIMARY KEY,
    scope_type VARCHAR(16) NOT NULL,
    code VARCHAR(64),
    description VARCHAR(1000) NOT NULL,
    category VARCHAR(64),
    technical_requirement VARCHAR(1000),
    special_symbol VARCHAR(32),
    source_project_id BIGINT,
    enabled INTEGER DEFAULT 1,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    deleted INTEGER DEFAULT 0
);
CREATE INDEX idx_fmea_char_library_scope
    ON fmea_characteristic_library (scope_type, deleted);

CREATE TABLE fmea_characteristic (
    id BIGINT NOT NULL PRIMARY KEY,
    fmea_id BIGINT NOT NULL,
    structure_id BIGINT NOT NULL,
    library_id BIGINT,
    code VARCHAR(64),
    description VARCHAR(1000) NOT NULL,
    category VARCHAR(64),
    technical_requirement VARCHAR(1000),
    special_symbol VARCHAR(32),
    seq INTEGER DEFAULT 0,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    deleted INTEGER DEFAULT 0
);
CREATE INDEX idx_fmea_characteristic_structure
    ON fmea_characteristic (structure_id, seq);

-- 只保留少量通用种子，避免把客户/项目专属要求误当成公共库数据。
INSERT INTO fmea_characteristic_library
    (id, scope_type, code, description, category, technical_requirement, special_symbol, enabled)
SELECT 39001, 'PRODUCT', 'L-PROD-001', '产品尺寸符合图纸要求', '产品特性', '按产品图纸及公差要求', NULL, 1
WHERE NOT EXISTS (SELECT 1 FROM fmea_characteristic_library WHERE id = 39001);
INSERT INTO fmea_characteristic_library
    (id, scope_type, code, description, category, technical_requirement, special_symbol, enabled)
SELECT 39002, 'PRODUCT', 'L-PROD-002', '外观无裂纹、划伤及污染', '一般特性', '目视检查，表面完整清洁', NULL, 1
WHERE NOT EXISTS (SELECT 1 FROM fmea_characteristic_library WHERE id = 39002);
INSERT INTO fmea_characteristic_library
    (id, scope_type, code, description, category, technical_requirement, special_symbol, enabled)
SELECT 39003, 'PROCESS', 'L-PROC-001', '过程参数处于受控范围', '过程特性', '按控制计划规定范围执行', NULL, 1
WHERE NOT EXISTS (SELECT 1 FROM fmea_characteristic_library WHERE id = 39003);
INSERT INTO fmea_characteristic_library
    (id, scope_type, code, description, category, technical_requirement, special_symbol, enabled)
SELECT 39004, 'PROCESS', 'L-PROC-002', '首件确认合格', '过程特性', '每批/换型后首件确认', NULL, 1
WHERE NOT EXISTS (SELECT 1 FROM fmea_characteristic_library WHERE id = 39004);
