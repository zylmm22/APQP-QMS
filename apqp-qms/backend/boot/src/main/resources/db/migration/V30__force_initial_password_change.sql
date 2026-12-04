-- 初始管理员强制改密标记：新装/升级后首次登录不能直接进入业务页面。
ALTER TABLE sys_user ADD COLUMN must_change_password INTEGER NOT NULL DEFAULT 0;
