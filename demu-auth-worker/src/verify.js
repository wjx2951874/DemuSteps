// DemuAccount (Demu 账户) Worker - 注册验证码：生成/存储/校验/限流（进程内存）
// 语义与 demu-auth (Python, demu_auth/verify.py) 一致：
//   - 6 位数字，10 分钟有效
//   - 同邮箱 60 秒内不可重发，每日最多 10 封
//   - 最多错 5 次作废
// 注意：单实例内存存储。多实例部署需换共享存储（D1/Redis），单 Worker 实例够用。

const VERIFY_CODE_TTL_SECONDS = 600;           // 10 分钟
const VERIFY_CODE_MAX_ATTEMPTS = 5;            // 最多尝试 5 次
const VERIFY_CODE_RESEND_INTERVAL = 60;        // 60 秒内不可重发
const VERIFY_CODE_DAILY_LIMIT = 10;            // 同邮箱每日最多 10 封

const store = new Map();

function today() {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

// 发送前检查：60s 间隔 + 每日上限。返回 { ok, reason }
export function canSend(email) {
  const key = email.toLowerCase();
  const now = Date.now() / 1000;
  const rec = store.get(key);
  if (!rec) return { ok: true, reason: null };
  if (now - rec.lastSentAt < VERIFY_CODE_RESEND_INTERVAL) {
    const wait = Math.ceil(VERIFY_CODE_RESEND_INTERVAL - (now - rec.lastSentAt));
    return { ok: false, reason: `发送过于频繁，请 ${wait} 秒后再试` };
  }
  if ((rec.sentDates[today()] || 0) >= VERIFY_CODE_DAILY_LIMIT) {
    return { ok: false, reason: "该邮箱今日发送次数已达上限，请明天再试" };
  }
  return { ok: true, reason: null };
}

// 生成并保存新验证码（覆盖旧码），返回验证码
export function issue(email) {
  const key = email.toLowerCase();
  const code = String(Math.floor(100000 + Math.random() * 900000));
  const now = Date.now() / 1000;
  const rec = store.get(key) || {};
  rec.code = code;
  rec.expiresAt = now + VERIFY_CODE_TTL_SECONDS;
  rec.attempts = 0;
  rec.lastSentAt = now;
  const t = today();
  rec.sentDates = rec.sentDates || {};
  rec.sentDates[t] = (rec.sentDates[t] || 0) + 1;
  store.set(key, rec);
  return code;
}

// 校验验证码。通过后删除记录。返回 { ok, message }
export function verifyCode(email, code) {
  const key = email.toLowerCase();
  const rec = store.get(key);
  if (!rec) return { ok: false, message: "请先获取验证码" };
  if (Date.now() / 1000 > rec.expiresAt) {
    store.delete(key);
    return { ok: false, message: "验证码已过期，请重新获取" };
  }
  if (rec.attempts >= VERIFY_CODE_MAX_ATTEMPTS) {
    store.delete(key);
    return { ok: false, message: "验证码错误次数过多，请重新获取" };
  }
  if (String(code || "").trim() !== rec.code) {
    rec.attempts += 1;
    store.set(key, rec);
    return { ok: false, message: "验证码错误" };
  }
  store.delete(key);
  return { ok: true, message: null };
}

// 发信失败时作废已生成的验证码
export function invalidate(email) {
  store.delete(email.toLowerCase());
}
