# -*- coding: utf-8 -*-
"""Demu 刷步 - Zepp Life 刷步核心（复用开源 mimotion，不重写协议）"""
import socket
import sys
import threading
from pathlib import Path

# 将 mimotion 仓库加入模块搜索路径，复用其官方协议实现
MIMOTION_DIR = Path(__file__).resolve().parent.parent.parent / "vendor" / "mimotion"
if str(MIMOTION_DIR) not in sys.path:
    sys.path.insert(0, str(MIMOTION_DIR))

import main as _mimotion_main  # noqa: E402

# mimotion 的 MiMotionRunner 引用模块级 user_tokens 作为 token 内存缓存。
# 原脚本在 __main__ 里初始化；作为库使用需手动初始化（仅内存缓存，不落盘）。
_mimotion_main.user_tokens = {}

from main import MiMotionRunner  # noqa: E402

# Zepp Life 调用串行化：避免同 IP 并发触发 429，也避免 token 缓存写竞争
_zepp_lock = threading.Lock()


class ZeppError(Exception):
    pass


def _normalize_zepp_user(user: str) -> str:
    """Zepp Life 登录要求手机号带 +86 国际前缀（mimotion 刷步路径会自动加，
    但 APK 添加账户的验证接口是直连登录，这里补上，否则返回 401）。"""
    u = (user or "").strip()
    if u.isdigit() and len(u) == 11 and not u.startswith("+86"):
        return "+86" + u
    return u


def verify_zepp(zepp_user: str, zepp_password: str, timeout: float = 15.0) -> tuple[str, bool]:
    """验证 Zepp Life 凭据：只走密码登录换取 access_token，不刷步、不碰 token 缓存。

    直接调用 zeppHelper.login_access_token（密码→token），避免 MiMotionRunner.login()
    命中模块级 user_tokens 缓存导致"旧密码也能验证通过"。
    返回 (消息, 是否成功)。
    """
    from util import zepp_helper

    zepp_user = _normalize_zepp_user(zepp_user)
    if not zepp_user.strip() or not zepp_password:
        return "请填写 Zepp Life 账号和密码", False
    old_default_timeout = socket.getdefaulttimeout()
    socket.setdefaulttimeout(timeout)
    try:
        token, msg = zepp_helper.login_access_token(zepp_user.strip(), zepp_password)
    except Exception as exc:
        return f"验证异常：{type(exc).__name__}", False
    finally:
        socket.setdefaulttimeout(old_default_timeout)
    if token is None:
        return (msg or "账号或密码错误，请检查后重试"), False
    return "验证通过", True


def submit_steps(zepp_user: str, zepp_password: str, steps: int, timeout: float = 25.0) -> tuple[str, bool]:
    """提交精确步数到 Zepp Life。返回 (消息, 是否成功)。"""
    runner = MiMotionRunner(zepp_user, zepp_password)
    if runner.invalid:
        return runner.error, False

    # vendor 内部 requests 已带 timeout=15；这里再用 socket 默认超时兜底，
    # 防止任何遗漏的阻塞读把线程挂死（调用已被 _zepp_lock 串行化）
    old_default_timeout = socket.getdefaulttimeout()
    socket.setdefaulttimeout(timeout)
    try:
        with _zepp_lock:
            msg, ok = runner.login_and_post_step(steps, steps)
    finally:
        socket.setdefaulttimeout(old_default_timeout)
    detail = runner.log_str.strip().splitlines()[-1] if runner.log_str.strip() else ""
    full_msg = f"{msg}" + (f" | {detail}" if detail and detail not in msg else "")
    return full_msg, ok
