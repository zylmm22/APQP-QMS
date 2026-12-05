-- 产品结构图从 DFMEA 独立截图移到项目级产品结构树；DFMEA 通过来源键引用。
CREATE TABLE biz_product_structure_image (
    id          BIGINT NOT NULL PRIMARY KEY,
    project_id  BIGINT NOT NULL,
    image_data  TEXT,
    image_width INTEGER,
    image_height INTEGER,
    created_at  TIMESTAMP,
    updated_at  TIMESTAMP,
    deleted     INTEGER DEFAULT 0
);
CREATE UNIQUE INDEX uq_product_structure_image_project ON biz_product_structure_image (project_id);

ALTER TABLE fmea_structure ADD COLUMN product_node_id BIGINT;
