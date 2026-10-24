# -*- coding: utf-8 -*-
"""Demu 刷步 启动入口：python run.py"""
import uvicorn

if __name__ == "__main__":
    uvicorn.run("app.main:app", host="127.0.0.1", port=3210, reload=False)
