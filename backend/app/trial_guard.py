# -*- coding: utf-8 -*-
"""试用金防刷：把「10 分试用」锚定到设备 / 邮箱 / IP，而不是 Zepp 账号。

背景：Zepp Life 账号可以随意注册，所以「一个 Zepp 号只能绑一个 Demu 号」拦不住
「换新 Zepp 号 → 再注册一个新 Demu 号 → 再领一次试用」的循环。真正稀缺的是：
  · 同一个邮箱（含 Gmail 的 +tag / 点号别名）
  · 同一台设备（App 上报 ANDROID_ID 的哈希）
  · 同一条公网 IP（每天限量，容忍家庭/学校共用网络）
三个维度各限一次/一天，任一命中就拒绝发放试用金（不扣费、不影响正常充值使用）。
"""
import hashlib
from datetime import datetime, timezone

from sqlalchemy.orm import Session

from app.timeutil import BJ_TZ

# 一台设备终身只能领一次试用（ANDROID_ID 重装不变、恢复出厂才变，成本已很高）
TRIAL_DEVICE_LIMIT = 1
# 同一 IP 每天最多给几个账户发试用（共用 WiFi / 学校 NAT 下别误伤）
TRIAL_IP_DAILY_LIMIT = 3

_GMAIL_DOMAINS = {"gmail.com", "googlemail.com"}


def email_alias_key(email: str) -> str:
    """邮箱别名归一化：a.b+1@gmail.com 与 ab@gmail.com 视为同一个邮箱。

    目的：Gmail 的 +tag 和点号、以及任何邮箱的 +tag，都能无限派生地址，
    如果按原字符串判重，一个人能领无数次试用。
    """
    mail = (email or "").strip().lower()
    if "@" not in mail:
        return mail
    local, domain = mail.split("@", 1)
    local = local.split("+", 1)[0]
    if domain in _GMAIL_DOMAINS:
        local = local.replace(".", "")
        domain = "gmail.com"
    return f"{local}@{domain}"


def device_key(raw_device_id: str) -> str:
    """设备标识做一次哈希，库里不存原始 ANDROID_ID。"""
    raw = (raw_device_id or "").strip()
    if not raw:
        return ""
    return hashlib.sha256(f"demu-trial:{raw}".encode()).hexdigest()[:32]


def share_ip(ip: str) -> str:
    """IP 只存前两段（IPv4）或前四组（IPv6），粗定位够限流、又不留完整地址。"""
    ip = (ip or "").strip()
    if not ip:
        return ""
    if ":" in ip:  # IPv6
        return ":".join(ip.split(":")[:4])
    parts = ip.split(".")
    return ".".join(parts[:2]) if len(parts) == 4 else ip


def _bj_today_start_utc() -> datetime:
    now = datetime.now(BJ_TZ)
    start = BJ_TZ.localize(datetime(now.year, now.month, now.day))
    return start.astimezone(timezone.utc).replace(tzinfo=None)


def claim_trial(
    db: Session,
    user_id: int,
    email: str = "",
    ip: str = "",
    device_id: str = "",
) -> tuple[bool, str]:
    """尝试登记一次试用发放。返回 (是否允许, 拒绝原因)。"""
    from app.database import TrialGrant

    ekey = email_alias_key(email)
    dkey = device_key(device_id)
    sip = share_ip(ip)

    if db.query(TrialGrant).filter(TrialGrant.user_id == user_id).first() is not None:
        return False, "该账户已经领过试用积分了"
    if ekey and db.query(TrialGrant).filter(TrialGrant.email_key == ekey).first() is not None:
        return False, "这个邮箱已经领取过试用积分（同一邮箱的 +别名/点号视为同一个邮箱）"
    if dkey and db.query(TrialGrant).filter(TrialGrant.device_id == dkey).count() >= TRIAL_DEVICE_LIMIT:
        return False, "这台设备已经领取过试用积分了"
    if sip:
        since = _bj_today_start_utc()
        if (db.query(TrialGrant)
                .filter(TrialGrant.ip_share == sip, TrialGrant.created_at >= since)
                .count()) >= TRIAL_IP_DAILY_LIMIT:
            return False, "当前网络今天领取试用的次数已达上限，请明天再试或直接充值"

    db.add(TrialGrant(
        user_id=user_id,
        email_key=ekey,
        device_id=dkey,
        ip_share=sip,
    ))
    db.flush()
    return True, ""
