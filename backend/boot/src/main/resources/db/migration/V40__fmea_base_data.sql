-- 本地基础数据：主数据、知识库、字典库、标签库共用一张分类数据表。
ALTER TABLE fmea_characteristic_library ADD COLUMN created_by VARCHAR(64);
CREATE INDEX idx_fmea_char_library_category
    ON fmea_characteristic_library (scope_type, category, deleted);

CREATE TABLE fmea_base_data_item (
    id BIGINT NOT NULL PRIMARY KEY,
    data_type VARCHAR(32) NOT NULL,
    parent_id BIGINT,
    code VARCHAR(64),
    name VARCHAR(255) NOT NULL,
    description VARCHAR(2000),
    category VARCHAR(128),
    sub_category VARCHAR(128),
    tags VARCHAR(500),
    color VARCHAR(16),
    sort_order INTEGER DEFAULT 0,
    system_locked INTEGER DEFAULT 0,
    created_by VARCHAR(64),
    enabled INTEGER DEFAULT 1,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    deleted INTEGER DEFAULT 0
);
CREATE INDEX idx_fmea_base_data_type_parent
    ON fmea_base_data_item (data_type, parent_id, deleted);
CREATE INDEX idx_fmea_base_data_code
    ON fmea_base_data_item (data_type, code, deleted);

INSERT INTO fmea_base_data_item
    (id, data_type, name, description, sort_order, system_locked, created_by, enabled, created_at, updated_at, deleted)
VALUES
    (40001, 'DICT_CATEGORY', '界面分类', '产品界面分类', 10, 1, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (40002, 'DICT_CATEGORY', '要素分类', '人、机、料、法、环', 20, 1, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (40003, 'DICT_CATEGORY', '功能类别', '产品、界面、过程功能类别', 30, 1, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (40004, 'DICT_CATEGORY', '特性类别', '产品与过程特性类别', 40, 1, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (40005, 'DICT_CATEGORY', '失效类别', 'FM / FE / FC', 50, 1, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (40006, 'DICT_CATEGORY', '措施类别', '预防与探测措施', 60, 1, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (40007, 'DICT_CATEGORY', '优化状态', '优化措施状态', 70, 1, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (40008, 'DICT_CATEGORY', '产品层级', '系统、子系统、零部件', 80, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (40009, 'DICT_CATEGORY', '工艺', '工艺分类', 90, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (40010, 'DICT_CATEGORY', '功能分类', '功能细分分类', 100, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (40011, 'DICT_CATEGORY', '失效分类', '失效细分分类', 110, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (40012, 'DICT_CATEGORY', '后果分类(PFMEA)', '失效后果影响范围', 120, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (40013, 'DICT_CATEGORY', '失效类型', '失效模式类型', 130, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0);

INSERT INTO fmea_base_data_item
    (id, data_type, parent_id, name, sort_order, system_locked, created_by, enabled, created_at, updated_at, deleted)
VALUES
    (41001, 'DICT_ITEM', 40008, '系统', 10, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41002, 'DICT_ITEM', 40008, '子系统', 20, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41003, 'DICT_ITEM', 40008, '零部件', 30, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41011, 'DICT_ITEM', 40002, '人', 10, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41012, 'DICT_ITEM', 40002, '机', 20, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41013, 'DICT_ITEM', 40002, '料', 30, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41014, 'DICT_ITEM', 40002, '法', 40, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41015, 'DICT_ITEM', 40002, '环', 50, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41021, 'DICT_ITEM', 40003, '产品功能', 10, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41022, 'DICT_ITEM', 40003, '界面功能', 20, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41023, 'DICT_ITEM', 40003, '过程功能', 30, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41024, 'DICT_ITEM', 40003, '主要功能', 40, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41025, 'DICT_ITEM', 40003, '辅助功能', 50, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41026, 'DICT_ITEM', 40003, '安全功能', 60, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41031, 'DICT_ITEM', 40004, '产品特性', 10, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41032, 'DICT_ITEM', 40004, '过程特性', 20, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41033, 'DICT_ITEM', 40004, '特殊特性', 30, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41034, 'DICT_ITEM', 40004, 'KPC', 40, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41035, 'DICT_ITEM', 40004, 'KCC', 50, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41041, 'DICT_ITEM', 40005, 'FM', 10, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41042, 'DICT_ITEM', 40005, 'FE', 20, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41043, 'DICT_ITEM', 40005, 'FC', 30, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41051, 'DICT_ITEM', 40006, 'PC', 10, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41052, 'DICT_ITEM', 40006, 'DC', 20, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41061, 'DICT_ITEM', 40007, '未开始', 10, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41062, 'DICT_ITEM', 40007, '进行中', 20, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41063, 'DICT_ITEM', 40007, '已完成', 30, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41064, 'DICT_ITEM', 40007, '已取消', 40, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41071, 'DICT_ITEM', 40012, '本厂', 10, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41072, 'DICT_ITEM', 40012, '下工序', 20, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (41073, 'DICT_ITEM', 40012, '最终用户', 30, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0);

INSERT INTO fmea_base_data_item
    (id, data_type, name, description, color, sort_order, system_locked, created_by, enabled, created_at, updated_at, deleted)
VALUES
    (42001, 'TAG_CATEGORY', '产品类别', '产品标签分类', '#409EFF', 10, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (42002, 'TAG_CATEGORY', '措施分类', '措施标签分类', '#67C23A', 20, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (42003, 'TAG_CATEGORY', '客户', '客户标签分类', '#E6A23C', 30, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (42004, 'TAG_CATEGORY', '平台', '平台标签分类', '#909399', 40, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0),
    (42005, 'TAG_CATEGORY', '其他', '其他标签分类', '#8B5CF6', 50, 0, 'system', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0);
