// DemuAccount (Demu 账户) Worker - 安全模块：PBKDF2 密码哈希 / JWT / 脱敏
// 与 demu-auth (Python, demu_auth/security.py) 算法兼容：
//   - PBKDF2-HMAC-SHA256，存储格式 pbkdf2$<iterations>$<b64 salt>$<b64 digest>
//   - JWT HS256, payload {"iss":"demu-auth","sub":"<user_id>","name":...,"iat":...,"exp":now+7d}
//
// 平台说明：Cloudflare Workers WebCrypto 将 PBKDF2 迭代数上限限制在 100000
// （>100000 会抛 NotSupportedError）。因此：
//   - 新哈希：WebCrypto PBKDF2，100000 迭代（格式串如实记录 100000）；
//   - 验证：按哈希串里的迭代数分发；≤100000 走 WebCrypto 快速路径，
//     >100000（Python 侧 120000 旧哈希）走手工 HMAC-SHA256 回退，旧库可直接迁移、无需重设密码。
// 纯 Web Crypto + 手写 PBKDF2，无第三方运行时依赖。

const enc = new TextEncoder();
const dec = new TextDecoder();

export const JWT_EXPIRE_MINUTES = 10080; // 7 天
export const WORKER_PBKDF2_ITERATIONS = 100000; // Workers WebCrypto 允许上限
const MAX_WEBCRYPTO_ITERATIONS = 100000;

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

const concat = (...arrs) => {
  const total = arrs.reduce((a, x) => a + x.length, 0);
  const out = new Uint8Array(total);
  let offset = 0;
  for (const a of arrs) {
    out.set(a, offset);
    offset += a.length;
  }
  return out;
};

// ---------- PBKDF2 快速路径（WebCrypto，迭代数受平台限制） ----------
async function pbkdf2WebCrypto(password, salt, iterations) {
  const keyMaterial = await crypto.subtle.importKey("raw", enc.encode(password), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits({ name: "PBKDF2", hash: "SHA-256", salt, iterations }, keyMaterial, 256);
  return new Uint8Array(bits);
}

// ---------- PBKDF2 手工回退（>100000 旧哈希兼容；仅 32 字节输出 = 单块 F） ----------
async function hmacSha256(keyBytes, msgBytes) {
  const key = await crypto.subtle.importKey("raw", keyBytes, { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("HMAC", key, msgBytes);
  return new Uint8Array(sig);
}

async function pbkdf2Manual(password, salt, iterations) {
  const P = enc.encode(password);
  const hLen = 32;
  const blockIndex = new Uint8Array([0, 0, 0, 1]); // dkLen=32 → 仅第 1 块
  let U = await hmacSha256(P, concat(salt, blockIndex));
  const T = U.slice();
  for (let j = 1; j < iterations; j++) {
    U = await hmacSha256(P, U);
    for (let k = 0; k < hLen; k++) T[k] ^= U[k];
  }
  return T;
}

// ---------- 密码哈希 / 校验 ----------
export async function hashPassword(password) {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const digest = await pbkdf2WebCrypto(password, salt, WORKER_PBKDF2_ITERATIONS);
  return `pbkdf2$${WORKER_PBKDF2_ITERATIONS}$${b64encode(salt)}$${b64encode(digest)}`;
}

function timingSafeEqual(a, b) {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

export async function verifyPassword(password, stored) {
  try {
    const parts = stored.split("$");
    if (parts.length !== 4 || parts[0] !== "pbkdf2") return false;
    const iterations = parseInt(parts[1], 10);
    if (!Number.isInteger(iterations) || iterations <= 0) return false;
    const salt = b64decode(parts[2]);
    const digest =
      iterations <= MAX_WEBCRYPTO_ITERATIONS
        ? await pbkdf2WebCrypto(password, salt, iterations)
        : await pbkdf2Manual(password, salt, iterations);
    return timingSafeEqual(b64encode(digest), parts[3]);
  } catch {
    return false;
  }
}

// ---------- JWT（跨项目可信：所有 Demu 服务共享 DEMU_JWT_SECRET） ----------
// payload 带 v（token_version）：重置密码后库内版本 +1，旧 token 的 v 对不上即强制失效。
async function hmacSha256Token(secret, data) {
  const key = await crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("HMAC", key, enc.encode(data));
  return new Uint8Array(sig);
}

export async function createToken(userId, nickname, secret, expireMinutes = JWT_EXPIRE_MINUTES, version = 1) {
  const now = Math.floor(Date.now() / 1000);
  const payload = {
    iss: "demu-auth",
    sub: String(userId),
    name: nickname || "",
    v: version,
    iat: now,
    exp: now + expireMinutes * 60,
  };
  const header = { alg: "HS256", typ: "JWT" };
  const data = `${b64url(enc.encode(JSON.stringify(header)))}.${b64url(enc.encode(JSON.stringify(payload)))}`;
  const sig = b64url(await hmacSha256Token(secret, data));
  return `${data}.${sig}`;
}

export async function decodeToken(token, secret) {
  try {
    const parts = token.split(".");
    if (parts.length !== 3) return null;
    const data = `${parts[0]}.${parts[1]}`;
    const sig = b64urlDecode(parts[2]);
    const expected = await hmacSha256Token(secret, data);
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
