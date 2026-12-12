# -*- coding: utf-8 -*-
"""Demu 刷步 - 服务端配置（账户体系复用 demu-auth 统一认证包）"""
import os
import sys
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent.parent  # backend/

# 注册 demu-auth 统一认证包（其他 Demu 项目接入方式相同）
DEMU_AUTH_DIR = BASE_DIR.parent / "demu-auth"
if str(DEMU_AUTH_DIR) not in sys.path:
    sys.path.insert(0, str(DEMU_AUTH_DIR))

# Zepp Life 凭据加密密钥：必须为 16/24/32 字节（业务级密钥，独立于账户体系）
ZEPP_ENC_KEY = os.getenv("DEMU_ZEPP_ENC_KEY", "demu-zepp-key-16")

WEB_DIR = BASE_DIR.parent / "web"
MIN_STEPS = 1000
MAX_STEPS = 98800

# 官方交流群（QQ）；机器人审批口令用的共享令牌，空串表示未配置
GROUP_CHAT_NO = os.getenv("DEMU_GROUP_CHAT_NO", "370266741")
GROUP_BOT_TOKEN = os.getenv("DEMU_GROUP_BOT_TOKEN", "")
# 群邀请链接（jq.qq.com/?k=... 短链）；空串时回退按群号拼官方加群落地页
GROUP_JOIN_URL = os.getenv("DEMU_GROUP_JOIN_URL", "").strip()

# QQ 机器人后端内部接口（服务间 HMAC 签名调用）；base/secret 为空表示未配置
QQBOT_BASE_URL = os.getenv("DEMU_QQBOT_BASE_URL", "").strip()
QQBOT_SERVICE_ID = os.getenv("DEMU_STEPS_SERVICE_ID", "demu-steps")
QQBOT_KEY_ID = os.getenv("DEMU_STEPS_KEY_ID", "")
QQBOT_SECRET = os.getenv("DEMU_STEPS_SECRET", "")
