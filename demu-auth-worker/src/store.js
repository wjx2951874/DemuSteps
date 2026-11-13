// DemuAccount (Demu 账户) Worker - D1 users 表访问
// 表结构（migration 0001/0003）：
//   id INTEGER PK AUTOINCREMENT
//   email TEXT UNIQUE NOT NULL
//   username TEXT UNIQUE（4-16 位小写字母/数字/下划线，注册后不可改）
//   password_hash TEXT NOT NULL
//   nickname TEXT（可重复、可改，纯展示）
//   avatar TEXT（data URL，用户自定义头像，migration 0005）
//   email_verified INTEGER DEFAULT 0
//   is_admin INTEGER DEFAULT 0
//   status TEXT DEFAULT 'active'
//   token_version INTEGER DEFAULT 1（重置密码 +1，旧 JWT 立即失效）
//   created_at TEXT

function rowToUser(row) {
  if (!row) return null;
  return {
    id: row.id,
    email: row.email,
    username: row.username,
    password_hash: row.password_hash,
    nickname: row.nickname,
    avatar: row.avatar || null,
    email_verified: !!row.email_verified,
    is_admin: !!row.is_admin,
    status: row.status,
    token_version: row.token_version || 1,
    created_at: row.created_at,
  };
}

export async function getUserByEmail(env, email) {
  const row = await env.DB.prepare("SELECT * FROM users WHERE email = ?").bind(email).first();
  return rowToUser(row);
}

export async function getUserByUsername(env, username) {
  const row = await env.DB.prepare("SELECT * FROM users WHERE username = ?").bind(username).first();
  return rowToUser(row);
}

export async function getUserById(env, id) {
  const row = await env.DB.prepare("SELECT * FROM users WHERE id = ?").bind(id).first();
  return rowToUser(row);
}

export async function createUser(env, u) {
  const res = await env.DB.prepare(
    `INSERT INTO users (email, username, password_hash, nickname, email_verified, is_admin, status, token_version, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?)`
  )
    .bind(
      u.email,
      u.username,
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

export async function updatePasswordHash(env, userId, passwordHash) {
  await env.DB.prepare("UPDATE users SET password_hash = ? WHERE id = ?")
    .bind(passwordHash, userId)
    .run();
}

export async function updateAvatar(env, userId, avatar) {
  await env.DB.prepare("UPDATE users SET avatar = ? WHERE id = ?")
    .bind(avatar, userId)
    .run();
}

export async function updateNickname(env, userId, nickname) {
  await env.DB.prepare("UPDATE users SET nickname = ? WHERE id = ?")
    .bind(nickname, userId)
    .run();
}

// 重置密码后会话版本 +1：旧 JWT 内的 v 与库内版本不一致，me 校验直接拒绝
export async function bumpTokenVersion(env, userId) {
  await env.DB.prepare("UPDATE users SET token_version = token_version + 1 WHERE id = ?")
    .bind(userId)
    .run();
}
