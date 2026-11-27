# -*- coding: utf-8 -*-
"""Demu Auth - 数据库基础设施（宿主项目共用 engine / session / metadata）"""
from pathlib import Path

from sqlalchemy import create_engine, event
from sqlalchemy.orm import sessionmaker

from demu_auth.config import DATABASE_URL
from demu_auth.models import Base

if DATABASE_URL.startswith("sqlite:///"):
    _db_path = Path(DATABASE_URL.removeprefix("sqlite:///"))
    _db_path.parent.mkdir(parents=True, exist_ok=True)

engine = create_engine(
    DATABASE_URL,
    # SQLite 专用参数（多线程 + 锁等待 30s）；Postgres 无需
    connect_args=(
        {"check_same_thread": False, "timeout": 30}
        if DATABASE_URL.startswith("sqlite:///") else {}
    ),
    pool_pre_ping=True,
)

if DATABASE_URL.startswith("sqlite:///"):
    @event.listens_for(engine, "connect")
    def _sqlite_pragmas(dbapi_connection, _connection_record):
        """WAL 让读写并行；busy_timeout 把锁等待从 5s 提到 30s；synchronous=NORMAL 减少 fsync。

        背景：delete 日志模式下写事务会独占全库，一旦长事务（如刷步网络等待）就锁死写请求。
        """
        cursor = dbapi_connection.cursor()
        try:
            cursor.execute("PRAGMA journal_mode=WAL")
            cursor.execute("PRAGMA busy_timeout=30000")
            cursor.execute("PRAGMA synchronous=NORMAL")
        finally:
            cursor.close()
SessionLocal = sessionmaker(bind=engine, autoflush=False, expire_on_commit=False)


def init_db() -> None:
    """创建 users 表 + 宿主项目注册到 Base.metadata 的所有业务表"""
    Base.metadata.create_all(engine)
