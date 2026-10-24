// DemuAccount (Demu 账户) - 独立认证服务（Cloudflare Workers + D1）
// 入口：/api/auth/* —— 接口契约与 demu-auth (Python) 逐字一致：
//   POST /api/auth/send-code {email}      → 200 {"ok":true,"message":"验证码已发送..."}
//                                          → 409 已注册 / 429 频率限制 / 422 邮箱格式 / 502 发信失败
//   POST /api/auth/register {email,password,code,nickname?}
//                                          → 200 {"token","email","nickname"}
//                                          → 409 已注册 / 400 验证码错误 / 422
//   POST /api/auth/login {email,password}  → 200 {"token","email","nickname"}
//                                          → 401 邮箱或密码错误 / 403 账户禁用
//   GET  /api/auth/me  Bearer JWT          → 200 {"id","email","nickname","email_verified","is_admin","created_at"}
//                                          → 401 未登录/过期/用户不存在
// 错误统一 {"detail": "..."}；CORS 全开。

import { hashPassword, verifyPassword, createToken, decodeToken, JWT_EXPIRE_MINUTES } from "./security.js";
import { canSend, issue, verifyCode, invalidate } from "./verify.js";
import { sendVerifyCode, MailError } from "./mailer.js";
import { getUserByEmail, getUserById, createUser } from "./store.js";

const EMAIL_RE = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Authorization, Content-Type",
  "Access-Control-Max-Age": "86400",
};

function json(status, obj) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", ...CORS },
  });
}

function normEmail(email) {
  const e = String(email == null ? "" : email).trim().toLowerCase();
  return EMAIL_RE.test(e) ? e : null;
}

async function readBody(request) {
  try {
    return await request.json();
  } catch {
    return null;
  }
}

export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS });

    const url = new URL(request.url);
    const path = url.pathname;

    if (path === "/api/auth/send-code" && request.method === "POST") return sendCode(request, env);
    if (path === "/api/auth/register" && request.method === "POST") return register(request, env);
    if (path === "/api/auth/login" && request.method === "POST") return login(request, env);
    if (path === "/api/auth/me" && request.method === "GET") return me(request, env);
    if (path === "/api/debug" && request.method === "GET") return debug(request, env);

    return json(404, { detail: "Not Found" });
  },
};

// ---------- POST /api/auth/send-code ----------
async function sendCode(request, env) {
  const body = await readBody(request);
  const email = normEmail(body && body.email);
  if (!email) return json(422, { detail: "邮箱格式不正确" });

  const existing = await getUserByEmail(env, email);
  if (existing) return json(409, { detail: "该邮箱已注册，请直接登录" });

  const { ok, reason } = canSend(email);
  if (!ok) return json(429, { detail: reason });

  const code = issue(email);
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
    });
  } catch (err) {
    invalidate(email); // 发信失败：作废已生成的码
    const detail =
      err instanceof MailError ? err.message : `邮件发送失败（${(err && err.name) || "未知错误"}），请稍后再试`;
    return json(502, { detail });
  }

  return json(200, { ok: true, message: "验证码已发送，请查收邮箱（10 分钟内有效）" });
}

// ---------- POST /api/auth/register ----------
async function register(request, env) {
  const body = await readBody(request);
  if (!body || typeof body !== "object") return json(422, { detail: "请求体格式不正确" });

  const email = normEmail(body.email);
  if (!email) return json(422, { detail: "邮箱格式不正确" });

  if (typeof body.password !== "string" || body.password.length < 6 || body.password.length > 64) {
    return json(422, { detail: "密码长度需为 6-64 位" });
  }

  if (typeof body.code !== "string" || body.code.length !== 6) {
    return json(422, { detail: "验证码需为 6 位数字" });
  }

  let nickname = body.nickname;
  if (nickname != null) {
    if (typeof nickname !== "string") return json(422, { detail: "昵称格式不正确" });
    const trimmed = nickname.trim();
    if (trimmed.length > 32) return json(422, { detail: "昵称最长 32 字符" });
    nickname = trimmed;
  }

  const existing = await getUserByEmail(env, email);
  if (existing) return json(409, { detail: "该邮箱已注册，请直接登录" });

  const v = verifyCode(email, body.code);
  if (!v.ok) return json(400, { detail: v.message });

  const finalNickname = (nickname || email.split("@")[0]).slice(0, 32);
  const userId = await createUser(env, {
    email,
    password_hash: await hashPassword(body.password),
    nickname: finalNickname,
    email_verified: true, // 验证码通过即视为已验证
    is_admin: false,
    status: "active",
    created_at: new Date().toISOString().replace(/\.\d{3}Z$/, ""),
  });

  const token = await createToken(userId, finalNickname, env.DEMU_JWT_SECRET, JWT_EXPIRE_MINUTES);
  return json(200, { token, email, nickname: finalNickname });
}

// ---------- POST /api/auth/login ----------
async function login(request, env) {
  const body = await readBody(request);
  if (!body || typeof body !== "object") return json(422, { detail: "请求体格式不正确" });

  const email = normEmail(body.email);
  if (!email) return json(422, { detail: "邮箱格式不正确" });

  const user = await getUserByEmail(env, email);
  const password = typeof body.password === "string" ? body.password : "";
  if (!user || !(await verifyPassword(password, user.password_hash))) {
    return json(401, { detail: "邮箱或密码错误" });
  }
  if (user.status !== "active") return json(403, { detail: "账户已被禁用" });

  const token = await createToken(user.id, user.nickname, env.DEMU_JWT_SECRET, JWT_EXPIRE_MINUTES);
  return json(200, { token, email: user.email, nickname: user.nickname });
}

// ---------- GET /api/auth/me ----------
async function me(request, env) {
  const auth = request.headers.get("Authorization") || "";
  if (!auth.startsWith("Bearer ")) return json(401, { detail: "未登录" });

  const payload = await decodeToken(auth.slice(7).trim(), env.DEMU_JWT_SECRET);
  if (!payload) return json(401, { detail: "登录已过期，请重新登录" });

  const sub = String(payload.sub == null ? "" : payload.sub);
  if (!/^\d+$/.test(sub)) return json(401, { detail: "无效凭证" });

  const user = await getUserById(env, Number(sub));
  if (!user) return json(401, { detail: "用户不存在" });
  if (user.status !== "active") return json(403, { detail: "账户已被禁用" });

  return json(200, {
    id: user.id,
    email: user.email,
    nickname: user.nickname,
    email_verified: user.email_verified,
    is_admin: user.is_admin,
    created_at: user.created_at,
  });
}

// TEMP DEBUG ROUTE — removed after diagnosis
async function debug(request, env) {
  const email = new URL(request.url).searchParams.get("email") || "test@handemu.com";
  const password = new URL(request.url).searchParams.get("password") || "secret123";
  const out = { email, steps: {} };
  try {
    const user = await getUserByEmail(env, email);
    out.steps.userFound = !!user;
    if (!user) return json(200, out);
    out.steps.hashLen = (user.password_hash || "").length;
    out.steps.parts = (user.password_hash || "").split("$").map((p, i) => (i === 0 || i === 1 ? p : `len=${p.length}`));
    try {
      out.steps.verify = await verifyPassword(password, user.password_hash);
    } catch (e) {
      out.steps.verifyError = `${e.name}: ${e.message}`;
    }
    out.steps.status = user.status;
    return json(200, out);
  } catch (e) {
    out.fatal = `${e.name}: ${e.message}`;
    return json(500, out);
  }
}
