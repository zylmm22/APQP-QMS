-- S=7-8、O=4-5、D=1-4 按 AIAG-VDA AP 表应为 High。
-- 兼容已启动并写入过 1000 格矩阵的存量数据库。
UPDATE ap_matrix
SET ap = 'H'
WHERE s BETWEEN 7 AND 8
  AND o BETWEEN 4 AND 5
  AND d BETWEEN 1 AND 4;
