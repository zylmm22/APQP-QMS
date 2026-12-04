-- 同一流程图内工序号唯一：并发创建时仅靠“先查后插”会漏。
-- 唯一索引包含逻辑删除行（H2 不支持部分索引），所以先把历史重复行改名再加索引。
UPDATE biz_process_step
SET step_no = step_no || '-DUP-' || id
WHERE id IN (
    SELECT id FROM (
        SELECT id,
               ROW_NUMBER() OVER (PARTITION BY flow_id, step_no ORDER BY deleted, id) AS rn
        FROM biz_process_step
    ) ranked
    WHERE rn > 1
);

CREATE UNIQUE INDEX uq_biz_process_step_no ON biz_process_step (flow_id, step_no);
