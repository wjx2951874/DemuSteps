# -*- coding: utf-8 -*-
"""Demu 刷步 - 业务安全模块：Zepp Life 凭据 AES 加密

密码哈希 / JWT / 脱敏统一由 demu-auth 提供，见 demu_auth.security。
"""
import base64
import hashlib
import hmac
import os
import re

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


def zepp_fingerprint(zepp_user: str) -> str:
    """Zepp 账号指纹（HMAC-SHA256，确定性、不可逆）。

    凭据是随机 IV 的 AES 密文，同一账号每次加密结果都不同，无法直接比对；
    所以落库时额外存一份指纹，用来保证「一个 Zepp 账号只能绑在一个 Demu 账户下」。
    归一化：去首尾空白、去空格/横线、转小写（手机号/邮箱写法差异不产生重复绑定）。
    """
    if not zepp_user:
        return ""
    norm = re.sub(r"[\s\-]", "", zepp_user.strip()).lower()
    key = hashlib.sha256(_zepp_key() + b"|zepp-fp").digest()
    return hmac.new(key, norm.encode("utf-8"), hashlib.sha256).hexdigest()
