// DemuSteps 静态站点 Worker —— 网页/手册/安装单/文案库/一键刷步 全部不依赖 VPS
// 文件存在 Cloudflare KV（键 = 路径），/api/* 透传到 step.handemu.com
const ORIGIN = "https://step.handemu.com";
const TYPES = {
  html: "text/html; charset=utf-8",
  js: "application/javascript; charset=utf-8",
  css: "text/css; charset=utf-8",
  json: "application/json; charset=utf-8",
  svg: "image/svg+xml",
  png: "image/png",
  jpg: "image/jpeg",
  ico: "image/x-icon",
  txt: "text/plain; charset=utf-8",
  webmanifest: "application/manifest+json",
};

function typeOf(path) {
  const ext = path.split(".").pop().toLowerCase();
  return TYPES[ext] || "application/octet-stream";
}

export default {
  async fetch(req, env) {
    const url = new URL(req.url);

    if (url.pathname.startsWith("/api/")) {
      const target = ORIGIN + url.pathname + url.search;
      const init = { method: req.method, headers: req.headers, body: ["GET", "HEAD"].includes(req.method) ? undefined : req.body };
      return fetch(target, init);
    }

    let key = url.pathname.replace(/^\/+/, "");
    if (key === "") key = "index.html";
    else if (key.endsWith("/")) key += "index.html";

    let body = await env.WEB.get(key, "arrayBuffer");
    if (body === null && !key.includes(".")) {
      body = await env.WEB.get(key + "/index.html", "arrayBuffer");
      if (body !== null) key = key + "/index.html";
    }
    if (body === null) {
      const idx = await env.WEB.get("index.html", "arrayBuffer");
      if (idx !== null && !key.includes(".")) {
        return new Response(idx, { headers: { "content-type": TYPES.html } });
      }
      return new Response("404 没这个页面", { status: 404, headers: { "content-type": "text/plain; charset=utf-8" } });
    }
    return new Response(body, {
      headers: {
        "content-type": typeOf(key),
        "cache-control": key.endsWith(".html") ? "public, max-age=60" : "public, max-age=86400",
        "access-control-allow-origin": "*",
      },
    });
  },
};
