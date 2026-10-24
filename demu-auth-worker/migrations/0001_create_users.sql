-- DemuAccount (Demu 账户) - D1 users 表
-- 表结构严格照 demu_auth/models.py（User 模型）
CREATE TABLE IF NOT EXISTS users (
  id             INTEGER PRIMARY KEY AUTOINCREMENT,
  email          TEXT NOT NULL UNIQUE,
  password_hash  TEXT NOT NULL,
  nickname       TEXT,
  email_verified INTEGER NOT NULL DEFAULT 0,
  is_admin       INTEGER NOT NULL DEFAULT 0,
  status         TEXT NOT NULL DEFAULT 'active',
  created_at     TEXT
);

CREATE INDEX IF NOT EXISTS idx_users_email ON users (email);
