#!/usr/bin/env python3
"""DemuSteps support@handemu.com 邮件转发守护进程。

背景：阿里邮箱免费版不开放「自动转发」，域管邮件规则也需付费版。
因此在自有服务器上用 IMAP 轮询 support 收件箱，把新邮件原样转发到
FORWARD_TO（默认 2864945262@qq.com）。首次启动以当前最大 UID 为基线，
只转发之后的新邮件；UID 记在 /data/state.json，重启不会重复转发。

环境变量：
  SUPPORT_IMAP_USER / SUPPORT_IMAP_PASSWORD   support 账号与密码
  SUPPORT_SMTP_HOST / SUPPORT_SMTP_PORT       默认 smtp.qiye.aliyun.com:465
  FORWARD_TO                                  转发目标
  FORWARD_FROM                                信封/显示发件人（默认 support 自己）
  POLL_INTERVAL                               轮询秒数（默认 30）
"""
from __future__ import annotations

import email
import imaplib
import json
import os
import smtplib
import ssl
import sys
import time
from email.header import Header
from pathlib import Path

STATE_PATH = Path(os.environ.get("STATE_PATH", "/data/state.json"))
IMAP_HOST = os.environ.get("SUPPORT_IMAP_HOST", "imap.qiye.aliyun.com")
IMAP_PORT = int(os.environ.get("SUPPORT_IMAP_PORT", "993"))
IMAP_USER = os.environ.get("SUPPORT_IMAP_USER", "support@handemu.com")
IMAP_PASSWORD = os.environ.get("SUPPORT_IMAP_PASSWORD", "")
SMTP_HOST = os.environ.get("SUPPORT_SMTP_HOST", "smtp.qiye.aliyun.com")
SMTP_PORT = int(os.environ.get("SUPPORT_SMTP_PORT", "465"))
SMTP_USER = os.environ.get("SUPPORT_SMTP_USER", IMAP_USER)
SMTP_PASSWORD = os.environ.get("SUPPORT_SMTP_PASSWORD", IMAP_PASSWORD)
FORWARD_TO = os.environ.get("FORWARD_TO", "2864945262@qq.com")
FORWARD_FROM = os.environ.get("FORWARD_FROM", f"Demu Support <{IMAP_USER}>")
POLL_INTERVAL = int(os.environ.get("POLL_INTERVAL", "30"))
MAILBOX = os.environ.get("SUPPORT_MAILBOX", "INBOX")


def log(msg: str) -> None:
    print(f"[{time.strftime('%Y-%m-%d %H:%M:%S')}] {msg}", flush=True)


def load_state() -> dict:
    try:
        return json.loads(STATE_PATH.read_text("utf-8"))
    except Exception:
        return {}


def save_state(state: dict) -> None:
    STATE_PATH.parent.mkdir(parents=True, exist_ok=True)
    tmp = STATE_PATH.with_suffix(".tmp")
    tmp.write_text(json.dumps(state, ensure_ascii=False), "utf-8")
    tmp.replace(STATE_PATH)


def uid_max(conn: imaplib.IMAP4_SSL) -> int:
    typ, data = conn.uid("search", None, "ALL")
    if typ != "OK" or not data or not data[0]:
        return 0
    return max((int(x) for x in data[0].split()), default=0)


def build_forward(raw: bytes) -> email.message.Message:
    msg = email.message_from_bytes(raw)
    original_from = msg.get("From", "")
    original_to = msg.get("To", "")
    subject = msg.get("Subject", "")
    try:
        decoded = str(email.header.make_header(email.header.decode_header(subject)))
    except Exception:
        decoded = subject
    # 去掉会导致转发被判伪造/重复的头部
    for header in (
        "From", "To", "Cc", "Bcc", "Reply-To", "Sender", "Return-Path",
        "DKIM-Signature", "ARC-Seal", "ARC-Message-Signature", "ARC-Authentication-Results",
        "Authentication-Results", "Received-SPF", "X-Google-DKIM-Signature",
    ):
        if header in msg:
            del msg[header]
    msg["From"] = FORWARD_FROM
    msg["To"] = FORWARD_TO
    msg["Reply-To"] = original_from or IMAP_USER
    msg["Subject"] = Header(f"[Demu Support] {decoded}", "utf-8")
    msg["X-Demu-Forwarded-From"] = original_from
    msg["X-Demu-Original-To"] = original_to
    return msg


def forward_one(msg: email.message.Message) -> None:
    body = msg.as_string()
    ctx = ssl.create_default_context()
    with smtplib.SMTP_SSL(SMTP_HOST, SMTP_PORT, timeout=30, context=ctx) as smtp:
        smtp.login(SMTP_USER, SMTP_PASSWORD)
        smtp.sendmail(IMAP_USER, [FORWARD_TO], body)


def poll_once(state: dict) -> dict:
    ctx = ssl.create_default_context()
    with imaplib.IMAP4_SSL(IMAP_HOST, IMAP_PORT, ssl_context=ctx) as conn:
        conn.login(IMAP_USER, IMAP_PASSWORD)
        typ, _ = conn.select(MAILBOX)
        if typ != "OK":
            raise RuntimeError(f"select {MAILBOX} failed: {typ}")
        typ, data = conn.response("UIDVALIDITY")
        uidvalidity = int(data[0]) if data and data[0] else 0
        max_uid = uid_max(conn)
        if state.get("uidvalidity") != uidvalidity or "last_uid" not in state:
            state = {"uidvalidity": uidvalidity, "last_uid": max_uid}
            save_state(state)
            log(f"初始化基线 uidvalidity={uidvalidity} last_uid={max_uid}")
            return state
        last_uid = int(state["last_uid"])
        if max_uid <= last_uid:
            return state
        typ, data = conn.uid("fetch", f"{last_uid + 1}:*", "(UID RFC822)")
        if typ != "OK":
            raise RuntimeError(f"fetch failed: {typ}")
        forwarded = 0
        for item in data:
            if not isinstance(item, tuple) or len(item) < 2:
                continue
            meta, raw = item[0], item[1]
            uid = 0
            for token in meta.decode("utf-8", "ignore").split():
                if token.startswith("UID"):
                    uid = int(token.split(":")[-1])
            if uid <= last_uid:
                continue
            fwd = build_forward(raw)
            forward_one(fwd)
            last_uid = uid
            forwarded += 1
            log(f"已转发 UID={uid} subject={fwd.get('Subject', '')}")
        state["last_uid"] = last_uid
        save_state(state)
        if forwarded:
            log(f"本轮转发 {forwarded} 封")
        return state


def main() -> None:
    if not IMAP_PASSWORD:
        log("缺少 SUPPORT_IMAP_PASSWORD，退出")
        sys.exit(1)
    log(f"启动转发：{IMAP_USER} -> {FORWARD_TO}（每 {POLL_INTERVAL}s 轮询）")
    state = load_state()
    while True:
        try:
            state = poll_once(state)
        except Exception as exc:  # noqa: BLE001
            log(f"轮询失败：{type(exc).__name__}: {exc}")
        time.sleep(POLL_INTERVAL)


if __name__ == "__main__":
    main()
