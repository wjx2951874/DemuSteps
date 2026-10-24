// DemuAccount (Demu 账户) Worker - 安全模块：PBKDF2 密码哈希 / JWT / 脱敏
// 与 demu-auth (Python, demu_auth/security.py) 逐字兼容：
//   - password_hash 格式 pbkdf2$120000$<b64 salt>$<b64 digest>（旧库数据可直接迁移）
//   - JWT HS256, payload {"iss":"demu-auth","sub":"<user_id>","name":...,"iat":...,"exp":now+7d}
// 纯 Web Crypto 实现，无任何第三方依赖。

const enc = new TextEncoder();
const dec = new TextDecoder();

export const PBKDF2_ITERATIONS = 120000;
export const JWT_EXPIRE_MINUTES = 10080; // 7 天

const b64encode = (bytes) => {
  let bin = "";
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin);
};
const b64decode = (s) => {
  const bin = atob(s);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
};
const b64url = (s) => b64encode(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const b64urlDecode = (s) => {
  const padded = s.replace(/-/g, "+").replace(/_/g, "/") + "=".repeat((4 - (s.length % 4)) % 4);
  return b64decode(padded);
};

async function pbkdf2Sha256(password, salt, iterations) {
  const keyMaterial = await crypto.subtle.importKey("raw", enc.encode(password), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits({ name: "PBKDF2", hash: "SHA-256", salt, iterations }, keyMaterial, 256);
  return new Uint8Array(bits);
}

function timingSafeEqual(a, b) {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

export async function hashPassword(password) {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const digest = await pbkdf2Sha256(password, salt, PBKDF2_ITERATIONS);
  return `pbkdf2$${PBKDF2_ITERATIONS}$${b64encode(salt)}$${b64encode(digest)}`;
}

export async function verifyPassword(password, stored) {
  try {
    const parts = stored.split("$");
    if (parts.length !== 4 || parts[0] !== "pbkdf2") return false;
    const iterations = parseInt(parts[1], 10);
    if (!Number.isInteger(iterations) || iterations <= 0) return false;
    const digest = await pbkdf2Sha256(password, b64decode(parts[2]), iterations);
    return timingSafeEqual(b64encode(digest), parts[3]);
  } catch {
    return false;
  }
}

async function hmacSha256(secret, data) {
  const key = await crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("HMAC", key, enc.encode(data));
  return new Uint8Array(sig);
}

export async function createToken(userId, nickname, secret, expireMinutes = JWT_EXPIRE_MINUTES) {
  const now = Math.floor(Date.now() / 1000);
  const payload = {
    iss: "demu-auth",
    sub: String(userId),
    name: nickname || "",
    iat: now,
    exp: now + expireMinutes * 60,
  };
  const header = { alg: "HS256", typ: "JWT" };
  const data = `${b64url(enc.encode(JSON.stringify(header)))}.${b64url(enc.encode(JSON.stringify(payload)))}`;
  const sig = b64url(await hmacSha256(secret, data));
  return `${data}.${sig}`;
}

export async function decodeToken(token, secret) {
  try {
    const parts = token.split(".");
    if (parts.length !== 3) return null;
    const data = `${parts[0]}.${parts[1]}`;
    const sig = b64urlDecode(parts[2]);
    const expected = await hmacSha256(secret, data);
    if (!timingSafeEqual(String.fromCharCode(...sig), String.fromCharCode(...expected))) return null;
    const payload = JSON.parse(dec.decode(b64urlDecode(parts[1])));
    const now = Math.floor(Date.now() / 1000);
    if (typeof payload.exp !== "number" || payload.exp <= now) return null;
    return payload;
  } catch {
    return null;
  }
}

// 账号脱敏展示：123****456@qq.com / 138****8000
export function maskAccount(account) {
  if (!account) return "";
  if (account.includes("@")) {
    const [local, domain] = account.split("@", 2);
    let masked;
    if (local.length <= 4) masked = local[0] + "*".repeat(local.length - 1);
    else masked = local.slice(0, 2) + "*".repeat(local.length - 4) + local.slice(-2);
    return `${masked}@${domain}`;
  }
  if (account.length <= 6) return account[0] + "***" + account[account.length - 1];
  return account.slice(0, 3) + "****" + account.slice(-4);
}
