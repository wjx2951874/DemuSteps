# -*- coding: utf-8 -*-
"""Demu 刷步 启动入口：python run.py
本地默认 127.0.0.1:3210；容器托管（Render 注入 PORT）时监听 0.0.0.0:$PORT"""
import os

import uvicorn

port = int(os.getenv("PORT", os.getenv("DEMU_PORT", "3210")))
host = os.getenv("DEMU_HOST", "0.0.0.0" if os.getenv("PORT") else "127.0.0.1")

if __name__ == "__main__":
    uvicorn.run("app.main:app", host=host, port=port, reload=False)
