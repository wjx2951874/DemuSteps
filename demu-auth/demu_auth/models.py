# -*- coding: utf-8 -*-
"""Demu Auth - 统一用户模型（与业务无关，其他 Demu 项目共用）"""
from datetime import datetime, timezone

from sqlalchemy import Boolean, DateTime, Integer, String
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


class Base(DeclarativeBase):
    """统一元数据基类：业务表继承它即可与 users 表同库同 metadata"""


class User(Base):
    """Demu 统一账户：邮箱为主登录标识，昵称可选展示"""
    __tablename__ = "users"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    email: Mapped[str] = mapped_column(String(128), unique=True, index=True, nullable=False)
    password_hash: Mapped[str] = mapped_column(String(256), nullable=False)
    nickname: Mapped[str | None] = mapped_column(String(64), default=None)  # 可选昵称，展示用
    email_verified: Mapped[bool] = mapped_column(Boolean, default=False)    # 邮箱已验证
    is_admin: Mapped[bool] = mapped_column(Boolean, default=False)
    status: Mapped[str] = mapped_column(String(16), default="active")  # active / disabled
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow)
