-- ============================================================
-- V25 平面布置图 / 产品结构树改用专用权限点
--
-- 背景：这两块业务数据原来复用了 dict.edit（「基础数据/字典维护」），
-- 语义不匹配：文控/标准化角色能改 BOM 却改不了 PFD，权限配置读起来也对不上。
--
-- 新权限点：
--   floor.edit  平面布置图 · 编辑
--   bom.edit    产品结构树 · 编辑
--
-- 兼容：凡当前持有 dict.edit 的角色，一并授予这两个新点。
-- 这样升级后没有任何角色的能力发生变化；之后再按实际职责收窄。
-- ============================================================

INSERT INTO sys_role_permission (role_id, permission)
SELECT DISTINCT role_id, 'floor.edit'
FROM sys_role_permission
WHERE permission = 'dict.edit'
  AND NOT EXISTS (
    SELECT 1 FROM sys_role_permission existing
    WHERE existing.role_id = sys_role_permission.role_id
      AND existing.permission = 'floor.edit'
  );

INSERT INTO sys_role_permission (role_id, permission)
SELECT DISTINCT role_id, 'bom.edit'
FROM sys_role_permission
WHERE permission = 'dict.edit'
  AND NOT EXISTS (
    SELECT 1 FROM sys_role_permission existing
    WHERE existing.role_id = sys_role_permission.role_id
      AND existing.permission = 'bom.edit'
  );
