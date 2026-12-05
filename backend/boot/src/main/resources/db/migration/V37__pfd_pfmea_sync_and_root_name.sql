-- PFMEA 映射必须识别来源流程图，才能跨 PFD 版本做增量同步而不是重复追加。
ALTER TABLE fmea_structure ADD COLUMN source_pfd_id BIGINT;
CREATE INDEX idx_fmea_structure_source_pfd ON fmea_structure (source_pfd_id);

-- 历史通用流程图名称补上产品前缀。
UPDATE biz_process_flow f
SET name = (
    SELECT COALESCE(NULLIF(TRIM(p.product_name), ''), p.name)
           || CASE WHEN f.pfd_mode = 'INITIAL' THEN '初始过程图' ELSE '过程流程图' END
    FROM apqp_project p
    WHERE p.id = f.project_id
)
WHERE f.name IN ('过程流程图', '初始流程图', '初始过程图')
  AND EXISTS (SELECT 1 FROM apqp_project p WHERE p.id = f.project_id);

UPDATE fmea_structure s
SET source_pfd_id = (
    SELECT p.flow_id
    FROM biz_process_step p
    WHERE p.id = s.step_id
)
WHERE s.step_id IS NOT NULL
  AND s.source_pfd_id IS NULL;

-- 历史 PFMEA 根节点若仍使用通用名称，立即改为项目真实产品名。
UPDATE fmea_structure s
SET name = (
    SELECT COALESCE(NULLIF(TRIM(p.product_name), ''), p.name)
    FROM fmea_header h
    JOIN apqp_project p ON p.id = h.project_id
    WHERE h.id = s.fmea_id
)
WHERE s.parent_id IS NULL
  AND s.node_type = '过程项'
  AND s.name IN ('过程流程图', '初始流程图', '初始过程图')
  AND EXISTS (
      SELECT 1
      FROM fmea_header h
      JOIN apqp_project p ON p.id = h.project_id
      WHERE h.id = s.fmea_id
  );
