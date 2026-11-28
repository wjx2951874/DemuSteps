# -*- coding: utf-8 -*-
"""试用金防刷：把「10 分试用」锚定到设备 / 邮箱 / IP，并做风险评分分层处置。

背景：Zepp Life 账号可以随意注册，所以「一个 Zepp 号只能绑一个 Demu 号」拦不住
「换新 Zepp 号 → 再注册一个新 Demu 号 → 再领一次试用」的循环。真正稀缺的是：
  · 同一个邮箱（含 Gmail 的 +tag / 点号别名）
  · 同一台设备（App 上报 ANDROID_ID 的哈希）
  · 同一条公网 IP（每天限量，容忍家庭/学校共用网络）

处置分层（对标主流平台「低风险放行、中风险加摩擦、高风险拒绝」）：
  · 低风险（<40 分）：直接发满 10 分
  · 中风险（40~79 分）：先发 6 分（够绑定 5 + 首日 1），首次刷步成功再补 4 分
  · 高风险（≥80 分）：不发（不影响充值后正常使用）
"""
import hashlib
from datetime import datetime, timezone

from sqlalchemy.orm import Session

from app.timeutil import BJ_TZ

# 一台设备终身只能领一次试用（ANDROID_ID 重装不变、恢复出厂才变，成本已很高）
TRIAL_DEVICE_LIMIT = 1
# 同一 IP 每天最多给几个账户发试用（共用 WiFi / 学校 NAT 下别误伤）
TRIAL_IP_DAILY_LIMIT = 3

TRIAL_TOTAL_POINTS = 10
TRIAL_DEFER_FIRST = 6   # 中风险先给：绑定 5 + 首日 1
TRIAL_DEFER_REST = 4    # 首次刷步成功补发

SCORE_DEFER = 40
SCORE_DENY = 80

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


def evaluate(db: Session, user_id: int, email: str = "", ip: str = "",
             device_id: str = "") -> tuple[int, list[str], str]:
    """算风险分并给出处置：返回 (分数, 命中原因, 处置 tier)。"""
    from app.database import TrialGrant
    from app.email_quality import is_disposable

    ekey = email_alias_key(email)
    dkey = device_key(device_id)
    sip = share_ip(ip)

    score = 0
    reasons: list[str] = []

    if db.query(TrialGrant).filter(TrialGrant.user_id == user_id).first() is not None:
        score += 100
        reasons.append("该账户已领过")

    if ekey and db.query(TrialGrant).filter(TrialGrant.email_key == ekey).first() is not None:
        score += 90
        reasons.append("该邮箱已领过（+别名/点号视为同一个）")

    if dkey and db.query(TrialGrant).filter(TrialGrant.device_id == dkey).count() >= TRIAL_DEVICE_LIMIT:
        score += 85
        reasons.append("该设备已领过")

    if is_disposable(email):
        score += 45
        reasons.append("一次性邮箱域名")

    if sip:
        since = _bj_today_start_utc()
        used = (db.query(TrialGrant)
                .filter(TrialGrant.ip_share == sip, TrialGrant.created_at >= since)
                .count())
        if used >= TRIAL_IP_DAILY_LIMIT:
            score += 40
            reasons.append("同网络当日领取过多")
        elif used >= TRIAL_IP_DAILY_LIMIT - 1:
            score += 15
            reasons.append("同网络当日接近上限")

    if not dkey:
        # 没有设备标识（网页/快捷指令直接调）本身是个弱信号：无法交叉验证
        score += 10
        reasons.append("缺少设备标识")

    tier = "denied" if score >= SCORE_DENY else ("defer" if score >= SCORE_DEFER else "full")
    return score, reasons, tier


def record(db: Session, user_id: int, email: str = "", ip: str = "",
           device_id: str = "", score: int = 0, reasons: list[str] | None = None,
           tier: str = "full") -> None:
    """登记这次试用判定（包括被拒的），供后台观察与后续判重。"""
    from app.database import TrialGrant

    db.add(TrialGrant(
        user_id=user_id,
        email_key=email_alias_key(email),
        device_id=device_key(device_id),
        ip_share=share_ip(ip),
        score=int(score),
        tier=tier,
        reasons="；".join(reasons or [])[:500],
        deferred_points=TRIAL_DEFER_REST if tier == "defer" else 0,
    ))
    db.flush()


def settle_deferred(db: Session, user_id: int) -> int:
    """首次刷步成功后，把中风险账户的 4 分补上。返回补发积分（0=无需补发）。"""
    from app.database import PointAccount, PointLog, TrialGrant

    grant = (db.query(TrialGrant)
             .filter(TrialGrant.user_id == user_id,
                     TrialGrant.tier == "defer",
                     TrialGrant.deferred_granted.is_(False))
             .first())
    if grant is None or grant.deferred_points <= 0:
        return 0
    pts = int(grant.deferred_points)
    pa = db.query(PointAccount).filter(PointAccount.user_id == user_id).first()
    if pa is None:
        return 0
    pa.points += pts
    db.add(PointLog(user_id=user_id, delta=pts, reason="trial",
                    ref="首次刷步成功补发试用积分"))
    grant.deferred_granted = True
    db.flush()
    return pts
