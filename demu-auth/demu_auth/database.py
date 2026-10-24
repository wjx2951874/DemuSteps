# -*- coding: utf-8 -*-
"""Demu Auth - 数据库基础设施（宿主项目共用 engine / session / metadata）"""
from pathlib import Path

from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker

from demu_auth.config import DATABASE_URL
from demu_auth.models import Base

if DATABASE_URL.startswith("sqlite:///"):
    _db_path = Path(DATABASE_URL.removeprefix("sqlite:///"))
    _db_path.parent.mkdir(parents=True, exist_ok=True)

engine = create_engine(
    DATABASE_URL,
    # SQLite 专用参数（多线程）；Postgres 无需
    connect_args={"check_same_thread": False} if DATABASE_URL.startswith("sqlite:///") else {},
    pool_pre_ping=True,
)
SessionLocal = sessionmaker(bind=engine, autoflush=False, expire_on_commit=False)


def init_db() -> None:
    """创建 users 表 + 宿主项目注册到 Base.metadata 的所有业务表"""
    Base.metadata.create_all(engine)
