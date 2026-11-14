# -*- coding: utf-8 -*-
"""管理员二次验证（邮箱验证码）——敏感操作 step-up

用途：管理后台里「能看到/能改全量老用户单号」这类动作，除 JWT + admin 角色外，
还要求输入一枚发到**固定管理员邮箱**的 6 位验证码，防 JWT 泄露 / 角色误授 / 备份外泄。

设计要点：
1. 收件人永远取自环境变量 `ADMIN_EMAIL`，绝不取「当前登录用户的邮箱」——
   否则攻击者用自己的账号收码，二次验证等于没加。
2. 验证码只存 sha256（拼上 DEMU_JWT_SECRET 做盐），不落明文；10 分钟过期，用后即废。
3. 同一个管理员 10 分钟内最多发 3 次码；单枚码最多试 5 次。
4. 发送走阿里云企业邮箱 SMTP（复用 DEMU_SMTP_* 配置）。
5. 每次校验通过写一条 `admin_audit`，记操作人 / 动作 / IP / UA。
"""
import hashlib
import os
import random
import smtplib
import time
from collections import defaultdict
from datetime import datetime, timedelta
from email.header import Header
from email.mime.text import MIMEText
from email.utils import formataddr

from fastapi import HTTPException
from sqlalchemy import text
from sqlalchemy.orm import Session

CODE_TTL = 600          # 验证码有效期 10 分钟
SEND_WINDOW = 600       # 发码限频窗口
SEND_MAX = 3            # 窗口内最多发 3 次
VERIFY_MAX_ATTEMPTS = 5 # 单枚码最多试 5 次

_send_hits: dict[str, list[float]] = defaultdict(list)


def admin_email() -> str:
    return (os.getenv("ADMIN_EMAIL") or "").strip()


def _secret() -> str:
    return os.getenv("DEMU_JWT_SECRET", "demu-recharge")


def _hash(code: str, purpose: str) -> str:
    return hashlib.sha256(f"{purpose}|{code}|{_secret()}".encode()).hexdigest()


def mask_email(addr: str) -> str:
    if "@" not in addr:
        return addr[:2] + "***"
    name, domain = addr.split("@", 1)
    head = name[:1] if len(name) <= 2 else name[:2]
    return f"{head}***@{domain}"


def ensure_tables(db: Session) -> None:
    db.execute(text("""
        CREATE TABLE IF NOT EXISTS admin_otp (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            purpose VARCHAR(32) NOT NULL,
            code_hash VARCHAR(64) NOT NULL,
            sent_to VARCHAR(128) NOT NULL,
            attempts INTEGER NOT NULL DEFAULT 0,
            used INTEGER NOT NULL DEFAULT 0,
            created_at DATETIME NOT NULL,
            expires_at DATETIME NOT NULL
        )
    """))
    db.execute(text("""
        CREATE TABLE IF NOT EXISTS admin_audit (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            ts DATETIME NOT NULL,
            user_id INTEGER NOT NULL,
            action VARCHAR(64) NOT NULL,
            detail VARCHAR(255) NOT NULL DEFAULT '',
            ip VARCHAR(64) NOT NULL DEFAULT '',
            ua VARCHAR(255) NOT NULL DEFAULT ''
        )
    """))
    db.commit()


def _send_mail(to_addr: str, code: str, purpose_label: str) -> None:
    host = os.getenv("DEMU_SMTP_HOST", "smtp.qiye.aliyun.com")
    port = int(os.getenv("DEMU_SMTP_PORT", "465"))
    user = os.getenv("DEMU_SMTP_USER", "")
    pwd = os.getenv("DEMU_SMTP_PASSWORD", "")
    sender = os.getenv("DEMU_SMTP_FROM", user)
    if not user or not pwd:
        raise HTTPException(status_code=503, detail="邮件服务未配置（DEMU_SMTP_* 缺失）")

    body = (
        f"DemuSteps 管理操作验证码：{code}\n\n"
        f"用途：{purpose_label}\n"
        f"有效期 10 分钟，仅可使用一次。\n"
        f"如果这不是你本人的操作，说明有人拿到了管理员登录态，请立刻改密码并告诉我。\n"
    )
    msg = MIMEText(body, "plain", "utf-8")
    msg["Subject"] = Header(f"[DemuSteps] 管理验证码 {code}", "utf-8")
    msg["From"] = formataddr((str(Header("DemuSteps", "utf-8")), sender))
    msg["To"] = to_addr

    with smtplib.SMTP_SSL(host, port, timeout=15) as s:
        s.login(user, pwd)
        s.sendmail(sender, [to_addr], msg.as_string())


def send_code(db: Session, user_id: int, purpose: str, purpose_label: str) -> str:
    """发一枚验证码，返回打码后的收件地址。"""
    to_addr = admin_email()
    if not to_addr:
        raise HTTPException(status_code=503, detail="管理员邮箱未配置（ADMIN_EMAIL）")

    ensure_tables(db)
    now = time.time()
    q = [t for t in _send_hits[str(user_id)] if now - t < SEND_WINDOW]
    if len(q) >= SEND_MAX:
        raise HTTPException(status_code=429, detail="发码太频繁，请 10 分钟后再试")
    q.append(now)
    _send_hits[str(user_id)] = q

    code = f"{random.randint(0, 999999):06d}"
    ts = datetime.now()
    db.execute(text("""
        INSERT INTO admin_otp (purpose, code_hash, sent_to, attempts, used, created_at, expires_at)
        VALUES (:p, :h, :to, 0, 0, :ca, :ea)
    """), {
        "p": purpose, "h": _hash(code, purpose), "to": to_addr,
        "ca": ts, "ea": ts + timedelta(seconds=CODE_TTL),
    })
    db.commit()

    _send_mail(to_addr, code, purpose_label)
    return mask_email(to_addr)


def verify_code(db: Session, user_id: int, purpose: str, code: str) -> None:
    """校验验证码；失败抛 403/400，成功即作废该码。"""
    code = (code or "").strip().replace(" ", "")
    if not code:
        raise HTTPException(status_code=400, detail="请填写验证码")
    ensure_tables(db)

    row = db.execute(text("""
        SELECT id, code_hash, attempts, expires_at FROM admin_otp
        WHERE purpose = :p AND used = 0
        ORDER BY id DESC LIMIT 1
    """), {"p": purpose}).fetchone()
    if row is None:
        raise HTTPException(status_code=400, detail="还没有发过验证码，请先点「发送验证码」")
    exp = row[3]
    if isinstance(exp, str):  # SQLite 原生查询回的是字符串
        try:
            exp = datetime.fromisoformat(exp)
        except ValueError:
            exp = datetime.now()
    if datetime.now() > exp:
        raise HTTPException(status_code=400, detail="验证码已过期，请重新发送")
    if row[2] >= VERIFY_MAX_ATTEMPTS:
        raise HTTPException(status_code=429, detail="这枚验证码试错次数太多，请重新发送")

    if _hash(code, purpose) != row[1]:
        db.execute(text("UPDATE admin_otp SET attempts = attempts + 1 WHERE id = :i"), {"i": row[0]})
        db.commit()
        raise HTTPException(status_code=403, detail="验证码不对")

    db.execute(text("UPDATE admin_otp SET used = 1 WHERE id = :i"), {"i": row[0]})
    db.commit()


def audit(db: Session, user_id: int, action: str, detail: str, ip: str = "", ua: str = "") -> None:
    ensure_tables(db)
    db.execute(text("""
        INSERT INTO admin_audit (ts, user_id, action, detail, ip, ua)
        VALUES (:ts, :uid, :a, :d, :ip, :ua)
    """), {"ts": datetime.now(), "uid": user_id, "a": action, "d": detail[:255],
           "ip": (ip or "")[:64], "ua": (ua or "")[:255]})
    db.commit()
