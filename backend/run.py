# -*- coding: utf-8 -*-
"""Demu 刷步 启动入口：python run.py
支持容器化：DEMU_HOST/DEMU_PORT 环境变量（本地默认 127.0.0.1:3210）"""
import os

import uvicorn

if __name__ == "__main__":
    uvicorn.run(
        "app.main:app",
        host=os.getenv("DEMU_HOST", "127.0.0.1"),
        port=int(os.getenv("DEMU_PORT", "3210")),
        reload=False,
    )
