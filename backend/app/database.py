# -*- coding: utf-8 -*-
"""Demu 刷步 - 业务数据模型

users 表由 demu-auth 统一账户包管理；业务表继承其 Base，
与 users 同库同 metadata，通过 user_id 关联 Demu 账户。
"""
import json
from datetime import datetime, timezone

from sqlalchemy import Boolean, DateTime, ForeignKey, Integer, String, Text, inspect, text
from sqlalchemy.orm import Mapped, mapped_column, relationship

import app.config  # noqa: F401  # 必须先执行：注册 demu-auth 到 sys.path
from demu_auth.database import SessionLocal, engine, init_db  # noqa: F401  (re-export)
from demu_auth.models import Base, User


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


class ZeppAccount(Base):
    """Zepp Life 账号（一个用户可绑定多个；凭据 AES 加密存储）"""
    __tablename__ = "zepp_accounts"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True, nullable=False)
    note: Mapped[str | None] = mapped_column(String(64), default=None)  # 账户备注名（选填，显示用）
    zepp_user: Mapped[str] = mapped_column(Text, nullable=False)       # AES 密文（base64）
    zepp_password: Mapped[str] = mapped_column(Text, nullable=False)   # AES 密文（base64）
    random_min: Mapped[int] = mapped_column(Integer, default=18000)
    random_max: Mapped[int] = mapped_column(Integer, default=25000)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow)
    updated_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow, onupdate=utcnow)

    user: Mapped[User] = relationship()


class StepLog(Base):
    """刷步记录（账号快照随记录落库，账号后续修改/删除不影响历史）"""
    __tablename__ = "step_logs"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True, nullable=False)
    account_id: Mapped[int | None] = mapped_column(Integer, index=True, nullable=True)
    account_label: Mapped[str | None] = mapped_column(String(128), nullable=True)  # 脱敏快照
    steps: Mapped[int] = mapped_column(Integer, nullable=False)
    success: Mapped[bool] = mapped_column(Boolean, default=False)
    source: Mapped[str] = mapped_column(String(16), default="manual")  # manual / batch / cron
    message: Mapped[str] = mapped_column(Text, default="")
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow, index=True)


class AutomationRule(Base):
    """自动化规则：一条规则可绑定多个账号、分账号配置步数策略。

    frequency:
      daily            每天
      weekday          工作日（周一~周五）
      weekend          周末（周六~周日）
      custom_weekdays  自定义星期（weekdays: "0,1,2"，0=周一 … 6=周日）
      date_list        指定日期（dates: "2026-12-25,..."）

    step_mode:
      fixed            所有账号刷 fixed_steps
      random_global    所有账号在 random_min~random_max 间随机
      per_account      per_account JSON 按账号覆盖策略
    """
    __tablename__ = "automation_rules"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True, nullable=False)
    name: Mapped[str] = mapped_column(String(64), default="")  # 规则名（可空）
    enabled: Mapped[bool] = mapped_column(Boolean, default=True)

    frequency: Mapped[str] = mapped_column(String(16), default="daily")
    weekdays: Mapped[str] = mapped_column(String(16), default="")
    dates: Mapped[str] = mapped_column(Text, default="")
    hour: Mapped[int] = mapped_column(Integer, default=22)
    minute: Mapped[int] = mapped_column(Integer, default=0)

    account_ids: Mapped[str] = mapped_column(Text, default="")  # 空字符串 = 全部账号
    step_mode: Mapped[str] = mapped_column(String(16), default="fixed")
    fixed_steps: Mapped[int] = mapped_column(Integer, default=15000)
    random_min: Mapped[int] = mapped_column(Integer, default=18000)
    random_max: Mapped[int] = mapped_column(Integer, default=25000)
    per_account: Mapped[str] = mapped_column(Text, default="")  # JSON

    last_run_date: Mapped[str | None] = mapped_column(String(10), default=None)  # 当日去重 YYYY-MM-DD
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow)
    updated_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow, onupdate=utcnow)

    user: Mapped[User] = relationship()


def load_json(text: str, default):
    if not text:
        return default
    try:
        return json.loads(text)
    except Exception:
        return default


def ensure_schema() -> None:
    """旧库幂等补列：create_all 不会 ALTER 已存在的表。"""
    inspector = inspect(engine)
    if "step_logs" not in inspector.get_table_names():
        return
    columns = {c["name"] for c in inspector.get_columns("step_logs")}
    with engine.begin() as conn:
        if "account_id" not in columns:
            conn.execute(text("ALTER TABLE step_logs ADD COLUMN account_id INTEGER"))
        if "account_label" not in columns:
            conn.execute(text("ALTER TABLE step_logs ADD COLUMN account_label VARCHAR(128)"))
    if "zepp_accounts" in inspector.get_table_names():
        zcolumns = {c["name"] for c in inspector.get_columns("zepp_accounts")}
        with engine.begin() as conn:
            if "note" not in zcolumns:
                conn.execute(text("ALTER TABLE zepp_accounts ADD COLUMN note VARCHAR(64)"))
    if "automation_rules" in inspector.get_table_names():
        acolumns = {c["name"] for c in inspector.get_columns("automation_rules")}
        with engine.begin() as conn:
            if "name" not in acolumns:
                conn.execute(text("ALTER TABLE automation_rules ADD COLUMN name VARCHAR(64) DEFAULT ''"))
