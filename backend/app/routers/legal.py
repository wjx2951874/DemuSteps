# -*- coding: utf-8 -*-
"""统一法律文本：网页端、安卓端和法务页面共用同一份 JSON。

设计约束：
- 每次请求都重新读取 legal_docs.json，避免进程内缓存导致“改了不生效”。
- 所有响应强制 no-store，客户端不得缓存旧版本。
- 网页端登录页、安卓登录页、独立法律页面读取同一份内容。
"""
from __future__ import annotations

import hashlib
import html
import json
from pathlib import Path

from fastapi import APIRouter, HTTPException, Response
from fastapi.responses import HTMLResponse

router = APIRouter(tags=["legal"])

LEGAL_PATH = Path(__file__).resolve().parent.parent / "legal_docs.json"

NO_STORE = {
    "Cache-Control": "no-store, no-cache, must-revalidate, max-age=0",
    "Pragma": "no-cache",
    "Expires": "0",
}

DOC_ORDER = ("account", "steps", "privacy")
DOC_LABELS = {
    "account": "账户协议",
    "steps": "刷步协议",
    "privacy": "隐私政策",
}


def _load() -> dict:
    try:
        raw = LEGAL_PATH.read_text(encoding="utf-8")
        data = json.loads(raw)
    except FileNotFoundError:
        raise HTTPException(status_code=404, detail="法律文本尚未配置")
    except json.JSONDecodeError as exc:
        raise HTTPException(status_code=500, detail=f"法律文本格式错误：{exc}")
    data["_raw_sha256"] = hashlib.sha256(raw.encode("utf-8")).hexdigest()
    return data


def _document(slug: str) -> tuple[dict, dict]:
    data = _load()
    docs = data.get("documents") or {}
    doc = docs.get(slug)
    if not doc:
        raise HTTPException(status_code=404, detail="法律文本不存在")
    return data, doc


def _public_doc(data: dict, slug: str, doc: dict) -> dict:
    return {
        "slug": slug,
        "title": doc.get("title", ""),
        "body": doc.get("body", ""),
        "version": data.get("version", ""),
        "effective_date": data.get("effective_date", ""),
        "owner": data.get("owner", ""),
        "contact": data.get("contact", ""),
        "sha256": data["_raw_sha256"],
    }


@router.get("/api/legal")
def legal_index(response: Response):
    data = _load()
    docs = data.get("documents") or {}
    response.headers.update(NO_STORE)
    return {
        "version": data.get("version", ""),
        "effective_date": data.get("effective_date", ""),
        "sha256": data["_raw_sha256"],
        "documents": [
            _public_doc(data, slug, docs[slug])
            for slug in DOC_ORDER
            if slug in docs
        ],
    }


@router.get("/api/legal/{slug}")
def legal_document(slug: str, response: Response):
    data, doc = _document(slug)
    response.headers.update(NO_STORE)
    return _public_doc(data, slug, doc)


def _nav(active: str) -> str:
    parts = []
    for slug in DOC_ORDER:
        cls = "nav-link active" if slug == active else "nav-link"
        parts.append(f'<a class="{cls}" href="/legal/{slug}">{DOC_LABELS[slug]}</a>')
    return "".join(parts)


def _page(data: dict, slug: str, doc: dict, embedded: bool = False, fg: str = "", bg: str = "") -> str:
    title = html.escape(doc.get("title", "Demu 法律文本"))
    body = html.escape(doc.get("body", ""))
    version = html.escape(str(data.get("version", "")))
    effective = html.escape(str(data.get("effective_date", "")))
    contact = html.escape(str(data.get("contact", "support@handemu.com")))

    if embedded:
        # 客户端可传入主题色（6 位 hex，不带 #），让 WebView 与原生弹窗配色一致。
        import re
        text_color = f"#{fg}" if re.fullmatch(r"[0-9a-fA-F]{6}", fg or "") else ""
        bg_color = f"#{bg}" if re.fullmatch(r"[0-9a-fA-F]{6}", bg or "") else "transparent"
        text_css = f"color:{text_color};" if text_color else "color:var(--text);"
        return f"""<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="color-scheme" content="light dark">
<title>{title}</title>
<style>
:root {{ --text:#111318; --brand:#4f6ef7; }}
@media (prefers-color-scheme: dark) {{ :root {{ --text:#f4f5f7; --brand:#8fa2ff; }} }}
* {{ box-sizing:border-box; }}
html,body {{ margin:0; padding:0; background:{bg_color}; }}
body {{ {text_css} font-family:-apple-system,BlinkMacSystemFont,"Segoe UI","PingFang SC","Hiragino Sans GB","Microsoft YaHei",sans-serif; }}
.body {{ white-space:pre-wrap; overflow-wrap:anywhere; font-size:14.5px; line-height:1.85; padding:0; }}
</style>
</head>
<body><div class="body">{body}</div></body>
</html>"""

    return f"""<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="color-scheme" content="light dark">
<title>{title} · Demu</title>
<style>
:root {{
  --bg: #f5f6f8; --card: #ffffff; --text: #111318; --muted: #6b7280;
  --line: rgba(17,19,24,.10); --brand: #4f6ef7; --brand-soft: rgba(79,110,247,.10);
}}
@media (prefers-color-scheme: dark) {{
  :root {{ --bg:#0b0c0f; --card:#16181d; --text:#f4f5f7; --muted:#9aa0aa;
           --line:rgba(255,255,255,.10); --brand:#8fa2ff; --brand-soft:rgba(143,162,255,.14); }}
}}
* {{ box-sizing: border-box; }}
html {{ -webkit-text-size-adjust:100%; }}
body {{ margin:0; background:var(--bg); color:var(--text); font-family:-apple-system,BlinkMacSystemFont,"Segoe UI","PingFang SC","Hiragino Sans GB","Microsoft YaHei",sans-serif; }}
a {{ color:var(--brand); text-decoration:none; }}
.wrap {{ max-width: 780px; margin: 0 auto; padding: 20px 18px 44px; }}
.top {{ display:flex; align-items:center; justify-content:space-between; gap:12px; margin-bottom:18px; }}
.brand {{ display:flex; align-items:center; gap:10px; font-weight:700; letter-spacing:.2px; }}
.mark {{ width:30px; height:30px; border-radius:10px; display:grid; place-items:center; color:#fff; background:linear-gradient(135deg,#4f6ef7,#8a5cf6); font-weight:800; }}
.back {{ font-size:13px; color:var(--muted); }}
.nav {{ display:flex; gap:8px; overflow:auto; padding-bottom:2px; margin-bottom:18px; }}
.nav-link {{ flex:0 0 auto; padding:7px 12px; border-radius:999px; background:var(--card); border:1px solid var(--line); color:var(--muted); font-size:13px; }}
.nav-link.active {{ background:var(--brand-soft); border-color:transparent; color:var(--brand); font-weight:600; }}
.card {{ background:var(--card); border:1px solid var(--line); border-radius:20px; padding:22px 20px 26px; box-shadow:0 8px 30px rgba(0,0,0,.04); }}
h1 {{ margin:0 0 8px; font-size:24px; line-height:1.3; letter-spacing:-.3px; }}
.meta {{ display:flex; flex-wrap:wrap; gap:8px 16px; color:var(--muted); font-size:12.5px; margin-bottom:18px; }}
.body {{ white-space:pre-wrap; overflow-wrap:anywhere; font-size:15px; line-height:1.95; color:var(--text); }}
.body::selection {{ background:var(--brand-soft); }}
.foot {{ margin-top:18px; color:var(--muted); font-size:12px; text-align:center; line-height:1.8; }}
.notice {{ margin-top:18px; padding:12px 14px; border-radius:14px; background:var(--brand-soft); color:var(--muted); font-size:12.5px; line-height:1.8; }}
@media (max-width:520px) {{ .wrap {{ padding:16px 14px 34px; }} .card {{ padding:18px 16px 22px; border-radius:16px; }} h1 {{ font-size:21px; }} .body {{ font-size:14.5px; }} }}
</style>
</head>
<body>
<main class="wrap">
  <div class="top">
    <a class="brand" href="/"><span class="mark">D</span><span>Demu</span></a>
    <a class="back" href="/">返回应用</a>
  </div>
  <nav class="nav">{_nav(slug)}</nav>
  <article class="card">
    <h1>{title}</h1>
    <div class="meta"><span>版本 {version}</span><span>生效日期 {effective}</span><span>Demu 个人项目</span></div>
    <div class="body">{body}</div>
  </article>
  <div class="notice">本页面为 Demu 统一法律文本的唯一发布入口。网页端与安卓端读取同一版本，更新后即时生效，不缓存旧版。</div>
  <div class="foot">联系邮箱 {contact}<br>© 2026 Demu</div>
</main>
</body>
</html>"""


@router.get("/legal", response_class=HTMLResponse)
def legal_home():
    data = _load()
    docs = data.get("documents") or {}
    return HTMLResponse(_page(data, "account", docs.get("account", {}), embedded=False), headers=NO_STORE)


@router.get("/legal/{slug}", response_class=HTMLResponse)
def legal_page(slug: str, embedded: bool = False, fg: str = "", bg: str = ""):
    data, doc = _document(slug)
    return HTMLResponse(_page(data, slug, doc, embedded=embedded, fg=fg, bg=bg), headers=NO_STORE)
