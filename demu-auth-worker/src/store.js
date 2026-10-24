// DemuAccount (Demu 账户) Worker - D1 users 表访问
// 表结构严格照 demu_auth/models.py（users 表）：
//   id INTEGER PK AUTOINCREMENT
//   email VARCHAR(128) UNIQUE NOT NULL
//   password_hash VARCHAR(256) NOT NULL
//   nickname VARCHAR(64) NULL
//   email_verified BOOLEAN DEFAULT 0
//   is_admin BOOLEAN DEFAULT 0
//   status VARCHAR(16) DEFAULT 'active'
//   created_at DATETIME（D1 存 ISO-8601 文本）

function rowToUser(row) {
  if (!row) return null;
  return {
    id: row.id,
    email: row.email,
    password_hash: row.password_hash,
    nickname: row.nickname,
    email_verified: !!row.email_verified,
    is_admin: !!row.is_admin,
    status: row.status,
    created_at: row.created_at,
  };
}

export async function getUserByEmail(env, email) {
  const row = await env.DB.prepare("SELECT * FROM users WHERE email = ?").bind(email).first();
  return rowToUser(row);
}

export async function getUserById(env, id) {
  const row = await env.DB.prepare("SELECT * FROM users WHERE id = ?").bind(id).first();
  return rowToUser(row);
}

export async function createUser(env, u) {
  const res = await env.DB.prepare(
    `INSERT INTO users (email, password_hash, nickname, email_verified, is_admin, status, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?)`
  )
    .bind(
      u.email,
      u.password_hash,
      u.nickname,
      u.email_verified ? 1 : 0,
      u.is_admin ? 1 : 0,
      u.status,
      u.created_at
    )
    .run();
  return Number(res.meta.last_row_id);
}
