-- 交付物查看权限：把 doc.view 作为可分配的粗粒度权限点。
-- 已持有粗粒度编制/审批的角色一并获得查看权，保证升级后老角色行为不变
-- （能改或能批一份表的人，本来就必须能看到它；详情/导出接口新增 requireView 后不能把人挡在门外）。
INSERT INTO sys_role_permission (role_id, permission)
SELECT DISTINCT role_id, 'doc.view'
FROM sys_role_permission
WHERE permission IN ('doc.edit', 'doc.approve')
  AND NOT EXISTS (
    SELECT 1 FROM sys_role_permission existing
    WHERE existing.role_id = sys_role_permission.role_id
      AND existing.permission = 'doc.view'
  );

-- 单份交付物权限同理：doc.<编号>.edit / .approve 已隐式包含查看，
-- 这里不再单独补 doc.<编号>.view（判定代码里已按「编辑或审批即视为可查看」处理），
-- 避免一次性写入数百条冗余授权。
