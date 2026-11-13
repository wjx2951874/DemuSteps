# -*- coding: utf-8 -*-
"""Demu 刷步 - 管理员判定（Demu 账户服务为准）

is_admin 存在 Cloudflare D1，后端本地 users 表不参与账号数据。
判定顺序：
1. 请求方 JWT 对应的账号，向 account.handemu.com/api/auth/me 复核（带 60s 内存缓存）；
2. D1 直查 is_admin（账户服务不可用时）；
3. 以上都不通，回退本地 users 表（老部署兜底）。
"""
import threading
import time

import requests

from app import d1

ACCOUNT_BASE = "https://account.handemu.com"
_TTL = 60
_cache: dict[int, tuple[bool, float]] = {}
_lock = threading.Lock()


def _via_account_service(token: str, user_id: int) -> bool | None:
    now = time.time()
    with _lock:
        hit = _cache.get(user_id)
        if hit and now - hit[1] < _TTL:
            return hit[0]
    try:
        resp = requests.get(
            f"{ACCOUNT_BASE}/api/auth/me",
            headers={"Authorization": f"Bearer {token}"},
            timeout=5,
        )
        if resp.status_code != 200:
            return None
        value = bool((resp.json() or {}).get("is_admin"))
    except Exception:
        return None
    with _lock:
        _cache[user_id] = (value, now)
    return value


def _via_d1(user_id: int) -> bool | None:
    if not d1.enabled():
        return None
    try:
        rows = d1.query("SELECT is_admin FROM users WHERE id = ?", [user_id])
        if not rows:
            return False
        return bool(rows[0].get("is_admin"))
    except Exception:
        return None


def is_admin(token: str, user_id: int, db=None) -> bool:
    value = _via_account_service(token, user_id)
    if value is None:
        value = _via_d1(user_id)
    if value is None and db is not None:
        from demu_auth.models import User

        u = db.query(User).filter(User.id == user_id).first()
        value = bool(u and u.is_admin)
    return bool(value)


def forget(user_id: int) -> None:
    """改完角色立刻清缓存，避免 60 秒内还按旧身份判断"""
    with _lock:
        _cache.pop(user_id, None)
