# -*- coding: utf-8 -*-
"""Demu 刷步 - 业务数据模型

users 表由 demu-auth 统一账户包管理；业务表继承其 Base，
与 users 同库同 metadata，通过 user_id 关联 Demu 账户。
"""
from datetime import datetime, timezone

from sqlalchemy import Boolean, DateTime, ForeignKey, Integer, String, Text
from sqlalchemy.orm import Mapped, mapped_column, relationship

import app.config  # noqa: F401  # 必须先执行：注册 demu-auth 到 sys.path
from demu_auth.database import SessionLocal, engine, init_db  # noqa: F401  (re-export)
from demu_auth.models import Base, User


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


class ZeppBinding(Base):
    """Zepp Life 账号绑定（凭据 AES 加密存储）"""
    __tablename__ = "zepp_bindings"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), unique=True, index=True)
    zepp_user: Mapped[str] = mapped_column(Text, nullable=False)       # AES 密文（base64）
    zepp_password: Mapped[str] = mapped_column(Text, nullable=False)   # AES 密文（base64）
    updated_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow, onupdate=utcnow)

    user: Mapped[User] = relationship()


class StepLog(Base):
    """刷步记录"""
    __tablename__ = "step_logs"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True, nullable=False)
    steps: Mapped[int] = mapped_column(Integer, nullable=False)
    success: Mapped[bool] = mapped_column(Boolean, default=False)
    source: Mapped[str] = mapped_column(String(16), default="manual")  # manual / cron
    message: Mapped[str] = mapped_column(Text, default="")
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow, index=True)


class CronConfig(Base):
    """每用户独立定时刷步配置"""
    __tablename__ = "cron_configs"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), unique=True, index=True)
    enabled: Mapped[bool] = mapped_column(Boolean, default=False)
    hour: Mapped[int] = mapped_column(Integer, default=22)
    minute: Mapped[int] = mapped_column(Integer, default=0)
    min_step: Mapped[int] = mapped_column(Integer, default=18000)
    max_step: Mapped[int] = mapped_column(Integer, default=25000)
    last_run_date: Mapped[str | None] = mapped_column(String(10), default=None)  # 当日已执行标记 YYYY-MM-DD

    user: Mapped[User] = relationship()
