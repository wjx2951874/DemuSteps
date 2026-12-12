# -*- coding: utf-8 -*-
"""Demu 刷步 - FastAPI 应用入口"""
import logging
import time
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse, PlainTextResponse
from fastapi.middleware.cors import CORSMiddleware
from fastapi.staticfiles import StaticFiles

from demu_auth.database import init_db

from app.config import WEB_DIR
from app.database import ensure_schema
from app.routers import accounts, admin, admin_ops, automation, demupay, group, legal, legacy, points, remote, shortcut, steps
from app.scheduler import start_scheduler, stop_scheduler
from app import remote_config

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")


@asynccontextmanager
async def lifespan(app: FastAPI):
    init_db()
    ensure_schema()
    # 启动即加载远程规则，保证进程内常量与库里一致
    try:
        remote_config.sync(remote_config.load())
    except Exception as e:  # 配置异常不能拦住启动
        logging.getLogger("demu.remote").warning("启动加载远程配置失败：%s", e)
    start_scheduler()
    yield
    stop_scheduler()


app = FastAPI(title="Demu 刷步", version="0.5.0-beta", lifespan=lifespan)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)

# 账户体系由独立 DemuAccount 服务承担（https://account.handemu.com），
# 本服务不再挂载 /api/auth/*，仅验签其签发的 JWT（见 app.deps）。
app.include_router(accounts.router)
app.include_router(steps.router)
app.include_router(shortcut.router)
app.include_router(legacy.router)
app.include_router(automation.router)
app.include_router(points.router)
app.include_router(demupay.router)
app.include_router(admin.router)
app.include_router(admin_ops.router)
app.include_router(remote.router)
app.include_router(legal.router)
app.include_router(group.router)


@app.middleware("http")
async def _remote_config_ttl(request, call_next):
    """每分钟最多一次：读库 → 回写模块常量，做到「后台改完规则，线上真的按新规则算」"""
    if request.url.path.startswith("/api/"):
        try:
            remote_config.refresh_if_stale()
        except Exception:
            pass
    return await call_next(request)


_BOOT_TS = time.time()  # 进程启动时刻，用于健康检查的启动宽限期


@app.get("/api/health", tags=["system"])
def health():
    """健康检查：除了进程活着，还要确认调度线程最近 5 分钟跑成功过。

    tick 每 60 秒一轮，一旦调度线程死掉/卡住，这里会转成 503，方便外部监控发现。
    """
    from fastapi.responses import JSONResponse

    from app.scheduler import job_health

    jobs = job_health()
    tick = jobs.get("tick", {})
    ago = tick.get("last_ok_ago")
    # 刚启动的头 2 分钟还没跑过一轮 tick，属正常，给宽限期避免误报
    booting = ago is None and (time.time() - _BOOT_TS) < 120
    if (ago is None and not booting) or (ago is not None and ago > 300):
        return JSONResponse(status_code=503, content={
            "status": "degraded", "service": "demu-steps", "jobs": jobs,
        })
    return {"status": "ok", "service": "demu-steps", "jobs": jobs}


@app.middleware("http")
async def no_cache_html(request, call_next):
    """网页单页内联全部 JS/CSS：HTML 一律不缓存，确保用户每次刷新都拿到最新版"""
    response = await call_next(request)
    if request.url.path in ("/", "") or request.url.path.endswith(".html"):
        response.headers["Cache-Control"] = "no-cache, no-store, must-revalidate"
    return response


# 账户服务反向代理：网页端直连 account.handemu.com 会被 CORS 预检拦掉（该服务 OPTIONS 返回 503），
# 这里做同源转发，网页端把 account.handemu.com 的请求改写成 /api/account-proxy/...
ACCOUNT_BASE = "https://account.handemu.com"

@app.api_route(
    "/api/account-proxy/{path:path}",
    methods=["GET", "POST", "PATCH", "PUT", "DELETE", "OPTIONS"],
    include_in_schema=False,
)
async def _account_proxy(path: str, request: Request):
    import requests as _rq
    from fastapi.responses import Response as _Resp
    from starlette.concurrency import run_in_threadpool

    url = f"{ACCOUNT_BASE}/api/{path}"
    fwd = {
        k: v
        for k, v in request.headers.items()
        if k.lower() in ("content-type", "authorization", "x-client", "accept", "user-agent")
    }
    raw = await request.body()

    def _send():
        return _rq.request(
            request.method,
            url,
            headers=fwd,
            params=dict(request.query_params),
            data=raw if request.method in ("POST", "PATCH", "PUT") else None,
            timeout=30,
        )

    try:
        resp = await run_in_threadpool(_send)
    except Exception as exc:  # 网络失败按 502 返回，前端会展示可读错误
        return _Resp(content=f'{{"detail":"account service unreachable: {exc}"}}'.encode(),
                     status_code=502, media_type="application/json")
    return _Resp(
        content=resp.content,
        status_code=resp.status_code,
        media_type=resp.headers.get("content-type", "application/json"),
    )


# wasm 预压缩直传：跨境带宽很贵，gzip 后 13.5MB -> 约 5MB，
# 且带 Content-Length，客户端能做准确进度（代价是不可 Range 续传）
if WEB_DIR.is_dir():
    from fastapi.responses import FileResponse
    from fastapi import Request

    @app.get("/{name}.wasm", include_in_schema=False)
    async def _wasm(name: str, request: Request):
        raw = WEB_DIR / f"{name}.wasm"
        if not raw.is_file():
            return JSONResponse({"detail": "Not Found"}, status_code=404)
        gz = WEB_DIR / f"{name}.wasm.gz"
        br = WEB_DIR / f"{name}.wasm.br"
        accepts = (request.headers.get("accept-encoding", "") or "").lower()
        headers = {"Cache-Control": "no-cache, must-revalidate", "Vary": "Accept-Encoding"}
        # brotli 比 gzip 再小 23%（13.5MB -> 3.7MB），所有主流浏览器都支持
        if br.is_file() and "br" in accepts:
            headers["Content-Encoding"] = "br"
            return FileResponse(str(br), media_type="application/wasm", headers=headers)
        if gz.is_file() and "gzip" in accepts:
            headers["Content-Encoding"] = "gzip"
            return FileResponse(str(gz), media_type="application/wasm", headers=headers)
        return FileResponse(str(raw), media_type="application/wasm", headers=headers)


# 网页端（HyperOS 风格单页）由 FastAPI 托管；必须保持在所有 API 路由之后
if WEB_DIR.is_dir():
    # Wasm 产物（/miuix/ Miuix Web 预览）需要正确的 MIME，否则浏览器拒绝流式实例化
    import mimetypes as _mt
    _mt.add_type("application/wasm", ".wasm")
    # 字体必须给真正的字体 MIME：skiko(Skia) 会先看 Content-Type，octet-stream 会被当成无效字体丢弃，
    # 表现就是「页面自带的字体不生效 → 中文全方块」
    _mt.add_type("font/ttf", ".ttf")
    _mt.add_type("font/otf", ".otf")
    _mt.add_type("font/woff2", ".woff2")
    app.mount("/", StaticFiles(directory=str(WEB_DIR), html=True), name="web")


@app.exception_handler(RequestValidationError)
async def _validation_error_handler(request: Request, exc: RequestValidationError):
    """参数校验失败统一返回一句中文，别让客户端弹出英文 JSON"""
    first = (exc.errors() or [{}])[0]
    field = None
    for part in (first.get("loc") or []):
        if part not in ("body", "query", "path"):
            field = part
    msg = str(first.get("msg") or "")
    typ = str(first.get("type") or "")
    limit = None
    ctx = first.get("ctx") or {}
    for key in ("min_length", "max_length", "ge", "le"):
        if key in ctx:
            limit = ctx[key]
            break
    if "min_length" in typ or "too_short" in typ:
        friendly = f"内容太短，至少需要 {limit} 位" if limit is not None else "内容太短"
    elif "max_length" in typ or "too_long" in typ:
        friendly = f"内容太长，最多 {limit} 位" if limit is not None else "内容太长"
    elif typ == "missing":
        friendly = "缺少必填内容"
    elif "int" in typ or "float" in typ:
        friendly = "需要填写数字"
    elif "email" in typ:
        friendly = "邮箱格式不正确"
    elif "greater" in typ or "less" in typ:
        friendly = "数值超出允许范围"
    else:
        friendly = "参数不正确"
    detail = f"{friendly}（{field}）" if field else friendly
    return JSONResponse(status_code=400, content={"detail": detail})


@app.exception_handler(Exception)
async def _unhandled_error_handler(request: Request, exc: Exception):
    """兜底：未捕获异常不要甩给客户端一句英文 Internal Server Error。

    快捷指令是纯文本客户端，500 的纯文本 body 会被原样弹成「Internal Server Error」——
    用户根本不知道哪里坏了。这里统一转成「[失败] …」，并把异常类型写进日志便于定位。
    """
    logging.getLogger("demu").exception("未捕获异常 %s %s", request.method, request.url.path)
    msg = f"[失败]\n服务内部异常（{type(exc).__name__}），已记录日志，请稍后重试"
    if request.url.path.startswith("/api/shortcut"):
        return PlainTextResponse(msg, status_code=200, media_type="text/plain; charset=utf-8")
    return JSONResponse(status_code=500, content={"detail": msg})
