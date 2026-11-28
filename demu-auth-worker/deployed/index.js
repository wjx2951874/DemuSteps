var __defProp = Object.defineProperty;
var __name = (target, value) => __defProp(target, "name", { value, configurable: true });

// src/security.js
var enc = new TextEncoder();
var dec = new TextDecoder();
var JWT_EXPIRE_MINUTES = 10080;
var WORKER_PBKDF2_ITERATIONS = 1e5;
var MAX_WEBCRYPTO_ITERATIONS = 1e5;
var b64encode = /* @__PURE__ */ __name((bytes) => {
  let bin = "";
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin);
}, "b64encode");
var b64decode = /* @__PURE__ */ __name((s) => {
  const bin = atob(s);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}, "b64decode");
var b64url = /* @__PURE__ */ __name((s) => b64encode(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, ""), "b64url");
var b64urlDecode = /* @__PURE__ */ __name((s) => {
  const padded = s.replace(/-/g, "+").replace(/_/g, "/") + "=".repeat((4 - s.length % 4) % 4);
  return b64decode(padded);
}, "b64urlDecode");
var concat = /* @__PURE__ */ __name((...arrs) => {
  const total = arrs.reduce((a, x) => a + x.length, 0);
  const out = new Uint8Array(total);
  let offset = 0;
  for (const a of arrs) {
    out.set(a, offset);
    offset += a.length;
  }
  return out;
}, "concat");
async function pbkdf2WebCrypto(password, salt, iterations) {
  const keyMaterial = await crypto.subtle.importKey("raw", enc.encode(password), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits({ name: "PBKDF2", hash: "SHA-256", salt, iterations }, keyMaterial, 256);
  return new Uint8Array(bits);
}
__name(pbkdf2WebCrypto, "pbkdf2WebCrypto");
async function hmacSha256(keyBytes, msgBytes) {
  const key = await crypto.subtle.importKey("raw", keyBytes, { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("HMAC", key, msgBytes);
  return new Uint8Array(sig);
}
__name(hmacSha256, "hmacSha256");
async function pbkdf2Manual(password, salt, iterations) {
  const P = enc.encode(password);
  const hLen = 32;
  const blockIndex = new Uint8Array([0, 0, 0, 1]);
  let U = await hmacSha256(P, concat(salt, blockIndex));
  const T = U.slice();
  for (let j = 1; j < iterations; j++) {
    U = await hmacSha256(P, U);
    for (let k = 0; k < hLen; k++) T[k] ^= U[k];
  }
  return T;
}
__name(pbkdf2Manual, "pbkdf2Manual");
async function hashPassword(password) {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const digest = await pbkdf2WebCrypto(password, salt, WORKER_PBKDF2_ITERATIONS);
  return `pbkdf2$${WORKER_PBKDF2_ITERATIONS}$${b64encode(salt)}$${b64encode(digest)}`;
}
__name(hashPassword, "hashPassword");
function timingSafeEqual(a, b) {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}
__name(timingSafeEqual, "timingSafeEqual");
async function verifyPassword(password, stored) {
  try {
    const parts = stored.split("$");
    if (parts.length !== 4 || parts[0] !== "pbkdf2") return false;
    const iterations = parseInt(parts[1], 10);
    if (!Number.isInteger(iterations) || iterations <= 0) return false;
    const salt = b64decode(parts[2]);
    const digest = iterations <= MAX_WEBCRYPTO_ITERATIONS ? await pbkdf2WebCrypto(password, salt, iterations) : await pbkdf2Manual(password, salt, iterations);
    return timingSafeEqual(b64encode(digest), parts[3]);
  } catch {
    return false;
  }
}
__name(verifyPassword, "verifyPassword");
async function hmacSha256Token(secret, data) {
  const key = await crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("HMAC", key, enc.encode(data));
  return new Uint8Array(sig);
}
__name(hmacSha256Token, "hmacSha256Token");
async function createToken(userId, nickname, secret, expireMinutes = JWT_EXPIRE_MINUTES, version = 1) {
  const now = Math.floor(Date.now() / 1e3);
  const payload = {
    iss: "demu-auth",
    sub: String(userId),
    name: nickname || "",
    v: version,
    iat: now,
    exp: now + expireMinutes * 60
  };
  const header = { alg: "HS256", typ: "JWT" };
  const data = `${b64url(enc.encode(JSON.stringify(header)))}.${b64url(enc.encode(JSON.stringify(payload)))}`;
  const sig = b64url(await hmacSha256Token(secret, data));
  return `${data}.${sig}`;
}
__name(createToken, "createToken");
async function decodeToken(token, secret) {
  try {
    const parts = token.split(".");
    if (parts.length !== 3) return null;
    const data = `${parts[0]}.${parts[1]}`;
    const sig = b64urlDecode(parts[2]);
    const expected = await hmacSha256Token(secret, data);
    if (!timingSafeEqual(String.fromCharCode(...sig), String.fromCharCode(...expected))) return null;
    const payload = JSON.parse(dec.decode(b64urlDecode(parts[1])));
    const now = Math.floor(Date.now() / 1e3);
    if (typeof payload.exp !== "number" || payload.exp <= now) return null;
    return payload;
  } catch {
    return null;
  }
}
__name(decodeToken, "decodeToken");

// src/verify.js
var VERIFY_CODE_TTL_SECONDS = 600;
var VERIFY_CODE_MAX_ATTEMPTS = 5;
var VERIFY_CODE_RESEND_INTERVAL = 60;
var VERIFY_CODE_DAILY_LIMIT = 10;
function today() {
  const d = /* @__PURE__ */ new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}
__name(today, "today");
async function getRow(env, email) {
  return env.DB.prepare("SELECT * FROM verify_codes WHERE email = ?").bind(email).first();
}
__name(getRow, "getRow");
async function canSend(env, email) {
  const now = Math.floor(Date.now() / 1e3);
  const row = await getRow(env, email);
  if (!row) return { ok: true, reason: null };
  if (now - row.last_sent_at < VERIFY_CODE_RESEND_INTERVAL) {
    const wait = Math.ceil(VERIFY_CODE_RESEND_INTERVAL - (now - row.last_sent_at));
    return { ok: false, reason: `\u53D1\u9001\u8FC7\u4E8E\u9891\u7E41\uFF0C\u8BF7 ${wait} \u79D2\u540E\u518D\u8BD5` };
  }
  if (row.sent_date === today() && row.daily_count >= VERIFY_CODE_DAILY_LIMIT) {
    return { ok: false, reason: "\u8BE5\u90AE\u7BB1\u4ECA\u65E5\u53D1\u9001\u6B21\u6570\u5DF2\u8FBE\u4E0A\u9650\uFF0C\u8BF7\u660E\u5929\u518D\u8BD5" };
  }
  return { ok: true, reason: null };
}
__name(canSend, "canSend");
async function issue(env, email, purpose = "register") {
  const code = String(Math.floor(1e5 + Math.random() * 9e5));
  const now = Math.floor(Date.now() / 1e3);
  const date = today();
  const row = await getRow(env, email);
  const dailyCount = row && row.sent_date === date ? row.daily_count + 1 : 1;
  await env.DB.prepare(
    `INSERT INTO verify_codes (email, code, expires_at, attempts, last_sent_at, sent_date, daily_count, purpose)
     VALUES (?, ?, ?, 0, ?, ?, ?, ?)
     ON CONFLICT(email) DO UPDATE SET
       code = excluded.code,
       expires_at = excluded.expires_at,
       attempts = 0,
       last_sent_at = excluded.last_sent_at,
       sent_date = excluded.sent_date,
       daily_count = excluded.daily_count,
       purpose = excluded.purpose`
  ).bind(email, code, now + VERIFY_CODE_TTL_SECONDS, now, date, dailyCount, purpose).run();
  return code;
}
__name(issue, "issue");
async function verifyCode(env, email, code, purpose = "register") {
  const now = Math.floor(Date.now() / 1e3);
  const row = await getRow(env, email);
  if (!row) return { ok: false, message: "\u8BF7\u5148\u83B7\u53D6\u9A8C\u8BC1\u7801" };
  if (now > row.expires_at) {
    await invalidate(env, email);
    return { ok: false, message: "\u9A8C\u8BC1\u7801\u5DF2\u8FC7\u671F\uFF0C\u8BF7\u91CD\u65B0\u83B7\u53D6" };
  }
  if (row.attempts >= VERIFY_CODE_MAX_ATTEMPTS) {
    await invalidate(env, email);
    return { ok: false, message: "\u9A8C\u8BC1\u7801\u9519\u8BEF\u6B21\u6570\u8FC7\u591A\uFF0C\u8BF7\u91CD\u65B0\u83B7\u53D6" };
  }
  if (row.purpose !== purpose) {
    return { ok: false, message: "\u9A8C\u8BC1\u7801\u9519\u8BEF" };
  }
  if (String(code || "").trim() !== row.code) {
    await env.DB.prepare("UPDATE verify_codes SET attempts = attempts + 1 WHERE email = ?").bind(email).run();
    return { ok: false, message: "\u9A8C\u8BC1\u7801\u9519\u8BEF" };
  }
  await invalidate(env, email);
  return { ok: true, message: null };
}
__name(verifyCode, "verifyCode");
async function invalidate(env, email) {
  await env.DB.prepare("DELETE FROM verify_codes WHERE email = ?").bind(email).run();
}
__name(invalidate, "invalidate");

// src/mailer.js
import { connect } from "cloudflare:sockets";
var MailError = class extends Error {
  static {
    __name(this, "MailError");
  }
};
var enc2 = new TextEncoder();
var b64 = /* @__PURE__ */ __name((s) => {
  let bin = "";
  for (const b of enc2.encode(s)) bin += String.fromCharCode(b);
  return btoa(bin);
}, "b64");
var sleep = /* @__PURE__ */ __name((ms) => new Promise((r) => setTimeout(r, ms)), "sleep");
function renderHtml(code, ttlMinutes, purpose = "register") {
  const isReset = purpose === "reset";
  const isChange = purpose === "change";
  const title = isReset ? "\u91CD\u7F6E\u60A8\u7684\u5BC6\u7801" : isChange ? "\u66F4\u6362\u7ED1\u5B9A\u90AE\u7BB1" : "\u9A8C\u8BC1\u60A8\u7684\u90AE\u7BB1";
  const body = isReset ? "\u60A8\u6B63\u5728\u91CD\u7F6E Demu \u8D26\u6237\u5BC6\u7801\uFF0C\u8BF7\u8F93\u5165\u4EE5\u4E0B\u9A8C\u8BC1\u7801\u5B8C\u6210\u9A8C\u8BC1\uFF1A" : isChange ? "\u60A8\u6B63\u5728\u66F4\u6362 Demu \u8D26\u6237\u7684\u7ED1\u5B9A\u90AE\u7BB1\uFF0C\u8BF7\u8F93\u5165\u4EE5\u4E0B\u9A8C\u8BC1\u7801\u5B8C\u6210\u9A8C\u8BC1\uFF1A" : "\u60A8\u6B63\u5728\u4F7F\u7528\u90AE\u7BB1\u9A8C\u8BC1\u7801\u767B\u5F55 Demu \u8D26\u6237\uFF0C\u8BF7\u8F93\u5165\u4EE5\u4E0B\u9A8C\u8BC1\u7801\u5B8C\u6210\u9A8C\u8BC1\uFF1A";
  return `<table width="100%" cellpadding="0" cellspacing="0" style="background:#F5F7FB;padding:32px 16px;">
  <tr>
    <td align="center">
      <table width="600" cellpadding="0" cellspacing="0" style="max-width:600px;width:100%;">
        <tr>
          <td style="background:#1E6FFF;border-radius:16px 16px 0 0;padding:28px 32px 22px;">
            <span style="display:inline-block;width:14px;height:14px;border-radius:50%;background:#FFFFFF;vertical-align:middle;margin-right:8px;"></span>
            <span style="color:#FFFFFF;font-size:18px;font-weight:bold;vertical-align:middle;">Demu \u8D26\u6237</span>
          </td>
        </tr>
        <tr>
          <td style="background:#FFFFFF;border-radius:0 0 16px 16px;padding:36px 32px 40px;">
            <p style="margin:0 0 6px;color:#1F2329;font-size:22px;font-weight:bold;">${title}</p>
            <p style="margin:0 0 28px;color:#86909C;font-size:14px;line-height:1.6;">${body}</p>
            <p style="margin:0 0 28px;color:#1E6FFF;font-size:36px;font-weight:bold;letter-spacing:8px;text-align:center;">${code}</p>
            <p style="margin:0 0 8px;color:#86909C;font-size:13px;line-height:1.6;text-align:center;">\u9A8C\u8BC1\u7801 ${ttlMinutes} \u5206\u949F\u5185\u6709\u6548\uFF0C\u5982\u975E\u672C\u4EBA\u64CD\u4F5C\u8BF7\u5FFD\u7565\u672C\u90AE\u4EF6\u3002</p>
          </td>
        </tr>
        <tr>
          <td style="padding:20px 32px;">
            <p style="margin:0;color:#B0B7C3;font-size:12px;text-align:center;">Demu \u8D26\u6237 \xB7 handemu.com</p>
          </td>
        </tr>
      </table>
    </td>
  </tr>
</table>`;
}
__name(renderHtml, "renderHtml");
function renderPlain(code, ttlMinutes, purpose = "register") {
  const isReset = purpose === "reset";
  const isChange = purpose === "change";
  const action = isReset ? "\u91CD\u7F6E\u5BC6\u7801" : isChange ? "\u66F4\u6362\u90AE\u7BB1" : "\u6CE8\u518C";
  const tail = isReset ? "\u5982\u975E\u672C\u4EBA\u64CD\u4F5C\uFF0C\u8BF7\u5FFD\u7565\u672C\u90AE\u4EF6\uFF0C\u8D26\u6237\u5BC6\u7801\u53EF\u80FD\u6B63\u5728\u88AB\u4ED6\u4EBA\u5C1D\u8BD5\u4FEE\u6539\u3002" : isChange ? "\u5982\u975E\u672C\u4EBA\u64CD\u4F5C\uFF0C\u8BF7\u5FFD\u7565\u672C\u90AE\u4EF6\uFF0C\u7ED1\u5B9A\u90AE\u7BB1\u4E0D\u4F1A\u53D8\u66F4\u3002" : "\u5982\u975E\u672C\u4EBA\u64CD\u4F5C\uFF0C\u8BF7\u5FFD\u7565\u672C\u90AE\u4EF6\u3002";
  return `\u4F60\u597D\uFF0C

\u4F60\u5728 Demu \u8D26\u6237 ${action}\u65F6\u4F7F\u7528\u7684\u9A8C\u8BC1\u7801\u662F\uFF1A${code}

\u9A8C\u8BC1\u7801 ${ttlMinutes} \u5206\u949F\u5185\u6709\u6548\uFF0C\u8BF7\u5C3D\u5FEB\u8F93\u5165\u5B8C\u6210${action}\u3002
${tail}

\u2014\u2014 Demu \u8D26\u6237\uFF08handemu.com\uFF09`;
}
__name(renderPlain, "renderPlain");
function chunkB64(s) {
  const b = b64(s);
  const out = [];
  for (let i = 0; i < b.length; i += 76) out.push(b.slice(i, i + 76));
  return out.join("\r\n");
}
__name(chunkB64, "chunkB64");
function buildMime({ from, to, subject, html, text }) {
  const boundary = `----=_demu_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 10)}`;
  const msgId = `<demu.${Date.now()}.${Math.random().toString(36).slice(2, 10)}@handemu.com>`;
  const headers = [
    "MIME-Version: 1.0",
    `Date: ${(/* @__PURE__ */ new Date()).toUTCString()}`,
    `Message-ID: ${msgId}`,
    `From: Demu \u8D26\u6237 <${from}>`,
    `To: <${to}>`,
    `Subject: =?UTF-8?B?${b64(subject)}?=`,
    `Content-Type: multipart/alternative; boundary="${boundary}"`
  ];
  const plainPart = [
    `--${boundary}`,
    "Content-Type: text/plain; charset=UTF-8",
    "Content-Transfer-Encoding: base64",
    "",
    chunkB64(text)
  ].join("\r\n");
  const htmlPart = [
    `--${boundary}`,
    "Content-Type: text/html; charset=UTF-8",
    "Content-Transfer-Encoding: base64",
    "",
    chunkB64(html)
  ].join("\r\n");
  return headers.join("\r\n") + "\r\n\r\n" + plainPart + "\r\n" + htmlPart + "\r\n--" + boundary + "--\r\n";
}
__name(buildMime, "buildMime");
var SmtpConnection = class {
  static {
    __name(this, "SmtpConnection");
  }
  constructor(hostname, port) {
    this.hostname = hostname;
    this.port = port;
    this.buf = "";
    this.closed = false;
    this.decoder = new TextDecoder("utf-8", { stream: true });
  }
  async open() {
    this.socket = connect(
      { hostname: this.hostname, port: this.port },
      { secureTransport: "on" }
      // 隐式 TLS（465）；Workers 选项名为 secureTransport，非 tls
    );
    await this.socket.opened;
    this.reader = this.socket.readable.getReader();
    this.writer = this.socket.writable.getWriter();
    this.closed = false;
    this._pump();
  }
  async _pump() {
    try {
      for (; ; ) {
        const { value, done } = await this.reader.read();
        if (done) break;
        this.buf += this.decoder.decode(value, { stream: true });
      }
    } catch {
    }
    this.closed = true;
  }
  async _readLine(timeoutMs = 2e4) {
    const deadline = Date.now() + timeoutMs;
    for (; ; ) {
      const idx = this.buf.indexOf("\r\n");
      if (idx >= 0) {
        const line = this.buf.slice(0, idx);
        this.buf = this.buf.slice(idx + 2);
        return line;
      }
      if (this.closed) throw new MailError("SMTP \u8FDE\u63A5\u88AB\u5173\u95ED");
      if (Date.now() > deadline) throw new MailError("SMTP \u54CD\u5E94\u8D85\u65F6");
      await sleep(50);
    }
  }
  async _reply() {
    let line = await this._readLine();
    const code = line.slice(0, 3);
    let full = line;
    while (line.length >= 4 && line[3] === "-") {
      line = await this._readLine();
      full += "\n" + line;
    }
    return { code, full };
  }
  async _expect(code, label) {
    const r = await this._reply();
    if (!r.code.startsWith(code)) {
      throw new MailError(`${label}\u5931\u8D25\uFF08${r.full.slice(0, 120)}\uFF09`);
    }
    return r.full;
  }
  async write(str) {
    await this.writer.write(enc2.encode(str));
  }
  async close() {
    try {
      this.closed = true;
      await this.reader.cancel();
      await this.writer.close();
    } catch {
    }
  }
};
async function sendVerifyCode({ host, port, user, password, from, to, code, ttlMinutes, purpose = "register" }) {
  const subject = purpose === "reset" ? "\u3010Demu \u8D26\u6237\u3011\u91CD\u7F6E\u5BC6\u7801\u9A8C\u8BC1\u7801" : purpose === "change" ? "\u3010Demu \u8D26\u6237\u3011\u66F4\u6362\u7ED1\u5B9A\u90AE\u7BB1\u9A8C\u8BC1\u7801" : "\u3010Demu \u8D26\u6237\u3011\u9A8C\u8BC1\u7801";
  const msg = buildMime({
    from,
    to,
    subject,
    html: renderHtml(code, ttlMinutes, purpose),
    text: renderPlain(code, ttlMinutes, purpose)
  });
  let conn = null;
  let stage = "connect";
  try {
    conn = new SmtpConnection(host, port);
    await conn.open();
    stage = "greeting";
    const greet = await conn._readLine();
    if (!greet.startsWith("220")) throw new MailError(`SMTP \u670D\u52A1\u5668\u672A\u5C31\u7EEA\uFF08${greet.slice(0, 120)}\uFF09`);
    stage = "ehlo";
    await conn.write("EHLO handemu.com\r\n");
    await conn._expect("250", "EHLO");
    stage = "auth";
    await conn.write("AUTH LOGIN\r\n");
    await conn._expect("334", "AUTH");
    await conn.write(b64(user) + "\r\n");
    await conn._expect("334", "AUTH");
    await conn.write(b64(password) + "\r\n");
    const auth = await conn._reply();
    if (!auth.code.startsWith("235")) {
      throw new MailError(`SMTP \u8BA4\u8BC1\u5931\u8D25\uFF08${auth.code}\uFF09`);
    }
    stage = "mail";
    await conn.write(`MAIL FROM:<${from}>\r
`);
    await conn._expect("250", "MAIL FROM");
    stage = "rcpt";
    await conn.write(`RCPT TO:<${to}>\r
`);
    await conn._expect("250", "RCPT TO");
    stage = "data";
    await conn.write("DATA\r\n");
    await conn._expect("354", "DATA");
    await conn.write(msg + "\r\n.\r\n");
    await conn._expect("250", "DATA \u53D1\u9001");
    await conn.write("QUIT\r\n");
  } catch (err) {
    const cause = err instanceof MailError ? err.message : `${err && err.name ? err.name + ": " : ""}${err && err.message ? err.message : "\u7F51\u7EDC\u9519\u8BEF"}`;
    throw new MailError(`[stage=${stage}] ${cause}`);
  } finally {
    if (conn) await conn.close();
  }
}
__name(sendVerifyCode, "sendVerifyCode");

// src/store.js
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
    created_at: row.created_at
  };
}
__name(rowToUser, "rowToUser");
async function getUserByEmail(env, email) {
  const row = await env.DB.prepare("SELECT * FROM users WHERE email = ?").bind(email).first();
  return rowToUser(row);
}
__name(getUserByEmail, "getUserByEmail");
async function getUserByUsername(env, username) {
  const row = await env.DB.prepare("SELECT * FROM users WHERE username = ?").bind(username).first();
  return rowToUser(row);
}
__name(getUserByUsername, "getUserByUsername");
async function getUserById(env, id) {
  const row = await env.DB.prepare("SELECT * FROM users WHERE id = ?").bind(id).first();
  return rowToUser(row);
}
__name(getUserById, "getUserById");
async function createUser(env, u) {
  const res = await env.DB.prepare(
    `INSERT INTO users (email, username, password_hash, nickname, email_verified, is_admin, status, token_version, created_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?)`
  ).bind(
    u.email,
    u.username,
    u.password_hash,
    u.nickname,
    u.email_verified ? 1 : 0,
    u.is_admin ? 1 : 0,
    u.status,
    u.created_at
  ).run();
  return Number(res.meta.last_row_id);
}
__name(createUser, "createUser");
async function updatePasswordHash(env, userId, passwordHash) {
  await env.DB.prepare("UPDATE users SET password_hash = ? WHERE id = ?").bind(passwordHash, userId).run();
}
__name(updatePasswordHash, "updatePasswordHash");
async function updateAvatar(env, userId, avatar) {
  await env.DB.prepare("UPDATE users SET avatar = ? WHERE id = ?").bind(avatar, userId).run();
}
__name(updateAvatar, "updateAvatar");
async function updateNickname(env, userId, nickname) {
  await env.DB.prepare("UPDATE users SET nickname = ? WHERE id = ?").bind(nickname, userId).run();
}
__name(updateNickname, "updateNickname");
async function bumpTokenVersion(env, userId) {
  await env.DB.prepare("UPDATE users SET token_version = token_version + 1 WHERE id = ?").bind(userId).run();
}
__name(bumpTokenVersion, "bumpTokenVersion");
async function listPairedDevices(env, userId) {
  const { results } = await env.DB.prepare(
    "SELECT device_id, name, public_key, last_ip, last_port, paired_at, updated_at FROM paired_devices WHERE user_id = ? ORDER BY paired_at DESC"
  ).bind(userId).all();
  return (results || []).map((row) => ({
    device_id: row.device_id,
    name: row.name || "",
    public_key: row.public_key,
    last_ip: row.last_ip || "",
    last_port: row.last_port || 0,
    paired_at: row.paired_at || 0,
    updated_at: row.updated_at || ""
  }));
}
__name(listPairedDevices, "listPairedDevices");
async function upsertPairedDevices(env, userId, devices) {
  for (const d of devices) {
    await env.DB.prepare(
      `INSERT INTO paired_devices (user_id, device_id, name, public_key, last_ip, last_port, paired_at, updated_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
       ON CONFLICT(user_id, device_id) DO UPDATE SET
         name = excluded.name,
         public_key = excluded.public_key,
         last_ip = excluded.last_ip,
         last_port = excluded.last_port,
         paired_at = excluded.paired_at,
         updated_at = CURRENT_TIMESTAMP`
    ).bind(
      userId,
      d.device_id,
      d.name || "",
      d.public_key,
      d.last_ip || "",
      d.last_port || 0,
      d.paired_at || 0
    ).run();
  }
}
__name(upsertPairedDevices, "upsertPairedDevices");
async function deletePairedDevice(env, userId, deviceId) {
  await env.DB.prepare("DELETE FROM paired_devices WHERE user_id = ? AND device_id = ?").bind(userId, deviceId).run();
}
__name(deletePairedDevice, "deletePairedDevice");

// src/index.js
var EMAIL_RE = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;
var USERNAME_RE = /^[a-z0-9_]{4,16}$/;
var RESERVED_USERNAMES = /* @__PURE__ */ new Set([
  "admin",
  "administrator",
  "root",
  "api",
  "account",
  "me",
  "username",
  "user",
  "demu",
  "official",
  "system",
  "support",
  "demo",
  "handemu",
  "settings",
  "profile",
  "login",
  "register",
  "forgot",
  "reset",
  "auth",
  "help",
  "info",
  "mail",
  "email"
]);
var CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, PATCH, OPTIONS",
  "Access-Control-Allow-Headers": "Authorization, Content-Type",
  "Access-Control-Max-Age": "86400"
};
function json(status, obj) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", ...CORS }
  });
}
__name(json, "json");
function normEmail(email) {
  const e = String(email == null ? "" : email).trim().toLowerCase();
  return EMAIL_RE.test(e) ? e : null;
}
__name(normEmail, "normEmail");
function normUsername(raw) {
  const s = String(raw == null ? "" : raw).trim().toLowerCase();
  if (!USERNAME_RE.test(s)) return null;
  if (RESERVED_USERNAMES.has(s)) return null;
  return s;
}
__name(normUsername, "normUsername");
function passwordError(pw) {
  if (typeof pw !== "string" || pw.length < 6 || pw.length > 16) {
    return "\u5BC6\u7801\u957F\u5EA6\u9700\u4E3A 6-16 \u4F4D";
  }
  let kinds = 0;
  if (/[a-z]/.test(pw)) kinds++;
  if (/[A-Z]/.test(pw)) kinds++;
  if (/[0-9]/.test(pw)) kinds++;
  if (/[^A-Za-z0-9]/.test(pw)) kinds++;
  if (kinds < 2) return "\u5BC6\u7801\u9700\u5305\u542B\u5927\u5C0F\u5199\u5B57\u6BCD\u3001\u6570\u5B57\u3001\u7279\u6B8A\u5B57\u7B26\u4E2D\u7684\u81F3\u5C11\u4E24\u7C7B";
  return null;
}
__name(passwordError, "passwordError");
async function resolveLogin(env, identifier) {
  const s = String(identifier == null ? "" : identifier).trim();
  if (!s) return null;
  if (EMAIL_RE.test(s.toLowerCase())) return getUserByEmail(env, s.toLowerCase());
  const uname = normUsername(s);
  if (uname) return getUserByUsername(env, uname);
  return null;
}
__name(resolveLogin, "resolveLogin");
async function readBody(request) {
  try {
    return await request.json();
  } catch {
    return null;
  }
}
__name(readBody, "readBody");
var index_default = {
  async fetch(request, env) {
    if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS });
    const url = new URL(request.url);
    const path = url.pathname;
    if (request.method === "POST") {
      const blocked = await guardAuthPath(request, env, path);
      if (blocked) return blocked;
    }
    if (path === "/api/auth/send-code" && request.method === "POST") return sendCode(request, env);
    if (path === "/api/auth/register" && request.method === "POST") return register(request, env);
    if (path === "/api/auth/login" && request.method === "POST") return login(request, env);
    if (path === "/api/auth/forgot-code" && request.method === "POST") return forgotCode(request, env);
    if (path === "/api/auth/reset-password" && request.method === "POST") return resetPassword(request, env);
    if (path === "/api/auth/me" && request.method === "GET") return me(request, env);
    if (path === "/api/auth/profile" && request.method === "PATCH") return updateProfile(request, env);
    if (path === "/api/auth/change-email/send-code" && request.method === "POST") return changeEmailSendCode(request, env);
    if (path === "/api/auth/change-email" && request.method === "POST") return changeEmail(request, env);
    if (path === "/api/auth/change-password" && request.method === "POST") return changePassword(request, env);
    if (path === "/api/devices" && request.method === "GET") return listDevices(request, env);
    if (path === "/api/devices" && request.method === "POST") return saveDevices(request, env);
    if (path.startsWith("/api/devices/") && request.method === "DELETE") {
      return removeDevice(request, env, decodeURIComponent(path.slice("/api/devices/".length)));
    }
    return json(404, { detail: "Not Found" });
  }
};
async function listDevices(request, env) {
  const auth = await authUser(request, env);
  if (auth.response) return auth.response;
  return json(200, { devices: await listPairedDevices(env, auth.user.id) });
}
__name(listDevices, "listDevices");
async function saveDevices(request, env) {
  const auth = await authUser(request, env);
  if (auth.response) return auth.response;
  const body = await readBody(request);
  const raw = Array.isArray(body) ? body : body && Array.isArray(body.devices) ? body.devices : null;
  if (!raw) return json(400, { detail: "devices \u5FC5\u987B\u662F\u6570\u7EC4" });
  if (raw.length > 200) return json(400, { detail: "\u5355\u6B21\u6700\u591A\u540C\u6B65 200 \u53F0\u8BBE\u5907" });
  const devices = [];
  for (const item of raw) {
    const id = String(item?.device_id || item?.id || "").trim();
    const publicKey = String(item?.public_key || item?.publicKey || "").trim();
    if (!id || id.length > 128) return json(400, { detail: "device_id \u65E0\u6548" });
    if (!publicKey || publicKey.length > 512) return json(400, { detail: "public_key \u65E0\u6548" });
    devices.push({
      device_id: id,
      name: String(item?.name || "").slice(0, 80),
      public_key: publicKey,
      last_ip: String(item?.last_ip || item?.lastIp || "").slice(0, 128),
      last_port: Number(item?.last_port || item?.lastPort || 0) || 0,
      paired_at: Number(item?.paired_at || item?.pairedAt || 0) || 0
    });
  }
  await upsertPairedDevices(env, auth.user.id, devices);
  return json(200, { devices: await listPairedDevices(env, auth.user.id) });
}
__name(saveDevices, "saveDevices");
async function removeDevice(request, env, deviceId) {
  const auth = await authUser(request, env);
  if (auth.response) return auth.response;
  if (!deviceId) return json(400, { detail: "device_id \u4E0D\u80FD\u4E3A\u7A7A" });
  await deletePairedDevice(env, auth.user.id, deviceId);
  return json(200, { devices: await listPairedDevices(env, auth.user.id) });
}
__name(removeDevice, "removeDevice");
async function authUser(request, env) {
  const auth = request.headers.get("Authorization") || "";
  if (!auth.startsWith("Bearer ")) return { response: json(401, { detail: "\u672A\u767B\u5F55" }) };
  const payload = await decodeToken(auth.slice(7).trim(), env.DEMU_JWT_SECRET);
  if (!payload) return { response: json(401, { detail: "\u767B\u5F55\u5DF2\u8FC7\u671F\uFF0C\u8BF7\u91CD\u65B0\u767B\u5F55" }) };
  const sub = String(payload.sub == null ? "" : payload.sub);
  if (!/^\d+$/.test(sub)) return { response: json(401, { detail: "\u65E0\u6548\u51ED\u8BC1" }) };
  const user = await getUserById(env, Number(sub));
  if (!user) return { response: json(401, { detail: "\u7528\u6237\u4E0D\u5B58\u5728" }) };
  if (user.status !== "active") return { response: json(403, { detail: "\u8D26\u6237\u5DF2\u88AB\u7981\u7528" }) };
  if (payload.v !== user.token_version) return { response: json(401, { detail: "\u767B\u5F55\u5DF2\u8FC7\u671F\uFF0C\u8BF7\u91CD\u65B0\u767B\u5F55" }) };
  return { user };
}
__name(authUser, "authUser");
function userJson(user) {
  return {
    id: user.id,
    email: user.email,
    username: user.username,
    nickname: user.nickname,
    avatar: user.avatar,
    email_verified: user.email_verified,
    is_admin: user.is_admin,
    created_at: user.created_at,
    email_changed_at: user.email_changed_at || null
  };
}
__name(userJson, "userJson");
var EMAIL_CHANGE_COOLDOWN_MS = 30 * 24 * 60 * 60 * 1e3;
async function changeEmailSendCode(request, env) {
  const { user, response } = await authUser(request, env);
  if (response) return response;
  const body = await readBody(request);
  const target = body && body.target === "new" ? "new" : "old";
  const email = target === "old" ? String(user.email).toLowerCase() : normEmail(body && body.email);
  if (!email) return json(422, { detail: "\u90AE\u7BB1\u683C\u5F0F\u4E0D\u6B63\u786E" });
  if (target === "old" && body && body.email && normEmail(body.email) !== String(user.email).toLowerCase()) {
    return json(422, { detail: "\u65E7\u90AE\u7BB1\u5FC5\u987B\u662F\u5F53\u524D\u7ED1\u5B9A\u90AE\u7BB1" });
  }
  if (target === "new" && email === String(user.email).toLowerCase()) {
    return json(422, { detail: "\u65B0\u90AE\u7BB1\u4E0D\u80FD\u4E0E\u5F53\u524D\u90AE\u7BB1\u76F8\u540C" });
  }
  if (target === "new" && await getUserByEmail(env, email)) {
    return json(409, { detail: "\u8BE5\u90AE\u7BB1\u5DF2\u7ED1\u5B9A\u5176\u4ED6\u8D26\u6237" });
  }
  const { ok, reason } = await canSend(env, email);
  if (!ok) return json(429, { detail: reason });
  const purpose = target === "old" ? "change_old" : "change_new";
  const code = await issue(env, email, purpose);
  try {
    await sendVerifyCode({
      host: env.DEMU_SMTP_HOST,
      port: Number(env.DEMU_SMTP_PORT || 465),
      user: env.DEMU_SMTP_USER,
      password: env.DEMU_SMTP_PASSWORD,
      from: env.DEMU_SMTP_FROM || env.DEMU_SMTP_USER,
      to: email,
      code,
      ttlMinutes: 10,
      purpose: "change"
    });
  } catch (err) {
    await invalidate(env, email);
    const detail = err instanceof MailError ? err.message : `\u90AE\u4EF6\u53D1\u9001\u5931\u8D25\uFF08${err && err.name || "\u672A\u77E5\u9519\u8BEF"}\uFF09\uFF0C\u8BF7\u7A0D\u540E\u518D\u8BD5`;
    return json(502, { detail });
  }
  return json(200, { message: "\u9A8C\u8BC1\u7801\u5DF2\u53D1\u9001" });
}
__name(changeEmailSendCode, "changeEmailSendCode");
async function changePassword(request, env) {
  const { user, response } = await authUser(request, env);
  if (response) return response;
  const body = await readBody(request);
  if (!body || typeof body !== "object") return json(422, { detail: "\u8BF7\u6C42\u4F53\u683C\u5F0F\u4E0D\u6B63\u786E" });
  const oldPassword = typeof body.oldPassword === "string" ? body.oldPassword : "";
  if (!oldPassword) return json(422, { detail: "\u8BF7\u586B\u5199\u5F53\u524D\u5BC6\u7801" });
  const pwErr = passwordError(body.newPassword);
  if (pwErr) return json(422, { detail: pwErr });
  if (oldPassword === body.newPassword) return json(422, { detail: "\u65B0\u5BC6\u7801\u4E0D\u80FD\u4E0E\u5F53\u524D\u5BC6\u7801\u76F8\u540C" });
  const ok = await verifyPassword(oldPassword, user.password_hash);
  if (!ok) return json(401, { detail: "\u5F53\u524D\u5BC6\u7801\u4E0D\u6B63\u786E" });
  await updatePasswordHash(env, user.id, await hashPassword(body.newPassword));
  await bumpTokenVersion(env, user.id);
  const fresh = await getUserById(env, user.id);
  const token = await createToken(user.id, fresh.nickname, env.DEMU_JWT_SECRET, JWT_EXPIRE_MINUTES, fresh.token_version);
  return json(200, {
    token,
    email: fresh.email,
    username: fresh.username,
    nickname: fresh.nickname,
    message: "\u5BC6\u7801\u5DF2\u66F4\u65B0"
  });
}
__name(changePassword, "changePassword");
async function changeEmail(request, env) {
  const { user, response } = await authUser(request, env);
  if (response) return response;
  if (user.email_changed_at) {
    const last = Date.parse(user.email_changed_at);
    if (!Number.isNaN(last) && Date.now() - last < EMAIL_CHANGE_COOLDOWN_MS) {
      const days = Math.ceil((EMAIL_CHANGE_COOLDOWN_MS - (Date.now() - last)) / 864e5);
      return json(429, { detail: `\u6362\u7ED1\u90AE\u7BB1\u4E00\u4E2A\u6708\u53EA\u80FD\u4E00\u6B21\uFF0C\u8FD8\u9700 ${days} \u5929` });
    }
  }
  const body = await readBody(request);
  if (!body || typeof body !== "object") return json(422, { detail: "\u8BF7\u6C42\u4F53\u683C\u5F0F\u4E0D\u6B63\u786E" });
  const newEmail = normEmail(body.newEmail);
  if (!newEmail) return json(422, { detail: "\u65B0\u90AE\u7BB1\u683C\u5F0F\u4E0D\u6B63\u786E" });
  if (newEmail === String(user.email).toLowerCase()) return json(422, { detail: "\u65B0\u90AE\u7BB1\u4E0D\u80FD\u4E0E\u5F53\u524D\u90AE\u7BB1\u76F8\u540C" });
  if (await getUserByEmail(env, newEmail)) return json(409, { detail: "\u8BE5\u90AE\u7BB1\u5DF2\u7ED1\u5B9A\u5176\u4ED6\u8D26\u6237" });
  if (!String(body.oldCode || "").trim()) return json(422, { detail: "\u8BF7\u586B\u5199\u65E7\u90AE\u7BB1\u9A8C\u8BC1\u7801" });
  if (!String(body.newCode || "").trim()) return json(422, { detail: "\u8BF7\u586B\u5199\u65B0\u90AE\u7BB1\u9A8C\u8BC1\u7801" });
  const vOld = await verifyCode(env, String(user.email).toLowerCase(), body.oldCode, "change_old");
  if (!vOld.ok) return json(422, { detail: `\u65E7\u90AE\u7BB1\u9A8C\u8BC1\u7801\uFF1A${vOld.message}` });
  const vNew = await verifyCode(env, newEmail, body.newCode, "change_new");
  if (!vNew.ok) return json(422, { detail: `\u65B0\u90AE\u7BB1\u9A8C\u8BC1\u7801\uFF1A${vNew.message}` });
  try {
    await env.DB.prepare("UPDATE users SET email = ?, email_changed_at = ? WHERE id = ?").bind(newEmail, (/* @__PURE__ */ new Date()).toISOString(), user.id).run();
  } catch (e) {
    return json(409, { detail: "\u8BE5\u90AE\u7BB1\u5DF2\u7ED1\u5B9A\u5176\u4ED6\u8D26\u6237" });
  }
  const fresh = await getUserById(env, user.id);
  return json(200, userJson(fresh));
}
__name(changeEmail, "changeEmail");
// ---------- IP 维度滚动限流（D1 共享）：拦住「换邮箱批量注册」 ----------
// 邮箱维度只能拦同一邮箱反复发码，拦不住换邮箱批量注册；这里按来源 IP 计数。
// IP 只以「加盐 SHA-256 前 16 字节」入库，不存明文；D1 出错时 fail-open，不影响正常注册。
function rateClientIp(request) {
  const h = request.headers;
  const raw = (h.get("CF-Connecting-IP") || h.get("X-Forwarded-For") || "") || "";
  return raw.split(",")[0].trim() || "0.0.0.0";
}

async function rateIpHash(env, ip) {
  const salt = String(env.DEMU_JWT_SECRET || "demu-rate");
  const buf = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(salt + "|" + ip));
  return Array.from(new Uint8Array(buf)).slice(0, 16).map(function (b) { return b.toString(16).padStart(2, "0"); }).join("");
}

async function bumpRate(env, bucket, ip, limit, windowSeconds, label) {
  const now = Math.floor(Date.now() / 1000);
  const key = bucket + ":" + (await rateIpHash(env, ip));
  const row = await env.DB.prepare("SELECT window_start, count FROM rate_limits WHERE key = ?").bind(key).first();
  let start = row ? row.window_start : now;
  let count = row ? row.count : 0;
  if (!row || now - start >= windowSeconds) { start = now; count = 0; }
  if (count >= limit) {
    const wait = Math.max(1, start + windowSeconds - now);
    const text = wait >= 3600 ? Math.ceil(wait / 3600) + " 小时" : wait >= 60 ? Math.ceil(wait / 60) + " 分钟" : wait + " 秒";
    const human = windowSeconds >= 86400 ? Math.round(windowSeconds / 86400) + " 天" : Math.round(windowSeconds / 3600) + " 小时";
    return { ok: false, reason: label + "过于频繁（上限 " + limit + " 次/" + human + "），请 " + text + "后再试" };
  }
  await env.DB.prepare("INSERT INTO rate_limits (key, window_start, count, updated_at) VALUES (?, ?, ?, ?) ON CONFLICT(key) DO UPDATE SET window_start = excluded.window_start, count = excluded.count, updated_at = excluded.updated_at")
    .bind(key, start, count + 1, now).run();
  return { ok: true, reason: null };
}

async function guardAuthPath(request, env, path) {
  const ip = rateClientIp(request);
  const rules = [];
  if (path === "/api/auth/send-code") {
    rules.push(["send_code_ip_h", 10, 3600, "该网络发送验证码"]);
    rules.push(["send_code_ip_d", 25, 86400, "该网络今日发送验证码"]);
  } else if (path === "/api/auth/register") {
    rules.push(["register_ip_d", 8, 86400, "该网络今日注册"]);
  } else if (path === "/api/auth/forgot-code") {
    rules.push(["forgot_ip_h", 5, 3600, "该网络找回密码"]);
  } else if (path === "/api/auth/change-email/send-code") {
    rules.push(["chgmail_ip_h", 5, 3600, "该网络变更邮箱"]);
  }
  if (!rules.length) return null;
  try {
    for (const r of rules) {
      const res = await bumpRate(env, r[0], ip, r[1], r[2], r[3]);
      if (!res.ok) return json(429, { detail: res.reason });
    }
  } catch (err) {
    console.warn("rate_limit_failed", err && err.message);
  }
  return null;
}

async function sendCode(request, env) {
  const body = await readBody(request);
  const email = normEmail(body && body.email);
  if (!email) return json(422, { detail: "\u90AE\u7BB1\u683C\u5F0F\u4E0D\u6B63\u786E" });
  const existing = await getUserByEmail(env, email);
  if (existing) return json(409, { detail: "\u8BE5\u90AE\u7BB1\u5DF2\u6CE8\u518C\uFF0C\u8BF7\u76F4\u63A5\u767B\u5F55" });
  const { ok, reason } = await canSend(env, email);
  if (!ok) return json(429, { detail: reason });
  const code = await issue(env, email, "register");
  try {
    await sendVerifyCode({
      host: env.DEMU_SMTP_HOST,
      port: Number(env.DEMU_SMTP_PORT || 465),
      user: env.DEMU_SMTP_USER,
      password: env.DEMU_SMTP_PASSWORD,
      from: env.DEMU_SMTP_FROM || env.DEMU_SMTP_USER,
      to: email,
      code,
      ttlMinutes: 10,
      purpose: "register"
    });
  } catch (err) {
    await invalidate(env, email);
    const detail = err instanceof MailError ? err.message : `\u90AE\u4EF6\u53D1\u9001\u5931\u8D25\uFF08${err && err.name || "\u672A\u77E5\u9519\u8BEF"}\uFF09\uFF0C\u8BF7\u7A0D\u540E\u518D\u8BD5`;
    return json(502, { detail });
  }
  return json(200, { ok: true, message: "\u9A8C\u8BC1\u7801\u5DF2\u53D1\u9001\uFF0C\u8BF7\u67E5\u6536\u90AE\u7BB1\uFF0810 \u5206\u949F\u5185\u6709\u6548\uFF09" });
}
__name(sendCode, "sendCode");
async function register(request, env) {
  const body = await readBody(request);
  if (!body || typeof body !== "object") return json(422, { detail: "\u8BF7\u6C42\u4F53\u683C\u5F0F\u4E0D\u6B63\u786E" });
  const email = normEmail(body.email);
  if (!email) return json(422, { detail: "\u90AE\u7BB1\u683C\u5F0F\u4E0D\u6B63\u786E" });
  const pwErr = passwordError(body.password);
  if (pwErr) return json(422, { detail: pwErr });
  if (typeof body.code !== "string" || body.code.length !== 6) {
    return json(422, { detail: "\u9A8C\u8BC1\u7801\u9700\u4E3A 6 \u4F4D\u6570\u5B57" });
  }
  const username = normUsername(body.username);
  if (!username) {
    return json(422, { detail: "\u7528\u6237\u540D\u683C\u5F0F\u4E0D\u6B63\u786E\uFF084-16 \u4F4D\u5C0F\u5199\u5B57\u6BCD\u3001\u6570\u5B57\u6216\u4E0B\u5212\u7EBF\uFF0C\u4E0D\u53EF\u4F7F\u7528\u4FDD\u7559\u540D\uFF09" });
  }
  let nickname = body.nickname;
  if (nickname != null) {
    if (typeof nickname !== "string") return json(422, { detail: "\u6635\u79F0\u683C\u5F0F\u4E0D\u6B63\u786E" });
    const trimmed = nickname.trim();
    if (trimmed.length > 32) return json(422, { detail: "\u6635\u79F0\u6700\u957F 32 \u5B57\u7B26" });
    nickname = trimmed;
  }
  const existingEmail = await getUserByEmail(env, email);
  if (existingEmail) return json(409, { detail: "\u8BE5\u90AE\u7BB1\u5DF2\u6CE8\u518C\uFF0C\u8BF7\u76F4\u63A5\u767B\u5F55" });
  const existingUsername = await getUserByUsername(env, username);
  if (existingUsername) return json(409, { detail: "\u7528\u6237\u540D\u5DF2\u88AB\u5360\u7528\uFF0C\u8BF7\u66F4\u6362" });
  const v = await verifyCode(env, email, body.code, "register");
  if (!v.ok) return json(400, { detail: v.message });
  const finalNickname = (nickname || email.split("@")[0]).slice(0, 32);
  const userId = await createUser(env, {
    email,
    username,
    password_hash: await hashPassword(body.password),
    nickname: finalNickname,
    email_verified: true,
    // 验证码通过即视为已验证
    is_admin: false,
    status: "active",
    created_at: (/* @__PURE__ */ new Date()).toISOString().replace(/\.\d{3}Z$/, "")
  });
  const token = await createToken(userId, finalNickname, env.DEMU_JWT_SECRET, JWT_EXPIRE_MINUTES, 1);
  return json(200, { token, email, username, nickname: finalNickname });
}
__name(register, "register");
async function login(request, env) {
  const body = await readBody(request);
  if (!body || typeof body !== "object") return json(422, { detail: "\u8BF7\u6C42\u4F53\u683C\u5F0F\u4E0D\u6B63\u786E" });
  const user = await resolveLogin(env, body.identifier || body.email);
  const password = typeof body.password === "string" ? body.password : "";
  if (!user || !await verifyPassword(password, user.password_hash)) {
    return json(401, { detail: "\u8D26\u53F7\u6216\u5BC6\u7801\u9519\u8BEF" });
  }
  if (user.status !== "active") return json(403, { detail: "\u8D26\u6237\u5DF2\u88AB\u7981\u7528" });
  const token = await createToken(user.id, user.nickname, env.DEMU_JWT_SECRET, JWT_EXPIRE_MINUTES, user.token_version);
  return json(200, { token, email: user.email, username: user.username, nickname: user.nickname });
}
__name(login, "login");
async function forgotCode(request, env) {
  const body = await readBody(request);
  const user = await resolveLogin(env, body && (body.identifier || body.email));
  if (!user) {
    return json(200, { ok: true, message: "\u82E5\u8BE5\u8D26\u53F7\u5DF2\u6CE8\u518C\uFF0C\u91CD\u7F6E\u9A8C\u8BC1\u7801\u5DF2\u53D1\u9001\u5230\u7ED1\u5B9A\u90AE\u7BB1" });
  }
  const { ok, reason } = await canSend(env, user.email);
  if (!ok) return json(429, { detail: reason });
  const code = await issue(env, user.email, "reset");
  try {
    await sendVerifyCode({
      host: env.DEMU_SMTP_HOST,
      port: Number(env.DEMU_SMTP_PORT || 465),
      user: env.DEMU_SMTP_USER,
      password: env.DEMU_SMTP_PASSWORD,
      from: env.DEMU_SMTP_FROM || env.DEMU_SMTP_USER,
      to: user.email,
      code,
      ttlMinutes: 10,
      purpose: "reset"
    });
  } catch (err) {
    await invalidate(env, user.email);
    const detail = err instanceof MailError ? err.message : `\u90AE\u4EF6\u53D1\u9001\u5931\u8D25\uFF08${err && err.name || "\u672A\u77E5\u9519\u8BEF"}\uFF09\uFF0C\u8BF7\u7A0D\u540E\u518D\u8BD5`;
    return json(502, { detail });
  }
  return json(200, { ok: true, message: "\u9A8C\u8BC1\u7801\u5DF2\u53D1\u9001\uFF0C\u8BF7\u67E5\u6536\u90AE\u7BB1\uFF0810 \u5206\u949F\u5185\u6709\u6548\uFF09" });
}
__name(forgotCode, "forgotCode");
async function resetPassword(request, env) {
  const body = await readBody(request);
  if (!body || typeof body !== "object") return json(422, { detail: "\u8BF7\u6C42\u4F53\u683C\u5F0F\u4E0D\u6B63\u786E" });
  const user = await resolveLogin(env, body.identifier || body.email);
  if (!user) return json(400, { detail: "\u9A8C\u8BC1\u7801\u9519\u8BEF\u6216\u8D26\u53F7\u4E0D\u5B58\u5728" });
  const pwErr = passwordError(body.password);
  if (pwErr) return json(422, { detail: pwErr });
  if (typeof body.code !== "string" || body.code.length !== 6) {
    return json(422, { detail: "\u9A8C\u8BC1\u7801\u9700\u4E3A 6 \u4F4D\u6570\u5B57" });
  }
  const v = await verifyCode(env, user.email, body.code, "reset");
  if (!v.ok) return json(400, { detail: v.message });
  await updatePasswordHash(env, user.id, await hashPassword(body.password));
  await bumpTokenVersion(env, user.id);
  const fresh = await getUserById(env, user.id);
  const token = await createToken(user.id, fresh.nickname, env.DEMU_JWT_SECRET, JWT_EXPIRE_MINUTES, fresh.token_version);
  return json(200, { token, email: user.email, username: user.username, nickname: user.nickname });
}
__name(resetPassword, "resetPassword");
async function me(request, env) {
  const auth = request.headers.get("Authorization") || "";
  if (!auth.startsWith("Bearer ")) return json(401, { detail: "\u672A\u767B\u5F55" });
  const payload = await decodeToken(auth.slice(7).trim(), env.DEMU_JWT_SECRET);
  if (!payload) return json(401, { detail: "\u767B\u5F55\u5DF2\u8FC7\u671F\uFF0C\u8BF7\u91CD\u65B0\u767B\u5F55" });
  const sub = String(payload.sub == null ? "" : payload.sub);
  if (!/^\d+$/.test(sub)) return json(401, { detail: "\u65E0\u6548\u51ED\u8BC1" });
  const user = await getUserById(env, Number(sub));
  if (!user) return json(401, { detail: "\u7528\u6237\u4E0D\u5B58\u5728" });
  if (user.status !== "active") return json(403, { detail: "\u8D26\u6237\u5DF2\u88AB\u7981\u7528" });
  if (payload.v !== user.token_version) return json(401, { detail: "\u767B\u5F55\u5DF2\u8FC7\u671F\uFF0C\u8BF7\u91CD\u65B0\u767B\u5F55" });
  return json(200, {
    id: user.id,
    email: user.email,
    username: user.username,
    nickname: user.nickname,
    avatar: user.avatar,
    email_verified: user.email_verified,
    is_admin: user.is_admin,
    created_at: user.created_at
  });
}
__name(me, "me");
async function updateProfile(request, env) {
  const auth = request.headers.get("Authorization") || "";
  if (!auth.startsWith("Bearer ")) return json(401, { detail: "\u672A\u767B\u5F55" });
  const payload = await decodeToken(auth.slice(7).trim(), env.DEMU_JWT_SECRET);
  if (!payload) return json(401, { detail: "\u767B\u5F55\u5DF2\u8FC7\u671F\uFF0C\u8BF7\u91CD\u65B0\u767B\u5F55" });
  const sub = String(payload.sub == null ? "" : payload.sub);
  if (!/^\d+$/.test(sub)) return json(401, { detail: "\u65E0\u6548\u51ED\u8BC1" });
  const user = await getUserById(env, Number(sub));
  if (!user) return json(401, { detail: "\u7528\u6237\u4E0D\u5B58\u5728" });
  if (user.status !== "active") return json(403, { detail: "\u8D26\u6237\u5DF2\u88AB\u7981\u7528" });
  if (payload.v !== user.token_version) return json(401, { detail: "\u767B\u5F55\u5DF2\u8FC7\u671F\uFF0C\u8BF7\u91CD\u65B0\u767B\u5F55" });
  const body = await readBody(request);
  if (!body || typeof body !== "object") return json(422, { detail: "\u8BF7\u6C42\u4F53\u683C\u5F0F\u4E0D\u6B63\u786E" });
  const touchesNickname = body.nickname !== void 0;
  const touchesAvatar = body.avatar !== void 0;
  if (!touchesNickname && !touchesAvatar) return json(422, { detail: "\u6CA1\u6709\u9700\u8981\u66F4\u65B0\u7684\u5185\u5BB9" });
  if (touchesNickname) {
    if (typeof body.nickname !== "string") return json(422, { detail: "\u6635\u79F0\u683C\u5F0F\u4E0D\u6B63\u786E" });
    const nickname = body.nickname.trim();
    if (nickname.length > 32) return json(422, { detail: "\u6635\u79F0\u6700\u957F 32 \u5B57\u7B26" });
    await updateNickname(env, user.id, nickname || null);
  }
  if (touchesAvatar) {
    if (body.avatar === null) {
      await updateAvatar(env, user.id, null);
    } else {
      if (typeof body.avatar !== "string") return json(422, { detail: "\u5934\u50CF\u683C\u5F0F\u4E0D\u6B63\u786E" });
      const data = body.avatar.trim();
      if (!/^data:image\/(png|jpeg|jpg|webp);base64,/i.test(data)) {
        return json(422, { detail: "\u5934\u50CF\u5FC5\u987B\u662F\u56FE\u7247 data URL" });
      }
      if (data.length > 200 * 1024) return json(413, { detail: "\u5934\u50CF\u592A\u5927\uFF0C\u8BF7\u6362\u4E00\u5F20\uFF08\u4E0A\u9650 200KB\uFF09" });
      await updateAvatar(env, user.id, data);
    }
  }
  const fresh = await getUserById(env, user.id);
  return json(200, {
    id: fresh.id,
    email: fresh.email,
    username: fresh.username,
    nickname: fresh.nickname,
    avatar: fresh.avatar,
    email_verified: fresh.email_verified,
    is_admin: fresh.is_admin,
    created_at: fresh.created_at
  });
}
__name(updateProfile, "updateProfile");
export {
  index_default as default
};
//# sourceMappingURL=index.js.map
