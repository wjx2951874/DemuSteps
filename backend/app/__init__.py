# -*- coding: utf-8 -*-
"""Demu 刷步 应用包

包初始化时注册 demu-auth 统一认证包到 sys.path，
保证后续所有模块（包括直接 import app.xxx 的场景）都能解析 demu_auth。
"""
import app.config  # noqa: F401
