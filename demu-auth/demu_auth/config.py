# -*- coding: utf-8 -*-
"""Demu Auth - 统一配置（所有 Demu 项目共享同一 JWT_SECRET 与用户库）"""
import os
from pathlib import Path

from dotenv import load_dotenv

BASE_DIR = Path(__file__).resolve().parent.parent.parent  # demu-steps/
load_dotenv(BASE_DIR / ".env", override=True)

DATABASE_URL = os.getenv("DEMU_DATABASE_URL", f"sqlite:///{BASE_DIR / 'data' / 'demu.db'}")
JWT_SECRET = os.getenv("DEMU_JWT_SECRET", "demu-dev-secret-change-me")
JWT_ALGORITHM = "HS256"
JWT_EXPIRE_MINUTES = int(os.getenv("DEMU_JWT_EXPIRE_MINUTES", "10080"))  # 默认 7 天
