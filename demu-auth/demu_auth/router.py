# -*- coding: utf-8 -*-
"""Demu Auth - 认证路由（/api/auth/*），任意 Demu 项目挂载即用

账户体系：邮箱 + 密码（注册需邮箱验证码），昵称可选展示。
防恶意注册：验证码 60s 重发间隔 / 每日上限 / 错误次数上限 / 10 分钟有效期。
"""
import re

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy.orm import Session

from demu_auth.config import VERIFY_CODE_TTL_SECONDS
from demu_auth.deps import get_current_user, get_db
from demu_auth.mailer import MailError, send_verify_code
from demu_auth.models import User
from demu_auth.security import create_token, hash_password, verify_password
from demu_auth.verify import can_send, issue, verify as verify_code

router = APIRouter(prefix="/api/auth", tags=["auth"])

EMAIL_RE = re.compile(r"^[^@\s]+@[^@\s]+\.[^@\s]+$")


class SendCodeIn(BaseModel):
    email: str = Field(min_length=5, max_length=128)


class RegisterIn(BaseModel):
    email: str = Field(min_length=5, max_length=128)
    password: str = Field(min_length=6, max_length=64)
    code: str = Field(min_length=6, max_length=6)
    nickname: str | None = Field(default=None, min_length=1, max_length=32)


class LoginIn(BaseModel):
    email: str = Field(min_length=5, max_length=128)
    password: str


class TokenOut(BaseModel):
    token: str
    email: str
    nickname: str | None


def _norm_email(email: str) -> str:
    e = email.strip().lower()
    if not EMAIL_RE.match(e):
        raise HTTPException(status_code=422, detail="邮箱格式不正确")
    return e


@router.post("/send-code")
def send_code(data: SendCodeIn, db: Session = Depends(get_db)):
    """发送注册验证码（60s 重发间隔 + 每日上限，防恶意刷码）"""
    email = _norm_email(data.email)
    if db.query(User).filter(User.email == email).first():
        raise HTTPException(status_code=409, detail="该邮箱已注册，请直接登录")

    ok, reason = can_send(email)
    if not ok:
        raise HTTPException(status_code=429, detail=reason)

    code = issue(email)
    try:
        send_verify_code(email, code, ttl_minutes=VERIFY_CODE_TTL_SECONDS // 60)
    except MailError as exc:
        # 发信失败：作废已生成的码，避免留下无法使用的验证码
        from demu_auth.verify import _store  # noqa: PLC0415 进程内直接作废

        _store.pop(email.lower(), None)
        raise HTTPException(status_code=502, detail=str(exc)) from exc

    return {"ok": True, "message": "验证码已发送，请查收邮箱（10 分钟内有效）"}


@router.post("/register", response_model=TokenOut)
def register(data: RegisterIn, db: Session = Depends(get_db)):
    email = _norm_email(data.email)
    if db.query(User).filter(User.email == email).first():
        raise HTTPException(status_code=409, detail="该邮箱已注册，请直接登录")

    passed, msg = verify_code(email, data.code)
    if not passed:
        raise HTTPException(status_code=400, detail=msg)

    nickname = (data.nickname or "").strip() or email.split("@")[0]
    user = User(
        email=email,
        password_hash=hash_password(data.password),
        nickname=nickname[:32],
        email_verified=True,
    )
    db.add(user)
    db.commit()
    db.refresh(user)
    return TokenOut(token=create_token(user.id, user.nickname), email=user.email, nickname=user.nickname)


@router.post("/login", response_model=TokenOut)
def login(data: LoginIn, db: Session = Depends(get_db)):
    email = _norm_email(data.email)
    user = db.query(User).filter(User.email == email).first()
    if user is None or not verify_password(data.password, user.password_hash):
        raise HTTPException(status_code=401, detail="邮箱或密码错误")
    if user.status != "active":
        raise HTTPException(status_code=403, detail="账户已被禁用")
    return TokenOut(token=create_token(user.id, user.nickname), email=user.email, nickname=user.nickname)


@router.get("/me")
def me(user: User = Depends(get_current_user)):
    return {
        "id": user.id,
        "email": user.email,
        "nickname": user.nickname,
        "email_verified": user.email_verified,
        "is_admin": user.is_admin,
        "created_at": user.created_at.isoformat() if user.created_at else None,
    }
