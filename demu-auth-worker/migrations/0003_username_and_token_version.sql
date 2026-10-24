-- DemuAccount - 用户名唯一标识 + 会话版本号（重置密码后强制旧 token 失效）
-- username：注册后不可修改；4-16 位小写字母/数字/下划线，唯一。
-- token_version：每次重置密码 +1；JWT payload 内的 v 与库内版本不一致即视为旧会话，拒绝访问。

ALTER TABLE users ADD COLUMN username TEXT;
ALTER TABLE users ADD COLUMN token_version INTEGER NOT NULL DEFAULT 1;

CREATE UNIQUE INDEX IF NOT EXISTS idx_users_username ON users (username);

-- 回填存量账号（当前仅 id=5；用户名在 0004 中固定为 sun2951874，此处先给非空占位避免唯一索引冲突）
UPDATE users SET username = 'sun2951874' WHERE id = 5 AND username IS NULL;
