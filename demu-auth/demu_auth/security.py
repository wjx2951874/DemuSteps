# -*- coding: utf-8 -*-
"""Demu Auth - 安全模块：密码哈希 / JWT / 脱敏"""
import base64
import hashlib
import hmac
import os
from datetime import datetime, timedelta, timezone

import jwt

from demu_auth.config import JWT_ALGORITHM, JWT_EXPIRE_MINUTES, JWT_SECRET

PBKDF2_ITERATIONS = 120_000


# ---------- 密码哈希（pbkdf2_hmac，标准库实现，无额外二进制依赖） ----------
def hash_password(password: str) -> str:
    salt = os.urandom(16)
    digest = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt, PBKDF2_ITERATIONS)
    return f"pbkdf2${PBKDF2_ITERATIONS}${base64.b64encode(salt).decode()}${base64.b64encode(digest).decode()}"


def verify_password(password: str, stored: str) -> bool:
    try:
        _, iterations, salt_b64, digest_b64 = stored.split("$")
        digest = hashlib.pbkdf2_hmac(
            "sha256",
            password.encode("utf-8"),
            base64.b64decode(salt_b64),
            int(iterations),
        )
        return hmac.compare_digest(base64.b64encode(digest).decode(), digest_b64)
    except Exception:
        return False


# ---------- JWT（跨项目可信：所有 Demu 服务共享 DEMU_JWT_SECRET） ----------
def create_token(user_id: int, subject: str | None = None) -> str:
    """签发 JWT。subject 为展示名（昵称/邮箱），仅作展示，鉴权只认 sub。"""
    payload = {
        "iss": "demu-auth",
        "sub": str(user_id),
        "name": subject or "",
        "exp": datetime.now(timezone.utc) + timedelta(minutes=JWT_EXPIRE_MINUTES),
        "iat": datetime.now(timezone.utc),
    }
    return jwt.encode(payload, JWT_SECRET, algorithm=JWT_ALGORITHM)


def decode_token(token: str) -> dict | None:
    try:
        return jwt.decode(token, JWT_SECRET, algorithms=[JWT_ALGORITHM])
    except jwt.PyJWTError:
        return None


# ---------- 脱敏 ----------
def mask_account(account: str) -> str:
    """账号脱敏展示：123****456@qq.com / 138****8000"""
    if not account:
        return ""
    if "@" in account:
        local, domain = account.split("@", 1)
        if len(local) <= 4:
            masked = local[0] + "*" * (len(local) - 1)
        else:
            masked = local[:2] + "*" * (len(local) - 4) + local[-2:]
        return f"{masked}@{domain}"
    if len(account) <= 6:
        return account[0] + "***" + account[-1]
    return account[:3] + "****" + account[-4:]
