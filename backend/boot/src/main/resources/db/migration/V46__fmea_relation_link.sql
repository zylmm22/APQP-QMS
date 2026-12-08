-- FMEA 关系树显式关联：功能网（结构功能）与失效网（FM ↔ 上级 FE / 下级 FC）。
-- source/target 的实体类型由 link_kind 决定：
--   FUNCTION → STRUCTURE ↔ STRUCTURE（功能身份 = 结构节点的 function_desc）
--   FAILURE  → ROW ↔ ROW（FM 身份 = 分析行；UP 目标取 fe_desc，DOWN 目标取 fm_desc）
-- direction 记录创建时目标相对聚焦对象的方位，供左右连接点判断；换焦点时按 source/target 自动翻转。
CREATE TABLE fmea_relation_link (
    id          BIGINT      NOT NULL PRIMARY KEY,
    fmea_id     BIGINT      NOT NULL,
    link_kind   VARCHAR(16) NOT NULL,
    source_type VARCHAR(16) NOT NULL,
    source_id   BIGINT      NOT NULL,
    target_type VARCHAR(16) NOT NULL,
    target_id   BIGINT      NOT NULL,
    direction   VARCHAR(8)  NOT NULL,
    seq         INTEGER     DEFAULT 0,
    created_at  TIMESTAMP,
    updated_at  TIMESTAMP,
    deleted     INTEGER     DEFAULT 0
);

-- 逻辑删除后允许同一对关系重新建立，唯一性由服务层在 deleted=0 范围内校验。
CREATE INDEX idx_fmea_relation_link_source ON fmea_relation_link (fmea_id, link_kind, source_id);
CREATE INDEX idx_fmea_relation_link_target ON fmea_relation_link (fmea_id, link_kind, target_id);
