# -*- coding: utf-8 -*-
"""Demu Auth - 注册验证码：生成 / 存储 / 校验 / 限流（进程内存）

- 验证码 6 位数字，有效期 10 分钟
- 同邮箱 60 秒内不可重发，每日最多 10 封（防恶意刷注册）
- 校验最多错 5 次，超限作废
- 单进程内存存储：uvicorn 单 worker 下够用；重启后未用完的码作废（可接受）
"""
import random
import threading
import time
from dataclasses import dataclass, field

from demu_auth.config import (
    VERIFY_CODE_DAILY_LIMIT,
    VERIFY_CODE_MAX_ATTEMPTS,
    VERIFY_CODE_RESEND_INTERVAL,
    VERIFY_CODE_TTL_SECONDS,
)


@dataclass
class CodeRecord:
    code: str
    expires_at: float
    attempts: int = 0
    last_sent_at: float = 0.0
    sent_dates: dict = field(default_factory=dict)  # {"YYYY-MM-DD": 当日已发数}


_store: dict[str, CodeRecord] = {}
_lock = threading.Lock()


def _today() -> str:
    return time.strftime("%Y-%m-%d")


def can_send(email: str) -> tuple[bool, str | None]:
    """发送前检查：60s 间隔 + 每日上限。返回 (允许, 拒绝原因)。"""
    key = email.lower()
    now = time.time()
    with _lock:
        rec = _store.get(key)
        if rec is None:
            return True, None
        if now - rec.last_sent_at < VERIFY_CODE_RESEND_INTERVAL:
            wait = int(VERIFY_CODE_RESEND_INTERVAL - (now - rec.last_sent_at))
            return False, f"发送过于频繁，请 {wait} 秒后再试"
        if rec.sent_dates.get(_today(), 0) >= VERIFY_CODE_DAILY_LIMIT:
            return False, "该邮箱今日发送次数已达上限，请明天再试"
        return True, None


def issue(email: str) -> str:
    """生成并保存新验证码（覆盖旧码），返回验证码。"""
    key = email.lower()
    code = f"{random.randint(100000, 999999)}"
    now = time.time()
    today = _today()
    with _lock:
        rec = _store.get(key)
        if rec is None:
            rec = CodeRecord(code="", expires_at=0.0)
            _store[key] = rec
        rec.code = code
        rec.expires_at = now + VERIFY_CODE_TTL_SECONDS
        rec.attempts = 0
        rec.last_sent_at = now
        rec.sent_dates[today] = rec.sent_dates.get(today, 0) + 1
    return code


def verify(email: str, code: str) -> tuple[bool, str | None]:
    """校验验证码。通过后删除记录。返回 (是否通过, 错误消息)。"""
    key = email.lower()
    with _lock:
        rec = _store.get(key)
        if rec is None:
            return False, "请先获取验证码"
        if time.time() > rec.expires_at:
            _store.pop(key, None)
            return False, "验证码已过期，请重新获取"
        if rec.attempts >= VERIFY_CODE_MAX_ATTEMPTS:
            _store.pop(key, None)
            return False, "验证码错误次数过多，请重新获取"
        if code.strip() != rec.code:
            rec.attempts += 1
            return False, "验证码错误"
        _store.pop(key, None)
        return True, None
