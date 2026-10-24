# -*- coding: utf-8 -*-
"""Demu 刷步 - FastAPI 应用入口"""
import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from fastapi.staticfiles import StaticFiles

from demu_auth.database import init_db
from demu_auth.router import router as auth_router

from app.config import WEB_DIR
from app.routers import cron, steps, zepp
from app.scheduler import start_scheduler, stop_scheduler

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")


@asynccontextmanager
async def lifespan(app: FastAPI):
    init_db()
    start_scheduler()
    yield
    stop_scheduler()


app = FastAPI(title="Demu 刷步", version="0.1.0", lifespan=lifespan)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)

app.include_router(auth_router)
app.include_router(zepp.router)
app.include_router(steps.router)
app.include_router(cron.router)


@app.get("/api/health", tags=["system"])
def health():
    return {"status": "ok", "service": "demu-steps"}


# 网页端（HyperOS 风格单页）由 FastAPI 托管；必须保持在所有 API 路由之后
if WEB_DIR.is_dir():
    app.mount("/", StaticFiles(directory=str(WEB_DIR), html=True), name="web")
