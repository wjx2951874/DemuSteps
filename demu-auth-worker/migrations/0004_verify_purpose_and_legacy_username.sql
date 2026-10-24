-- 0004：验证码按用途隔离（register / reset）；存量账号 id=5 用户名固定为 sun2951874
-- verify_codes.purpose：注册码不能用于重置密码，反之亦然，避免验证码跨场景复用。
ALTER TABLE verify_codes ADD COLUMN purpose TEXT NOT NULL DEFAULT 'register';

-- 用户名功能上线前注册的存量账号：一次性回填自选用户名 sun2951874（此后不可修改）
UPDATE users SET username = 'sun2951874' WHERE id = 5 AND username IS NOT NULL;
