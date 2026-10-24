-- DemuAccount - 注册验证码共享存储
-- 替代 Worker isolate 内存：Cloudflare 请求会落到不同 isolate，内存记录不共享，必须落 D1。
-- 语义与原 demu_auth/verify.py 一致：600 秒有效、错 5 次作废、60 秒间隔、每日 10 封。
CREATE TABLE IF NOT EXISTS verify_codes (
  email         TEXT PRIMARY KEY,
  code          TEXT NOT NULL,
  expires_at    INTEGER NOT NULL,   -- unix 秒
  attempts      INTEGER NOT NULL DEFAULT 0,
  last_sent_at  INTEGER NOT NULL,
  sent_date     TEXT NOT NULL,
  daily_count   INTEGER NOT NULL DEFAULT 0
);
