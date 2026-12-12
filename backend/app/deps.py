# -*- coding: utf-8 -*-
"""Demu 刷步 - 业务鉴权（接入 DemuAccount 独立账户服务）

注册 / 登录 / 发验证码全部由 https://account.handemu.com（Cloudflare Worker）
承担。本服务只做两件事：
1. 用同一个 DEMU_JWT_SECRET（HS256）验签请求携带的 JWT；
2. 取 payload.sub 作为 user_id，name 作为昵称（展示用），
   业务表（zepp_bindings / step_logs / cron_configs）直接用该 user_id 关联。

注意：本地 SQLite 不再维护用户注册数据；users 表仅保留结构（历史兼容），
业务表外键不受强约束（SQLite 默认关闭外键强制）。
"""
from dataclasses import dataclass

from fastapi import Depends, HTTPException, Request
from sqlalchemy.orm import Session

from demu_auth.database import SessionLocal
from demu_auth.security import decode_token


@dataclass
class CurrentUser:
    """JWT 解析出的最小用户态（id 即 DemuAccount 的 user_id）"""
    id: int
    nickname: str | None = None


def get_db():
    db = SessionLocal()
    try:
        yield db
    finally:
        db.close()


def get_current_user(request: Request) -> CurrentUser:
    auth = request.headers.get("Authorization", "")
    if not auth.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="未登录")
    payload = decode_token(auth.removeprefix("Bearer ").strip())
    if not payload:
        raise HTTPException(status_code=401, detail="登录已过期，请重新登录")
    try:
        user_id = int(payload.get("sub", 0))
    except (TypeError, ValueError):
        raise HTTPException(status_code=401, detail="无效凭证")
    if user_id <= 0:
        raise HTTPException(status_code=401, detail="无效凭证")
    return CurrentUser(id=user_id, nickname=payload.get("name"))

def get_optional_user(request: Request) -> CurrentUser | None:
    """可选登录：没带 token 或 token 失效都返回 None，不抛 401。

    用于「页面公开能看，但内容按登录态裁剪」的接口（例如积分档位：
    游客能看公开价，只有合资格的账户才看得到补差升级包）。
    """
    auth = request.headers.get("Authorization", "")
    if not auth.startswith("Bearer "):
        return None
    payload = decode_token(auth.removeprefix("Bearer ").strip())
    if not payload:
        return None
    try:
        user_id = int(payload.get("sub", 0))
    except (TypeError, ValueError):
        return None
    if user_id <= 0:
        return None
    return CurrentUser(id=user_id, nickname=payload.get("name"))
