# -*- coding: utf-8 -*-
"""Demu Auth - Demu 统一账户认证包（可被任意 Demu 项目复用）

接入方式：
1. 把 demu-auth 目录加入 sys.path（或 pip install -e）
2. 业务表继承 demu_auth.models.Base，共用同一个数据库
3. 使用 demu_auth.deps.get_current_user 验证统一账户 JWT
4. 挂载 demu_auth.router 提供 /api/auth/* 接口
5. 各项目共享同一个 JWT_SECRET（环境变量），token 互相可信
"""
from demu_auth.config import JWT_ALGORITHM, JWT_EXPIRE_MINUTES, JWT_SECRET
from demu_auth.models import Base, User
from demu_auth.security import create_token, decode_token, hash_password, mask_account, verify_password

__all__ = [
    "Base",
    "User",
    "JWT_SECRET",
    "JWT_ALGORITHM",
    "JWT_EXPIRE_MINUTES",
    "create_token",
    "decode_token",
    "hash_password",
    "verify_password",
    "mask_account",
]
