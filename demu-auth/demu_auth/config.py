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

# ---- 邮件验证（阿里云邮箱 SMTP）----
SMTP_HOST = os.getenv("DEMU_SMTP_HOST", "smtp.aliyun.com")
SMTP_PORT = int(os.getenv("DEMU_SMTP_PORT", "465"))  # 465 = SSL
SMTP_USER = os.getenv("DEMU_SMTP_USER", "")
SMTP_PASSWORD = os.getenv("DEMU_SMTP_PASSWORD", "")
SMTP_FROM = os.getenv("DEMU_SMTP_FROM", SMTP_USER or "")

# ---- 验证码策略 ----
VERIFY_CODE_TTL_SECONDS = int(os.getenv("DEMU_VERIFY_CODE_TTL", "600"))           # 有效期 10 分钟
VERIFY_CODE_MAX_ATTEMPTS = int(os.getenv("DEMU_VERIFY_MAX_ATTEMPTS", "5"))        # 最多尝试 5 次
VERIFY_CODE_RESEND_INTERVAL = int(os.getenv("DEMU_VERIFY_RESEND_INTERVAL", "60")) # 60 秒内不可重发
VERIFY_CODE_DAILY_LIMIT = int(os.getenv("DEMU_VERIFY_DAILY_LIMIT", "10"))         # 同邮箱每日最多 10 封
