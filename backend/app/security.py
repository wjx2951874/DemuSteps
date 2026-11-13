# -*- coding: utf-8 -*-
"""Demu 刷步 - 业务安全模块：Zepp Life 凭据 AES 加密

密码哈希 / JWT / 脱敏统一由 demu-auth 提供，见 demu_auth.security。
"""
import base64
import hashlib
import os

from Crypto.Cipher import AES
from Crypto.Util.Padding import pad, unpad

from app.config import ZEPP_ENC_KEY


def _zepp_key() -> bytes:
    key = ZEPP_ENC_KEY.encode("utf-8")
    # 16/24/32 字节之外的密钥做 sha256 归一化到 32 字节
    if len(key) not in (16, 24, 32):
        key = hashlib.sha256(key).digest()
    return key


def encrypt_zepp_secret(plaintext: str) -> str:
    if not plaintext:
        return ""
    key = _zepp_key()
    iv = os.urandom(16)
    cipher = AES.new(key, AES.MODE_CBC, iv)
    ct = cipher.encrypt(pad(plaintext.encode("utf-8"), AES.block_size))
    return base64.b64encode(iv + ct).decode()


def decrypt_zepp_secret(cipher_b64: str) -> str:
    if not cipher_b64:
        return ""
    raw = base64.b64decode(cipher_b64)
    key = _zepp_key()
    iv, ct = raw[:16], raw[16:]
    cipher = AES.new(key, AES.MODE_CBC, iv)
    return unpad(cipher.decrypt(ct), AES.block_size).decode("utf-8")
