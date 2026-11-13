# -*- coding: utf-8 -*-
"""Demu 刷步 - FastAPI 应用入口"""
import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from fastapi.staticfiles import StaticFiles

from demu_auth.database import init_db

from app.config import WEB_DIR
from app.database import ensure_schema
from app.routers import accounts, admin, automation, points, steps
from app.scheduler import start_scheduler, stop_scheduler

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")


@asynccontextmanager
async def lifespan(app: FastAPI):
    init_db()
    ensure_schema()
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
app.include_router(automation.router)
app.include_router(points.router)
app.include_router(admin.router)


@app.get("/api/health", tags=["system"])
def health():
    return {"status": "ok", "service": "demu-steps"}


@app.middleware("http")
async def no_cache_html(request, call_next):
    """网页单页内联全部 JS/CSS：HTML 一律不缓存，确保用户每次刷新都拿到最新版"""
    response = await call_next(request)
    if request.url.path in ("/", "") or request.url.path.endswith(".html"):
        response.headers["Cache-Control"] = "no-cache, no-store, must-revalidate"
    return response


# 网页端（HyperOS 风格单页）由 FastAPI 托管；必须保持在所有 API 路由之后
if WEB_DIR.is_dir():
    # Wasm 产物（/miuix/ Miuix Web 预览）需要正确的 MIME，否则浏览器拒绝流式实例化
    import mimetypes as _mt
    _mt.add_type("application/wasm", ".wasm")
    app.mount("/", StaticFiles(directory=str(WEB_DIR), html=True), name="web")
