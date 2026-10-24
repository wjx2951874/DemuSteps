// DemuAccount (Demu 账户) Worker - 阿里云企业邮箱 SMTP 发信
// 使用 Workers connect() TCP 能力手写 SMTPS 客户端（无第三方运行时依赖）。
// 实测（2026-10）：企业版主机 smtp.qiye.aliyun.com:465（SSL，tls:true 隐式 TLS）；
// 账号即邮箱地址、密码为登录密码，直接 AUTH LOGIN 即可（后台已允许第三方客户端、关闭强制保安密码）；
// 旧文档所写 smtp.aliyun.com 为消费版主机名，企业账号在此会返回 526。
//
// 邮件：主题 【Demu 账户】验证码；落款 Demu 账户 · handemu.com；
//       MIME multipart/alternative，同时带 text/plain（兜底）与 text/html（模板），UTF-8。
import { connect } from "cloudflare:sockets";

export class MailError extends Error {}

const enc = new TextEncoder();

const b64 = (s) => {
  let bin = "";
  for (const b of enc.encode(s)) bin += String.fromCharCode(b);
  return btoa(bin);
};

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// 邮件 HTML 模板：table 布局 + 内联样式（禁止 flex/grid），宽 600px 居中圆角 16px，
// 品牌蓝 #1E6FFF，手机自适应由 max-width:100% 保证，@media 仅作增强。
// purpose: "register" 注册验证 / "reset" 重置密码，版式一致、标题与文案区分。
function renderHtml(code, ttlMinutes, purpose = "register") {
  const isReset = purpose === "reset";
  const title = isReset ? "重置您的密码" : "验证您的邮箱";
  const body = isReset
    ? "您正在重置 Demu 账户密码，请输入以下验证码完成验证："
    : "您正在使用邮箱验证码登录 Demu 账户，请输入以下验证码完成验证：";
  return `<table width="100%" cellpadding="0" cellspacing="0" style="background:#F5F7FB;padding:32px 16px;">
  <tr>
    <td align="center">
      <table width="600" cellpadding="0" cellspacing="0" style="max-width:600px;width:100%;">
        <tr>
          <td style="background:#1E6FFF;border-radius:16px 16px 0 0;padding:28px 32px 22px;">
            <span style="display:inline-block;width:14px;height:14px;border-radius:50%;background:#FFFFFF;vertical-align:middle;margin-right:8px;"></span>
            <span style="color:#FFFFFF;font-size:18px;font-weight:bold;vertical-align:middle;">Demu 账户</span>
          </td>
        </tr>
        <tr>
          <td style="background:#FFFFFF;border-radius:0 0 16px 16px;padding:36px 32px 40px;">
            <p style="margin:0 0 6px;color:#1F2329;font-size:22px;font-weight:bold;">${title}</p>
            <p style="margin:0 0 28px;color:#86909C;font-size:14px;line-height:1.6;">${body}</p>
            <p style="margin:0 0 28px;color:#1E6FFF;font-size:36px;font-weight:bold;letter-spacing:8px;text-align:center;">${code}</p>
            <p style="margin:0 0 8px;color:#86909C;font-size:13px;line-height:1.6;text-align:center;">验证码 ${ttlMinutes} 分钟内有效，如非本人操作请忽略本邮件。</p>
          </td>
        </tr>
        <tr>
          <td style="padding:20px 32px;">
            <p style="margin:0;color:#B0B7C3;font-size:12px;text-align:center;">Demu 账户 · handemu.com</p>
          </td>
        </tr>
      </table>
    </td>
  </tr>
</table>`;
}

function renderPlain(code, ttlMinutes, purpose = "register") {
  const isReset = purpose === "reset";
  const action = isReset ? "重置密码" : "注册";
  const tail = isReset
    ? "如非本人操作，请忽略本邮件，账户密码可能正在被他人尝试修改。"
    : "如非本人操作，请忽略本邮件。";
  return (
    `你好，\n\n` +
    `你在 Demu 账户 ${action}时使用的验证码是：${code}\n\n` +
    `验证码 ${ttlMinutes} 分钟内有效，请尽快输入完成${action}。\n` +
    `${tail}\n\n` +
    `—— Demu 账户（handemu.com）`
  );
}

function chunkB64(s) {
  const b = b64(s);
  const out = [];
  for (let i = 0; i < b.length; i += 76) out.push(b.slice(i, i + 76));
  return out.join("\r\n");
}

function buildMime({ from, to, subject, html, text }) {
  const boundary = `----=_demu_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 10)}`;
  const msgId = `<demu.${Date.now()}.${Math.random().toString(36).slice(2, 10)}@handemu.com>`;
  const headers = [
    "MIME-Version: 1.0",
    `Date: ${new Date().toUTCString()}`,
    `Message-ID: ${msgId}`,
    `From: Demu 账户 <${from}>`,
    `To: <${to}>`,
    `Subject: =?UTF-8?B?${b64(subject)}?=`,
    `Content-Type: multipart/alternative; boundary="${boundary}"`,
  ];
  const plainPart = [
    `--${boundary}`,
    "Content-Type: text/plain; charset=UTF-8",
    "Content-Transfer-Encoding: base64",
    "",
    chunkB64(text),
  ].join("\r\n");
  const htmlPart = [
    `--${boundary}`,
    "Content-Type: text/html; charset=UTF-8",
    "Content-Transfer-Encoding: base64",
    "",
    chunkB64(html),
  ].join("\r\n");
  return (
    headers.join("\r\n") +
    "\r\n\r\n" +
    plainPart +
    "\r\n" +
    htmlPart +
    "\r\n--" +
    boundary +
    "--\r\n"
  );
}

// 轻量 SMTP 客户端：行缓冲 + 逐行应答（支持 250- 多行应答）
class SmtpConnection {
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
      { secureTransport: "on" } // 隐式 TLS（465）；Workers 选项名为 secureTransport，非 tls
    );
    await this.socket.opened; // 等待 TCP+TLS 建立完成
    this.reader = this.socket.readable.getReader();
    this.writer = this.socket.writable.getWriter();
    this.closed = false;
    this._pump();
  }

  async _pump() {
    try {
      for (;;) {
        const { value, done } = await this.reader.read();
        if (done) break;
        this.buf += this.decoder.decode(value, { stream: true });
      }
    } catch {
      /* socket 异常：由读侧超时兜底 */
    }
    this.closed = true;
  }

  async _readLine(timeoutMs = 20000) {
    const deadline = Date.now() + timeoutMs;
    for (;;) {
      const idx = this.buf.indexOf("\r\n");
      if (idx >= 0) {
        const line = this.buf.slice(0, idx);
        this.buf = this.buf.slice(idx + 2);
        return line;
      }
      if (this.closed) throw new MailError("SMTP 连接被关闭");
      if (Date.now() > deadline) throw new MailError("SMTP 响应超时");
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
      throw new MailError(`${label}失败（${r.full.slice(0, 120)}）`);
    }
    return r.full;
  }

  async write(str) {
    await this.writer.write(enc.encode(str));
  }

  async close() {
    try {
      this.closed = true;
      await this.reader.cancel();
      await this.writer.close();
    } catch {
      /* ignore */
    }
  }
}

// 发送验证码邮件。失败抛 MailError（消息可直接作为 502 detail 返回）。
// purpose: "register" 注册验证 / "reset" 重置密码（主题与模板文案区分）。
export async function sendVerifyCode({ host, port, user, password, from, to, code, ttlMinutes, purpose = "register" }) {
  const subject = purpose === "reset" ? "【Demu 账户】重置密码验证码" : "【Demu 账户】验证码";
  const msg = buildMime({
    from,
    to,
    subject,
    html: renderHtml(code, ttlMinutes, purpose),
    text: renderPlain(code, ttlMinutes, purpose),
  });

  let conn = null;
  let stage = "connect";
  try {
    conn = new SmtpConnection(host, port);
    await conn.open();

    stage = "greeting";
    const greet = await conn._readLine();
    if (!greet.startsWith("220")) throw new MailError(`SMTP 服务器未就绪（${greet.slice(0, 120)}）`);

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
      throw new MailError(`SMTP 认证失败（${auth.code}）`);
    }

    stage = "mail";
    await conn.write(`MAIL FROM:<${from}>\r\n`);
    await conn._expect("250", "MAIL FROM");
    stage = "rcpt";
    await conn.write(`RCPT TO:<${to}>\r\n`);
    await conn._expect("250", "RCPT TO");
    stage = "data";
    await conn.write("DATA\r\n");
    await conn._expect("354", "DATA");
    await conn.write(msg + "\r\n.\r\n");
    await conn._expect("250", "DATA 发送");

    await conn.write("QUIT\r\n");
  } catch (err) {
    const cause = err instanceof MailError ? err.message : `${err && err.name ? err.name + ": " : ""}${err && err.message ? err.message : "网络错误"}`;
    throw new MailError(`[stage=${stage}] ${cause}`);
  } finally {
    if (conn) await conn.close();
  }
}
