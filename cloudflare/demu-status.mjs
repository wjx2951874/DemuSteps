// DemuSteps 状态/公告 Worker —— 不依赖 VPS，数据存在 Cloudflare KV
// 路由：
//   GET  /api/shortcut/status   快捷指令读的状态（纯 JSON）
//   GET  /status                同上（短路径）
//   GET  /edit                  手机上可用的编辑页（?key=）
//   POST /api/admin/status      保存（?key= 或用 X-Admin-Key 头）
const ORIGIN = "https://step.handemu.com";

const DEFAULTS = {
  service: "ok",
  version: "0.6.9-beta",
  notice: "",
  update_url: "",
  updated_at: "2026-11-13",
  min_steps: 1000,
  max_steps: 98800,
};

function json(obj, status = 200) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "access-control-allow-origin": "*",
      "cache-control": "no-store",
    },
  });
}

async function loadStatus(env) {
  const raw = await env.STATUS.get("status.json");
  let saved = {};
  try { saved = raw ? JSON.parse(raw) : {}; } catch (_) {}
  return { ...DEFAULTS, ...saved };
}

async function probeOrigin() {
  try {
    const r = await fetch(`${ORIGIN}/api/health`, { cf: { cacheTtl: 0 }, signal: AbortSignal.timeout(4000) });
    return r.ok;
  } catch (_) {
    return false;
  }
}

function editorPage(st, key) {
  const esc = (s) => String(s ?? "").replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));
  return `<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover"/>
<meta name="theme-color" content="#0e1014"/><title>DemuSteps 状态编辑</title>
<style>
 body{margin:0;background:#0e1014;color:#eef1f6;font:15px/1.6 -apple-system,"PingFang SC",sans-serif;padding:20px 14px}
 .w{max-width:520px;margin:0 auto}
 h1{font-size:19px;margin:0 0 12px}
 label{display:block;font-size:12px;color:#98a0ae;margin:14px 0 5px}
 input,textarea,select{width:100%;box-sizing:border-box;background:#161a22;border:1px solid #2a2f3a;color:#eef1f6;
   border-radius:12px;padding:11px 12px;font:inherit;font-size:14px}
 textarea{min-height:92px;resize:vertical}
 button{width:100%;margin-top:18px;background:#3b8cff;border:0;color:#fff;border-radius:12px;padding:13px;font:inherit;font-weight:600}
 .hint{font-size:12px;color:#98a0ae;margin-top:10px;line-height:1.7}
 .ok{color:#31c46b}
</style></head><body><div class="w">
<h1>状态 / 公告</h1>
<form method="POST" action="/api/admin/status?key=${esc(key)}">
  <label>服务状态</label>
  <select name="service">
    ${["ok", "degraded", "down"].map((v) => `<option value="${v}"${st.service === v ? " selected" : ""}>${v}</option>`).join("")}
  </select>
  <label>版本号</label><input name="version" value="${esc(st.version)}" placeholder="0.7.0">
  <label>公告（快捷指令里弹的那段话）</label><textarea name="notice" placeholder="例如：刚完成了 API 升级，直接运行即可">${esc(st.notice)}</textarea>
  <label>更新链接（可选）</label><input name="update_url" value="${esc(st.update_url)}" placeholder="https://...">
  <button type="submit">保存（立即生效）</button>
</form>
<div class="hint">
  service 设成 down 后，用户手机上的快捷指令会在闸门处直接停，不发新版也能挡。<br>
  保存后 updated_at 自动写今天；读取接口 <code>/api/shortcut/status</code>。
</div>
</div></body></html>`;
}

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    const key = url.searchParams.get("key") || req.headers.get("x-admin-key") || "";

    if (url.pathname === "/api/shortcut/status" || url.pathname === "/status") {
      const st = await loadStatus(env);
      const alive = await probeOrigin();
      const out = {
        ...st,
        service: alive ? st.service : "down",
        notice: alive ? st.notice : (st.notice || "服务暂时不可用，请稍后再试"),
        endpoint: ORIGIN,
        accounts_url: `${ORIGIN}/api/shortcut/accounts`,
        run_url: `${ORIGIN}/api/shortcut/run`,
        source: "cloudflare-kv",
      };
      return json(out);
    }

    if (url.pathname === "/edit" && req.method === "GET") {
      if (key !== env.ADMIN_KEY) return new Response("需要正确的 key", { status: 403 });
      return new Response(editorPage(await loadStatus(env), key), { headers: { "content-type": "text/html; charset=utf-8" } });
    }

    if (url.pathname === "/api/admin/status" && req.method === "POST") {
      if (key !== env.ADMIN_KEY) return new Response("forbidden", { status: 403 });
      let body = {};
      const ct = (req.headers.get("content-type") || "").toLowerCase();
      if (ct.includes("application/json")) {
        body = await req.json().catch(() => ({}));
      } else {
        const fd = await req.formData().catch(() => null);
        if (fd) for (const [k, v] of fd.entries()) body[k] = v;
      }
      const st = await loadStatus(env);
      for (const k of ["service", "version", "notice", "update_url"]) {
        if (body[k] !== undefined && body[k] !== null) st[k] = String(body[k]);
      }
      st.updated_at = new Date(Date.now() + 8 * 3600 * 1000).toISOString().slice(0, 10);
      delete st.source;
      await env.STATUS.put("status.json", JSON.stringify(st));
      if (ct.includes("application/json")) return json({ ok: true, status: st });
      return Response.redirect(`${url.origin}/edit?key=${encodeURIComponent(key)}&saved=1`, 303);
    }

    return json({ error: "not found" }, 404);
  },
};
