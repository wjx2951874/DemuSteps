// DemuAccount (Demu 账户) Worker - 注册验证码：生成/存储/校验/限流（D1 共享存储）
// 语义与 demu-auth (Python, demu_auth/verify.py) 一致：
//   - 6 位数字，10 分钟有效
//   - 同邮箱 60 秒内不可重发，每日最多 10 封
//   - 最多错 5 次作废
// 说明：早期版本用 isolate 进程内存存储；Cloudflare 请求会落到不同 isolate，记录不共享，
// 故改为 D1 表 verify_codes（migration 0002）。接口行为与错误文案保持不变。

const VERIFY_CODE_TTL_SECONDS = 600;        // 10 分钟
const VERIFY_CODE_MAX_ATTEMPTS = 5;         // 最多尝试 5 次
const VERIFY_CODE_RESEND_INTERVAL = 60;     // 60 秒内不可重发
const VERIFY_CODE_DAILY_LIMIT = 10;         // 同邮箱每日最多 10 封

function today() {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

async function getRow(env, email) {
  return env.DB.prepare("SELECT * FROM verify_codes WHERE email = ?").bind(email).first();
}

// 发送前检查：60s 间隔 + 每日上限。返回 { ok, reason }
export async function canSend(env, email) {
  const now = Math.floor(Date.now() / 1000);
  const row = await getRow(env, email);
  if (!row) return { ok: true, reason: null };
  if (now - row.last_sent_at < VERIFY_CODE_RESEND_INTERVAL) {
    const wait = Math.ceil(VERIFY_CODE_RESEND_INTERVAL - (now - row.last_sent_at));
    return { ok: false, reason: `发送过于频繁，请 ${wait} 秒后再试` };
  }
  if (row.sent_date === today() && row.daily_count >= VERIFY_CODE_DAILY_LIMIT) {
    return { ok: false, reason: "该邮箱今日发送次数已达上限，请明天再试" };
  }
  return { ok: true, reason: null };
}

// 生成并保存新验证码（覆盖旧码），返回验证码。purpose: "register" 注册 / "reset" 重置密码，二者互不通用。
export async function issue(env, email, purpose = "register") {
  const code = String(Math.floor(100000 + Math.random() * 900000));
  const now = Math.floor(Date.now() / 1000);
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
  )
    .bind(email, code, now + VERIFY_CODE_TTL_SECONDS, now, date, dailyCount, purpose)
    .run();
  return code;
}

// 校验验证码。通过后删除记录。返回 { ok, message }。purpose 不一致（注册码拿去重置或反之）按错误码处理。
export async function verifyCode(env, email, code, purpose = "register") {
  const now = Math.floor(Date.now() / 1000);
  const row = await getRow(env, email);
  if (!row) return { ok: false, message: "请先获取验证码" };
  if (now > row.expires_at) {
    await invalidate(env, email);
    return { ok: false, message: "验证码已过期，请重新获取" };
  }
  if (row.attempts >= VERIFY_CODE_MAX_ATTEMPTS) {
    await invalidate(env, email);
    return { ok: false, message: "验证码错误次数过多，请重新获取" };
  }
  if (row.purpose !== purpose) {
    return { ok: false, message: "验证码错误" };
  }
  if (String(code || "").trim() !== row.code) {
    await env.DB.prepare("UPDATE verify_codes SET attempts = attempts + 1 WHERE email = ?")
      .bind(email)
      .run();
    return { ok: false, message: "验证码错误" };
  }
  await invalidate(env, email);
  return { ok: true, message: null };
}

// 只读预检：只比对验证码是否正确，不删除记录、不计错误次数，供第一步提交前校验。
// 真正的有效性以注册/重置接口里的 verifyCode 为准；预检通过不消费验证码。
export async function checkCode(env, email, code, purpose = "register") {
  const now = Math.floor(Date.now() / 1000);
  const row = await getRow(env, email);
  if (!row) return { ok: false, message: "请先获取验证码" };
  if (now > row.expires_at) return { ok: false, message: "验证码已过期，请重新获取" };
  if (row.purpose !== purpose) return { ok: false, message: "验证码错误" };
  if (String(code || "").trim() !== row.code) return { ok: false, message: "验证码错误" };
  return { ok: true, message: null };
}


// ---------- IP 维度滚动限流（D1 共享，防「换邮箱批量注册」） ----------
// 说明：邮箱维度只能拦住「同一个邮箱反复发码」，拦不住「换邮箱批量注册」；
// 注册入口需要按来源 IP 计数。IP 只以「加盐 SHA-256 前 16 字节」入库，不存明文。

export function clientIp(request) {
  const h = request.headers;
  const raw = (h.get("CF-Connecting-IP") || h.get("X-Forwarded-For") || "") || "";
  const first = raw.split(",")[0].trim();
  return first || "0.0.0.0";
}

async function ipHash(env, ip) {
  const salt = String(env.DEMU_JWT_SECRET || "demu-rate");
  const buf = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(`${salt}|${ip}`));
  return Array.from(new Uint8Array(buf)).slice(0, 16)
    .map((b) => b.toString(16).padStart(2, "0")).join("");
}

function human(windowSeconds) {
  return windowSeconds >= 86400
    ? `${Math.round(windowSeconds / 86400)} 天`
    : windowSeconds >= 3600
      ? `${Math.round(windowSeconds / 3600)} 小时`
      : `${windowSeconds} 秒`;
}

// 固定窗口计数。返回 { ok, reason }；超限时给出等待时间。
export async function checkRate(env, bucket, ip, limit, windowSeconds, label) {
  const now = Math.floor(Date.now() / 1000);
  const key = `${bucket}:${await ipHash(env, ip)}`;
  const row = await env.DB.prepare("SELECT window_start, count FROM rate_limits WHERE key = ?")
    .bind(key).first();
  let start = row ? row.window_start : now;
  let count = row ? row.count : 0;
  if (!row || now - start >= windowSeconds) {
    start = now;
    count = 0;
  }
  if (count >= limit) {
    const wait = Math.max(1, start + windowSeconds - now);
    const text = wait >= 3600 ? `${Math.ceil(wait / 3600)} 小时` : wait >= 60 ? `${Math.ceil(wait / 60)} 分钟` : `${wait} 秒`;
    return { ok: false, reason: `${label}过于频繁（上限 ${limit} 次/${human(windowSeconds)}），请 ${text}后再试` };
  }
  await env.DB.prepare(
    `INSERT INTO rate_limits (key, window_start, count, updated_at) VALUES (?, ?, ?, ?)
     ON CONFLICT(key) DO UPDATE SET window_start = excluded.window_start,
       count = excluded.count, updated_at = excluded.updated_at`
  ).bind(key, start, count + 1, now).run();
  return { ok: true, reason: null };
}

// 发信失败时作废已生成的验证码
export async function invalidate(env, email) {
  await env.DB.prepare("DELETE FROM verify_codes WHERE email = ?").bind(email).run();
}
