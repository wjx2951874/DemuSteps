// DemuAccount (Demu 账户) - 独立认证服务（Cloudflare Workers + D1）
// 入口：/api/auth/*
//   POST /api/auth/send-code      {email}                      注册验证码
//   POST /api/auth/register       {email,password,code,username,nickname?}
//   POST /api/auth/login          {identifier,password}          identifier 支持邮箱或用户名
//   POST /api/auth/forgot-code    {identifier}                  重置密码验证码（防枚举）
//   POST /api/auth/reset-password {identifier,code,password}    验码重设密码，旧会话强制下线
//   GET  /api/auth/me             Bearer JWT
//   PATCH /api/auth/profile       Bearer JWT {nickname?, avatar?} 修改昵称 / 头像（avatar 传 data URL，传 null 清空）
// 错误统一 {"detail": "..."}；CORS 全开。

import { hashPassword, verifyPassword, createToken, decodeToken, JWT_EXPIRE_MINUTES } from "./security.js";
import { canSend, issue, verifyCode, checkCode, invalidate, checkRate, clientIp } from "./verify.js";
import { sendVerifyCode, MailError } from "./mailer.js";
import {
  getUserByEmail,
  getUserByUsername,
  getUserById,
  createUser,
  updatePasswordHash,
  updateNickname,
  updateAvatar,
  bumpTokenVersion,
} from "./store.js";

const EMAIL_RE = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;
const USERNAME_RE = /^[a-z0-9_]{4,16}$/;
const RESERVED_USERNAMES = new Set([
  "admin", "administrator", "root", "api", "account", "me", "username", "user",
  "demu", "official", "system", "support", "demo", "handemu", "settings", "profile",
  "login", "register", "forgot", "reset", "auth", "help", "info", "mail", "email",
]);

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, PATCH, OPTIONS",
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

function normUsername(raw) {
  const s = String(raw == null ? "" : raw).trim().toLowerCase();
  if (!USERNAME_RE.test(s)) return null;
  if (RESERVED_USERNAMES.has(s)) return null;
  return s;
}

// 密码规则：6-16 位，且大小写字母/数字/特殊字符至少两类
function passwordError(pw) {
  if (typeof pw !== "string" || pw.length < 6 || pw.length > 16) {
    return "密码长度需为 6-16 位";
  }
  let kinds = 0;
  if (/[a-z]/.test(pw)) kinds++;
  if (/[A-Z]/.test(pw)) kinds++;
  if (/[0-9]/.test(pw)) kinds++;
  if (/[^A-Za-z0-9]/.test(pw)) kinds++;
  if (kinds < 2) return "密码需包含大小写字母、数字、特殊字符中的至少两类";
  return null;
}

// 登录/找回标识：邮箱或用户名，归一化后查库，查不到返回 null
async function resolveLogin(env, identifier) {
  const s = String(identifier == null ? "" : identifier).trim();
  if (!s) return null;
  if (EMAIL_RE.test(s.toLowerCase())) return getUserByEmail(env, s.toLowerCase());
  const uname = normUsername(s);
  if (uname) return getUserByUsername(env, uname);
  return null;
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
    if (path === "/api/auth/check-code" && request.method === "POST") return checkCodeOnly(request, env);
    if (path === "/api/auth/register" && request.method === "POST") return register(request, env);
    if (path === "/api/auth/login" && request.method === "POST") return login(request, env);
    if (path === "/api/auth/forgot-code" && request.method === "POST") return forgotCode(request, env);
    if (path === "/api/auth/reset-password" && request.method === "POST") return resetPassword(request, env);
    if (path === "/api/auth/me" && request.method === "GET") return me(request, env);
    if (path === "/api/auth/profile" && request.method === "PATCH") return updateProfile(request, env);

    return json(404, { detail: "Not Found" });
  },
};

// ---------- POST /api/auth/check-code（第一步预检：只读校验验证码，不消费） ----------
async function checkCodeOnly(request, env) {
  const body = await readBody(request);
  const email = normEmail(body && body.email);
  if (!email) return json(422, { detail: "邮箱格式不正确" });
  const code = typeof body.code === "string" ? body.code.trim() : "";
  const purpose = body.purpose === "reset" ? "reset" : "register";
  const v = await checkCode(env, email, code, purpose);
  if (!v.ok) return json(400, { detail: v.message });
  return json(200, { ok: true });
}

// ---------- POST /api/auth/send-code（注册验证码） ----------
async function sendCode(request, env) {
  const body = await readBody(request);
  const email = normEmail(body && body.email);
  if (!email) return json(422, { detail: "邮箱格式不正确" });

  const existing = await getUserByEmail(env, email);
  if (existing) return json(409, { detail: "该邮箱已注册，请直接登录" });

  const ip = clientIp(request);
  const ipHour = await checkRate(env, "send_code_ip_h", ip, 10, 3600, "该网络发送验证码");
  if (!ipHour.ok) return json(429, { detail: ipHour.reason });
  const ipDay = await checkRate(env, "send_code_ip_d", ip, 25, 86400, "该网络今日发送验证码");
  if (!ipDay.ok) return json(429, { detail: ipDay.reason });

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
      purpose: "register",
    });
  } catch (err) {
    await invalidate(env, email); // 发信失败：作废已生成的码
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

  const pwErr = passwordError(body.password);
  if (pwErr) return json(422, { detail: pwErr });

  if (typeof body.code !== "string" || body.code.length !== 6) {
    return json(422, { detail: "验证码需为 6 位数字" });
  }

  const username = normUsername(body.username);
  if (!username) {
    return json(422, { detail: "用户名格式不正确（4-16 位小写字母、数字或下划线，不可使用保留名）" });
  }

  let nickname = body.nickname;
  if (nickname != null) {
    if (typeof nickname !== "string") return json(422, { detail: "昵称格式不正确" });
    const trimmed = nickname.trim();
    if (trimmed.length > 32) return json(422, { detail: "昵称最长 32 字符" });
    nickname = trimmed;
  }

  const ip = clientIp(request);
  const ipDay = await checkRate(env, "register_ip_d", ip, 8, 86400, "该网络今日注册");
  if (!ipDay.ok) return json(429, { detail: ipDay.reason });

  const existingEmail = await getUserByEmail(env, email);
  if (existingEmail) return json(409, { detail: "该邮箱已注册，请直接登录" });

  const existingUsername = await getUserByUsername(env, username);
  if (existingUsername) return json(409, { detail: "用户名已被占用，请更换" });

  const v = await verifyCode(env, email, body.code, "register");
  if (!v.ok) return json(400, { detail: v.message });

  const finalNickname = (nickname || email.split("@")[0]).slice(0, 32);
  const userId = await createUser(env, {
    email,
    username,
    password_hash: await hashPassword(body.password),
    nickname: finalNickname,
    email_verified: true, // 验证码通过即视为已验证
    is_admin: false,
    status: "active",
    created_at: new Date().toISOString().replace(/\.\d{3}Z$/, ""),
  });

  const token = await createToken(userId, finalNickname, env.DEMU_JWT_SECRET, JWT_EXPIRE_MINUTES, 1);
  return json(200, { token, email, username, nickname: finalNickname });
}

// ---------- POST /api/auth/login（邮箱或用户名） ----------
async function login(request, env) {
  const body = await readBody(request);
  if (!body || typeof body !== "object") return json(422, { detail: "请求体格式不正确" });

  const user = await resolveLogin(env, body.identifier || body.email);
  const password = typeof body.password === "string" ? body.password : "";
  if (!user || !(await verifyPassword(password, user.password_hash))) {
    return json(401, { detail: "账号或密码错误" });
  }
  if (user.status !== "active") return json(403, { detail: "账户已被禁用" });

  const token = await createToken(user.id, user.nickname, env.DEMU_JWT_SECRET, JWT_EXPIRE_MINUTES, user.token_version);
  return json(200, { token, email: user.email, username: user.username, nickname: user.nickname });
}

// ---------- POST /api/auth/forgot-code（重置密码验证码，防枚举） ----------
async function forgotCode(request, env) {
  const body = await readBody(request);
  const user = await resolveLogin(env, body && (body.identifier || body.email));

  // 账号不存在：不发信、不暴露是否注册，返回与成功一致的提示
  if (!user) {
    return json(200, { ok: true, message: "若该账号已注册，重置验证码已发送到绑定邮箱" });
  }

  const ipHour = await checkRate(env, "forgot_ip_h", clientIp(request), 5, 3600, "该网络找回密码");
  if (!ipHour.ok) return json(429, { detail: ipHour.reason });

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
      purpose: "reset",
    });
  } catch (err) {
    await invalidate(env, user.email);
    const detail =
      err instanceof MailError ? err.message : `邮件发送失败（${(err && err.name) || "未知错误"}），请稍后再试`;
    return json(502, { detail });
  }

  return json(200, { ok: true, message: "验证码已发送，请查收邮箱（10 分钟内有效）" });
}

// ---------- POST /api/auth/reset-password ----------
async function resetPassword(request, env) {
  const body = await readBody(request);
  if (!body || typeof body !== "object") return json(422, { detail: "请求体格式不正确" });

  const user = await resolveLogin(env, body.identifier || body.email);
  if (!user) return json(400, { detail: "验证码错误或账号不存在" });

  const pwErr = passwordError(body.password);
  if (pwErr) return json(422, { detail: pwErr });
  if (typeof body.code !== "string" || body.code.length !== 6) {
    return json(422, { detail: "验证码需为 6 位数字" });
  }

  const v = await verifyCode(env, user.email, body.code, "reset");
  if (!v.ok) return json(400, { detail: v.message });

  await updatePasswordHash(env, user.id, await hashPassword(body.password));
  await bumpTokenVersion(env, user.id); // 旧会话全部失效
  const fresh = await getUserById(env, user.id);

  const token = await createToken(user.id, fresh.nickname, env.DEMU_JWT_SECRET, JWT_EXPIRE_MINUTES, fresh.token_version);
  return json(200, { token, email: user.email, username: user.username, nickname: user.nickname });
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
  if (payload.v !== user.token_version) return json(401, { detail: "登录已过期，请重新登录" });

  return json(200, {
    id: user.id,
    email: user.email,
    username: user.username,
    nickname: user.nickname,
    avatar: user.avatar,
    email_verified: user.email_verified,
    is_admin: user.is_admin,
    created_at: user.created_at,
  });
}

// ---------- PATCH /api/auth/profile（修改昵称） ----------
async function updateProfile(request, env) {
  const auth = request.headers.get("Authorization") || "";
  if (!auth.startsWith("Bearer ")) return json(401, { detail: "未登录" });

  const payload = await decodeToken(auth.slice(7).trim(), env.DEMU_JWT_SECRET);
  if (!payload) return json(401, { detail: "登录已过期，请重新登录" });

  const sub = String(payload.sub == null ? "" : payload.sub);
  if (!/^\d+$/.test(sub)) return json(401, { detail: "无效凭证" });

  const user = await getUserById(env, Number(sub));
  if (!user) return json(401, { detail: "用户不存在" });
  if (user.status !== "active") return json(403, { detail: "账户已被禁用" });
  if (payload.v !== user.token_version) return json(401, { detail: "登录已过期，请重新登录" });

  const body = await readBody(request);
  if (!body || typeof body !== "object") return json(422, { detail: "请求体格式不正确" });

  const touchesNickname = body.nickname !== undefined;
  const touchesAvatar = body.avatar !== undefined;
  if (!touchesNickname && !touchesAvatar) return json(422, { detail: "没有需要更新的内容" });

  if (touchesNickname) {
    if (typeof body.nickname !== "string") return json(422, { detail: "昵称格式不正确" });
    const nickname = body.nickname.trim();
    if (nickname.length > 32) return json(422, { detail: "昵称最长 32 字符" });
    await updateNickname(env, user.id, nickname || null);
  }

  if (touchesAvatar) {
    // 只接受 data URL 图片或 null（清空）；限制 200KB，防止把 D1 单行撑爆
    if (body.avatar === null) {
      await updateAvatar(env, user.id, null);
    } else {
      if (typeof body.avatar !== "string") return json(422, { detail: "头像格式不正确" });
      const data = body.avatar.trim();
      if (!/^data:image\/(png|jpeg|jpg|webp);base64,/i.test(data)) {
        return json(422, { detail: "头像必须是图片 data URL" });
      }
      if (data.length > 200 * 1024) return json(413, { detail: "头像太大，请换一张（上限 200KB）" });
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
    created_at: fresh.created_at,
  });
}
