-- 连续登录失败锁定：失败计数 + 锁定截止时间。
-- H2 与 PostgreSQL 均支持 ALTER TABLE ... ADD COLUMN。
ALTER TABLE sys_user ADD COLUMN login_fail_count INTEGER DEFAULT 0;
ALTER TABLE sys_user ADD COLUMN login_locked_until TIMESTAMP;
