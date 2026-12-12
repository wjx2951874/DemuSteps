# -*- coding: utf-8 -*-
"""官方交流群入群口令。

- 用户侧：GET /api/group/join 登录后返回群号与自己的专属口令（首次惰性生成）。
- 机器人侧：GET /api/group/resolve?code=xxxx 用共享令牌按口令反查用户，审批入群时核对身份。
"""
import secrets

from fastapi import APIRouter, Depends, Header, HTTPException, Request
from sqlalchemy.orm import Session

from app import config
from app.database import GroupInvite
from app.deps import CurrentUser, get_current_user, get_db
from app.routers.user_meta import load_user_meta

router = APIRouter(prefix="/api/group", tags=["group"])

# 去歧义字符集：去掉 O/I/0/1，避免审批时看错；纯字母+数字，无符号
_CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
_CODE_LEN = 6


def _generate_code(db: Session) -> str:
    """生成一个全局唯一的 6 位纯字母数字口令。"""
    for _ in range(20):
        code = "".join(secrets.choice(_CODE_ALPHABET) for _ in range(_CODE_LEN))
        exists = db.query(GroupInvite.id).filter(GroupInvite.join_code == code).first()
        if not exists:
            return code
    raise HTTPException(status_code=500, detail="口令生成失败，请稍后重试")


def _resolve_bot_token(request: Request) -> None:
    token = request.headers.get("X-Group-Token", "").strip()
    if not config.GROUP_BOT_TOKEN or token != config.GROUP_BOT_TOKEN:
        raise HTTPException(status_code=403, detail="无权限")


@router.get("/join")
def join_group(
    user: CurrentUser = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    invite = db.query(GroupInvite).filter(GroupInvite.user_id == user.id).first()
    if invite is None:
        invite = GroupInvite(user_id=user.id, join_code=_generate_code(db))
        db.add(invite)
        db.commit()
        db.refresh(invite)
    group_url = config.GROUP_JOIN_URL or (
        f"https://qm.qq.com/cgi-bin/qm/qr?group_code={config.GROUP_CHAT_NO}"
    )
    return {
        "group_no": config.GROUP_CHAT_NO,
        "join_code": invite.join_code,
        "group_url": group_url,
        "notice": "加群时在验证问题里填写你的专属口令，管理员/机器人核对通过后邀请入群。",
    }


@router.get("/binding")
def group_binding(user: CurrentUser = Depends(get_current_user)):
    """当前登录账户的 QQ 绑定快照（仅脱敏末四位）；未绑定返回 binding=null。"""
    import requests
    from app import qqbot_client
    try:
        binding = qqbot_client.get_binding(user.id)
    except requests.RequestException:
        raise HTTPException(status_code=503, detail="绑定服务暂不可用，请稍后重试")
    if not binding:
        return {"binding": None}
    last4 = str(binding.get("last4") or "")
    return {
        "binding": {
            "id": binding.get("id"),
            "masked_qq": f"****{last4}" if last4 else "****",
            "last4": last4,
            "bound_at": binding.get("boundAt"),
            "group_id": binding.get("groupId"),
        }
    }


@router.delete("/binding")
def group_unbind(payload: dict, user: CurrentUser = Depends(get_current_user)):
    """解除当前账户与机器人 QQ 的绑定（用户主动解绑）。"""
    import requests
    from app import qqbot_client
    binding_id = int(payload.get("binding_id") or 0)
    if binding_id <= 0:
        raise HTTPException(status_code=400, detail="绑定标识无效")
    try:
        qqbot_client.revoke_binding(binding_id, user.id, reason="用户主动解除 QQ 绑定")
    except requests.RequestException as exc:
        status = getattr(exc.response, "status_code", None) if exc.response is not None else None
        if status == 404:
            raise HTTPException(status_code=404, detail="绑定不存在或已解除")
        raise HTTPException(status_code=503, detail="解绑服务暂不可用，请稍后重试")
    return {"ok": True}


@router.get("/resolve")
def resolve_invite(
    code: str,
    request: Request,
    db: Session = Depends(get_db),
):
    _resolve_bot_token(request)
    code = (code or "").strip().upper()
    invite = db.query(GroupInvite).filter(GroupInvite.join_code == code).first()
    if invite is None:
        raise HTTPException(status_code=404, detail="口令不存在")
    meta = load_user_meta(db, [invite.user_id]).get(invite.user_id, {})
    return {
        "user_id": invite.user_id,
        "email": meta.get("email") or "",
        "username": meta.get("username") or "",
        "nickname": meta.get("nickname") or "",
        "join_code": invite.join_code,
        "used_at": invite.used_at.isoformat() if invite.used_at else None,
    }
def _cn_time(dt):
    """UTC naive datetime -> 北京时间 'YYYY-MM-DD HH:MM'"""
    from datetime import timedelta, timezone
    if not dt:
        return None
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(timezone(timedelta(hours=8))).strftime("%Y-%m-%d %H:%M")


@router.get("/profile")
def group_profile(user_id: int, request: Request, db: Session = Depends(get_db)):
    """机器人侧：按 user_id 取该账户的业务快照，供私信答疑使用。

    只返回答疑必需的信息；Zepp 凭据（密文）与密码一律不出库。
    鉴权与 /resolve 相同，需请求头 X-Group-Token。
    """
    from datetime import date

    from sqlalchemy import func

    from app.database import (
        AccountDailyUsage,
        PointAccount,
        StepLog,
        TrialGrant,
        ZeppAccount,
    )

    _resolve_bot_token(request)

    meta = load_user_meta(db, [user_id]).get(user_id, {})
    zepps = (
        db.query(ZeppAccount)
        .filter(ZeppAccount.user_id == user_id)
        .order_by(ZeppAccount.id)
        .all()
    )
    if not meta and not zepps:
        raise HTTPException(status_code=404, detail="账户不存在")

    acc_ids = [a.id for a in zepps]
    pa = db.query(PointAccount).filter(PointAccount.user_id == user_id).first()
    trial = db.query(TrialGrant).filter(TrialGrant.user_id == user_id).first()

    today = date.today().isoformat()
    today_count = 0
    today_charged = 0
    if acc_ids:
        row = db.query(
            func.coalesce(func.sum(AccountDailyUsage.count), 0),
            func.coalesce(func.max(AccountDailyUsage.daily_charged), 0),
        ).filter(
            AccountDailyUsage.account_id.in_(acc_ids),
            AccountDailyUsage.date == today,
        ).first()
        if row:
            today_count = int(row[0] or 0)
            today_charged = int(row[1] or 0)

    # 近 7 天按北京日期聚合，供「什么时候刷的、刷了多少」这类问题直接回答
    from datetime import datetime as _dt, timedelta as _td
    week_logs = (
        db.query(StepLog)
        .filter(StepLog.user_id == user_id, StepLog.created_at >= _dt.utcnow() - _td(days=7))
        .order_by(StepLog.id.desc())
        .all()
    )
    _buckets = {}
    for _l in week_logs:
        _t = _cn_time(_l.created_at)
        if not _t:
            continue
        _day = _t[:10]
        _b = _buckets.setdefault(_day, {"date": _day, "count": 0, "success": 0, "total_steps": 0})
        _b["count"] += 1
        _b["success"] += 1 if _l.success else 0
        _b["total_steps"] += int(_l.steps or 0)
    daily_summary = sorted(_buckets.values(), key=lambda x: x["date"], reverse=True)

    logs = (
        db.query(StepLog)
        .filter(StepLog.user_id == user_id)
        .order_by(StepLog.id.desc())
        .limit(20)
        .all()
    )

    return {
        "user_id": user_id,
        "account": {
            "email": meta.get("email") or "",
            "username": meta.get("username") or "",
            "nickname": meta.get("nickname") or "",
        },
        "zepp_accounts": [
            {
                "id": a.id,
                "note": a.note or "",
                "paid_days": int(a.paid_days or 0),
                "bound_at": a.created_at.isoformat() if a.created_at else None,
            }
            for a in zepps
        ],
        "points": {
            "balance": int(pa.points) if pa else 0,
            "total_recharged": int(pa.total_recharged) if pa else 0,
            "trial_granted": bool(pa.trial_granted) if pa else False,
        },
        "trial": (
            {
                "tier": trial.tier,
                "granted_at": trial.created_at.isoformat() if trial.created_at else None,
            }
            if trial
            else None
        ),
        "today": {
            "date": today,
            "count": today_count,
            "daily_charged": bool(today_charged),
        },
        "daily_summary": daily_summary,
        "recent_steps": [
            {
                "time": _cn_time(l.created_at),
                "steps": int(l.steps or 0),
                "success": bool(l.success),
                "result": (l.message or "").split("|")[0].strip()[:80],
                "account_name": l.account_name or l.account_label or "",
            }
            for l in logs
        ],
    }

# ==================== 机器人代理操作（QQ 绑定后自助改资料） ====================
# 设计说明：
# - 身份由 qqbot 侧的 QQ<->Demu 绑定确定，接口只校验 X-Group-Token
# - 低危操作（昵称/备注）由机器人侧二次确认后直接调用
# - 高危操作（邮箱/密码/删账号）必须先过 OTP，OTP 发到用户**当前绑定邮箱**
import base64
import hashlib
import os
import secrets
import time

_GROUP_OTP: dict = {}        # "uid:purpose" -> {"hash":..., "exp":..., "tries":0}
_GROUP_VERIFIED: dict = {}   # uid -> 验证通过到期时间戳
_OTP_TTL = 600
_VERIFIED_TTL = 900
_OTP_MAX_TRIES = 5


def _grp_secret() -> str:
    return os.getenv("DEMU_JWT_SECRET", "demu-recharge")


def _grp_otp_hash(uid: int, purpose: str, code: str) -> str:
    return hashlib.sha256(f"{purpose}|{uid}|{code}|{_grp_secret()}".encode()).hexdigest()


def _grp_require_user(db, uid: int) -> dict:
    meta = load_user_meta(db, [uid]).get(uid, {})
    if not meta.get("email"):
        raise HTTPException(status_code=404, detail="账户不存在")
    return meta


def _grp_mask_email(addr: str) -> str:
    addr = addr or ""
    at = addr.find("@")
    if at <= 0:
        return addr
    name = addr[:at]
    return (name[:2] + "***" + addr[at:]) if len(name) > 2 else (name[:1] + "***" + addr[at:])


def _grp_hash_password(password: str) -> str:
    """与 Cloudflare Worker 一致：pbkdf2$100000$<b64 salt>$<b64 digest>"""
    salt = secrets.token_bytes(16)
    dk = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt, 100000, dklen=32)
    b64 = lambda b: base64.b64encode(b).decode("ascii")
    return f"pbkdf2${100000}${b64(salt)}${b64(dk)}"


def _grp_require_verified(uid: int) -> None:
    exp = _GROUP_VERIFIED.get(uid) or 0
    if exp < time.time():
        raise HTTPException(status_code=403, detail="需要先完成邮箱验证码验证")


@router.post("/actions/send-otp")
def group_send_otp(payload: dict, request: Request, db: Session = Depends(get_db)):
    """给用户当前绑定邮箱发一枚 6 位验证码（高危操作前置）。"""
    _resolve_bot_token(request)
    uid = int(payload.get("user_id") or 0)
    purpose = str(payload.get("purpose") or "verify")[:32]
    meta = _grp_require_user(db, uid)
    to_addr = meta.get("email") or ""

    now = time.time()
    key = f"{uid}:{purpose}"
    prev = _GROUP_OTP.get(key)
    # 同一动作 10 分钟内最多 3 枚
    hits = [t for t in (prev or {}).get("sends", []) if now - t < 600]
    if len(hits) >= 3:
        raise HTTPException(status_code=429, detail="验证码发得太频繁，请 10 分钟后再试")

    code = f"{secrets.randbelow(1000000):06d}"
    hits.append(now)
    _GROUP_OTP[key] = {
        "hash": _grp_otp_hash(uid, purpose, code),
        "exp": now + _OTP_TTL,
        "tries": 0,
        "sends": hits,
    }

    from app.admin_otp import _send_mail
    label = {"password": "修改登录密码", "email": "修改绑定邮箱", "delete": "删除 Zepp 账号"}.get(purpose, "账号操作")
    _send_mail(to_addr, code, f"Demu {label}")
    return {"ok": True, "to": _grp_mask_email(to_addr), "expires_in": _OTP_TTL}


@router.post("/actions/verify-otp")
def group_verify_otp(payload: dict, request: Request, db: Session = Depends(get_db)):
    """校验验证码；通过后 15 分钟内该用户可以执行高危操作。"""
    _resolve_bot_token(request)
    uid = int(payload.get("user_id") or 0)
    purpose = str(payload.get("purpose") or "verify")[:32]
    code = str(payload.get("code") or "").strip()
    _grp_require_user(db, uid)

    key = f"{uid}:{purpose}"
    rec = _GROUP_OTP.get(key)
    if not rec or rec["exp"] < time.time():
        raise HTTPException(status_code=400, detail="验证码已过期，请重新获取")
    if rec["tries"] >= _OTP_MAX_TRIES:
        raise HTTPException(status_code=429, detail="验证失败次数过多，请重新获取验证码")
    rec["tries"] += 1

    if _grp_otp_hash(uid, purpose, code) != rec["hash"]:
        raise HTTPException(status_code=400, detail="验证码不正确")

    _GROUP_OTP.pop(key, None)
    _GROUP_VERIFIED[uid] = time.time() + _VERIFIED_TTL
    return {"ok": True, "valid_for": _VERIFIED_TTL}


@router.post("/actions/change-nickname")
def group_change_nickname(payload: dict, request: Request, db: Session = Depends(get_db)):
    from app import d1
    _resolve_bot_token(request)
    uid = int(payload.get("user_id") or 0)
    nickname = str(payload.get("nickname") or "").strip()
    if not (1 <= len(nickname) <= 32):
        raise HTTPException(status_code=400, detail="昵称需要 1~32 个字符")
    _grp_require_user(db, uid)
    if not d1.enabled():
        raise HTTPException(status_code=503, detail="账号服务未配置")
    rows = d1.query("UPDATE users SET nickname = ? WHERE id = ? RETURNING id, nickname", [nickname, uid])
    if not rows:
        raise HTTPException(status_code=404, detail="用户不存在")
    try:
        from demu_auth.models import User
        local = db.query(User).filter(User.id == uid).first()
        if local:
            local.nickname = nickname
            db.commit()
    except Exception:
        pass
    return {"ok": True, "nickname": rows[0].get("nickname")}


@router.post("/actions/change-email")
def group_change_email(payload: dict, request: Request, db: Session = Depends(get_db)):
    from app import d1
    _resolve_bot_token(request)
    uid = int(payload.get("user_id") or 0)
    email = str(payload.get("email") or "").strip().lower()
    if "@" not in email or len(email) > 190:
        raise HTTPException(status_code=400, detail="邮箱格式不正确")
    _grp_require_user(db, uid)
    _grp_require_verified(uid)
    if not d1.enabled():
        raise HTTPException(status_code=503, detail="账号服务未配置")
    taken = d1.query("SELECT id FROM users WHERE email = ? AND id <> ? LIMIT 1", [email, uid])
    if taken:
        raise HTTPException(status_code=409, detail="这个邮箱已经被其他账户占用")
    rows = d1.query("UPDATE users SET email = ? WHERE id = ? RETURNING id, email", [email, uid])
    if not rows:
        raise HTTPException(status_code=404, detail="用户不存在")
    return {"ok": True, "email": rows[0].get("email")}


@router.post("/actions/change-password")
def group_change_password(payload: dict, request: Request, db: Session = Depends(get_db)):
    from app import d1
    _resolve_bot_token(request)
    uid = int(payload.get("user_id") or 0)
    password = str(payload.get("password") or "")
    if len(password) < 6 or len(password) > 64:
        raise HTTPException(status_code=400, detail="密码需要 6~64 位")
    _grp_require_user(db, uid)
    _grp_require_verified(uid)
    if not d1.enabled():
        raise HTTPException(status_code=503, detail="账号服务未配置")
    rows = d1.query(
        "UPDATE users SET password_hash = ?, token_version = token_version + 1, "
        "status = CASE WHEN status = 'disabled' THEN status ELSE 'active' END "
        "WHERE id = ? RETURNING id, email",
        [_grp_hash_password(password), uid],
    )
    if not rows:
        raise HTTPException(status_code=404, detail="用户不存在")
    _GROUP_VERIFIED.pop(uid, None)  # 密码改完即失效，避免残留授权
    try:
        from app.routers.admin import admin_auth
        admin_auth.forget(uid)
    except Exception:
        pass
    return {"ok": True, "email": rows[0].get("email")}


@router.post("/actions/update-note")
def group_update_note(payload: dict, request: Request, db: Session = Depends(get_db)):
    from app.database import ZeppAccount
    _resolve_bot_token(request)
    uid = int(payload.get("user_id") or 0)
    account_id = int(payload.get("account_id") or 0)
    note = str(payload.get("note") or "").strip()[:64]
    acc = db.query(ZeppAccount).filter(ZeppAccount.id == account_id, ZeppAccount.user_id == uid).first()
    if not acc:
        raise HTTPException(status_code=404, detail="账号不存在或不属于该用户")
    acc.note = note or None
    db.commit()
    return {"ok": True, "account_id": account_id, "note": acc.note or ""}


@router.post("/actions/delete-account")
def group_delete_zepp_account(payload: dict, request: Request, db: Session = Depends(get_db)):
    from app.database import ZeppAccount
    _resolve_bot_token(request)
    uid = int(payload.get("user_id") or 0)
    account_id = int(payload.get("account_id") or 0)
    _grp_require_verified(uid)
    acc = db.query(ZeppAccount).filter(ZeppAccount.id == account_id, ZeppAccount.user_id == uid).first()
    if not acc:
        raise HTTPException(status_code=404, detail="账号不存在或不属于该用户")
    label = acc.note or f"#{account_id}"
    db.delete(acc)
    db.commit()
    return {"ok": True, "deleted": label}

@router.post("/actions/run-steps")
async def group_run_steps(payload: dict, request: Request, db: Session = Depends(get_db)):
    """机器人代用户刷步：与 App 内刷步同一套计费与落库逻辑。"""
    _resolve_bot_token(request)
    uid = int(payload.get("user_id") or 0)
    account_id = int(payload.get("account_id") or 0)
    mode = str(payload.get("mode") or "fixed")[:8]
    if mode not in ("fixed", "random"):
        mode = "fixed"
    _grp_require_user(db, uid)

    from app.billing import balance, release_request, reserve_request
    from app.config import MAX_STEPS, MIN_STEPS
    from app.database import StepLog
    from app.routers.accounts import _get_owned
    from app.routers.steps import _step_lock
    from app.security import decrypt_zepp_secret
    from app.zepp_client import submit_steps
    from demu_auth.security import mask_account
    import random

    account = _get_owned(db, uid, account_id)

    if mode == "random":
        steps = random.randint(account.random_min, account.random_max)
    else:
        raw = payload.get("steps")
        if raw is None:
            raise HTTPException(status_code=422, detail="固定步数模式下请提供步数")
        try:
            steps = int(raw)
        except (TypeError, ValueError):
            raise HTTPException(status_code=422, detail="步数必须是整数")
        if steps < MIN_STEPS or steps > MAX_STEPS:
            raise HTTPException(status_code=422, detail=f"步数需在 {MIN_STEPS} 到 {MAX_STEPS} 之间")

    label = mask_account(decrypt_zepp_secret(account.zepp_user))

    ok_bill, bill_msg, due = reserve_request(db, uid, account.id)
    if not ok_bill:
        raise HTTPException(status_code=402, detail=bill_msg)
    db.commit()

    zepp_user = decrypt_zepp_secret(account.zepp_user)
    zepp_password = decrypt_zepp_secret(account.zepp_password)

    async with _step_lock:
        try:
            msg, ok = await __import__("asyncio").to_thread(submit_steps, zepp_user, zepp_password, steps)
        except Exception as exc:
            msg, ok = f"刷步调用异常：{type(exc).__name__}", False

    if not ok:
        release_request(db, uid, account.id, due)

    db.add(StepLog(
        user_id=uid,
        account_id=account.id,
        account_label=label,
        account_name=(account.note or None),
        steps=steps,
        success=ok,
        source="robot",
        message=str(msg)[:500],
    ))
    db.commit()

    return {
        "ok": ok,
        "account_id": account.id,
        "account_label": label,
        "note": (account.note or ""),
        "steps": steps,
        "message": str(msg)[:300],
        "points_left": balance(db, uid),
    }

@router.post("/actions/quote-steps")
def group_quote_steps(payload: dict, request: Request, db: Session = Depends(get_db)):
    """刷步前报价：本次要不要扣积分、扣多少、今天还剩几次免费额度。"""
    _resolve_bot_token(request)
    uid = int(payload.get("user_id") or 0)
    account_id = int(payload.get("account_id") or 0)
    _grp_require_user(db, uid)

    from app.billing import FREE_REQUESTS, _usage, balance, request_due
    from app.routers.accounts import _get_owned
    from app.security import decrypt_zepp_secret
    from app.tzutil import today_cst_str
    from demu_auth.security import mask_account

    account = _get_owned(db, uid, account_id)
    u = _usage(db, account.id, today_cst_str())
    ok, msg, due = request_due(db, uid, account.id)
    used = int(getattr(u, "count", 0) or 0)

    return {
        "ok": ok,
        "detail": msg,
        "account_id": account.id,
        "note": account.note or "",
        "account_label": mask_account(decrypt_zepp_secret(account.zepp_user)),
        "due": due,
        "used_today": used,
        "free_left": max(0, FREE_REQUESTS - used),
        "free_total": FREE_REQUESTS,
        "points_left": balance(db, uid),
    }
