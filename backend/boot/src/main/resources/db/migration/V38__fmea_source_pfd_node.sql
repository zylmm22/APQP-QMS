-- PFMEA 工序同时记录来源流程图和来源 PFD 节点，避免跨流程图误匹配、误删除。
ALTER TABLE fmea_structure ADD COLUMN source_pfd_node_id BIGINT;
UPDATE fmea_structure
SET source_pfd_node_id = step_id
WHERE step_id IS NOT NULL
  AND source_pfd_node_id IS NULL;
CREATE INDEX idx_fmea_structure_source_pfd_node
    ON fmea_structure (source_pfd_id, source_pfd_node_id);
