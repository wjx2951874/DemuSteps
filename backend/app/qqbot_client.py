# -*- coding: utf-8 -*-
"""Demu ↔ QQ 机器人后端内部服务签名客户端。

复刻 qqbot 的 DEMU-HMAC-SHA256 服务签名（对应 qqbot src/security/serviceSignature.js）：
canonicalRequest 八行 + HMAC-SHA256；nonce 防重放由服务端校验。
仅在已配置 base/keyId/secret 时启用；未配置时绑定查询返回空、解绑不可用。
"""
import hashlib
import hmac
import json
import secrets
import time
import urllib.parse
from urllib.parse import urlparse, parse_qsl, urlencode

import requests

from app import config

_ALGORITHM = "DEMU-HMAC-SHA256"


def _encode(value):
    return urllib.parse.quote(str(value), safe="~-_.")


def _canonical_target(target):
    u = urlparse(target)
    pairs = sorted(parse_qsl(u.query, keep_blank_values=True), key=lambda kv: (_encode(kv[0]), _encode(kv[1])))
    query = "&".join(f"{_encode(k)}={_encode(v)}" for k, v in pairs)
    return f"{u.path}?{query}" if query else u.path


def _body_hash(raw_body):
    return hashlib.sha256(raw_body.encode("utf-8")).hexdigest()


def _signed_headers(method, target, raw_body, nonce):
    timestamp = str(int(time.time() * 1000))
    canonical = "\n".join([
        _ALGORITHM,
        config.QQBOT_SERVICE_ID,
        config.QQBOT_KEY_ID,
        timestamp,
        nonce,
        method.upper(),
        _canonical_target(target),
        _body_hash(raw_body),
    ])
    signature = hmac.new(
        config.QQBOT_SECRET.encode("utf-8"), canonical.encode("utf-8"), hashlib.sha256
    ).hexdigest()
    return {
        "x-demu-algorithm": _ALGORITHM,
        "x-demu-service-id": config.QQBOT_SERVICE_ID,
        "x-demu-key-id": config.QQBOT_KEY_ID,
        "x-demu-timestamp": timestamp,
        "x-demu-nonce": nonce,
        "x-demu-signature": signature,
    }


def _enabled():
    return bool(config.QQBOT_BASE_URL and config.QQBOT_KEY_ID and config.QQBOT_SECRET)


def _request(method, path, body=None):
    raw_body = ""
    payload = None
    if body is not None:
        raw_body = json.dumps(body, separators=(",", ":"), ensure_ascii=False)
        payload = raw_body
    nonce = secrets.token_urlsafe(24)
    headers = _signed_headers(method, path, raw_body, nonce)
    headers["Content-Type"] = "application/json"
    url = config.QQBOT_BASE_URL.rstrip("/") + path
    resp = requests.request(method, url, headers=headers, data=payload, timeout=8)
    resp.raise_for_status()
    return resp.json()


def get_binding(demu_user_id: int):
    """返回 qqbot 当前有效绑定快照；未配置/无绑定返回 None。"""
    if not _enabled():
        return None
    query = urlencode({"demu_user_id": str(demu_user_id)})
    data = _request("GET", f"/internal/v1/account/binding?{query}")
    return data.get("binding")


def revoke_binding(binding_id: int, demu_user_id: int, reason: str = "user_requested_unbind"):
    return _request(
        "POST",
        f"/internal/v1/account/binding/{binding_id}/revoke",
        {"demu_user_id": str(demu_user_id), "reason": reason},
    )
