# -*- coding: utf-8 -*-
"""Demu 刷步 - 平台管理（管理员侧）

数据源：账号（用户/角色/状态）来自 Cloudflare D1（Demu 账户服务），
执行记录与积分来自后端本地 SQLite。

  GET  /api/admin/stats                         平台概览（用户数/执行数/积分）
  GET  /api/admin/users                         用户列表（分页 + 搜索）
  POST /api/admin/users/{user_id}/role          设置/取消管理员
  POST /api/admin/users/{user_id}/status        禁用/启用账号
  GET  /api/admin/records                       全局执行记录（分页）
"""
from datetime import datetime, timezone

from app.tzutil import day_start_utc

from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel
from sqlalchemy import func
from sqlalchemy.orm import Session

import base64
import hashlib
import secrets

from app import admin_auth, config, d1
from app.database import (
    AccountDailyUsage,
    AutomationRule,
    GroupInvite,
    PointAccount,
    PointLog,
    RechargeOrder,
    RedeemCode,
    ShortcutToken,
    StepLog,
    TrialGrant,
    ZeppAccount,
)
from app.deps import CurrentUser, get_current_user, get_db
from demu_auth.models import User
from app.timeutil import bj_iso

router = APIRouter(tags=["admin"])


class RulesIn(BaseModel):
    rules: str = ""
    afdian_url: str | None = None


@router.get("/api/admin/points/rules")
def get_point_rules(request: Request, db: Session = Depends(get_db)):
    _require_admin(request, db)
    from app.database import AppConfig
    from app.routers.points import DEFAULT_POINT_RULES

    from app.routers.points import DEFAULT_AFDIAN_URL

    row = db.get(AppConfig, "points_rules")
    value = (row.value or "").strip() if row else ""
    url_row = db.get(AppConfig, "afdian_url")
    url = (url_row.value or "").strip() if url_row else ""
    return {"rules": value or DEFAULT_POINT_RULES, "afdian_url": url or DEFAULT_AFDIAN_URL}



def _hash_password(password: str) -> str:
    """与 Cloudflare Worker 完全一致的格式：pbkdf2$100000$<b64 salt>$<b64 digest>"""
    salt = secrets.token_bytes(16)
    dk = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), salt, 100000, dklen=32)
    b64 = lambda b: base64.b64encode(b).decode("ascii")
    return f"pbkdf2${100000}${b64(salt)}${b64(dk)}"


def _token_of(request: Request) -> str:
    return request.headers.get("Authorization", "").removeprefix("Bearer ").strip()


def _require_admin(request, db: Session) -> CurrentUser:
    user = get_current_user(request)
    if not admin_auth.is_admin(_token_of(request), user.id, db):
        raise HTTPException(status_code=403, detail="需要管理员权限")
    return user


def _require_super(request, db: Session) -> CurrentUser:
    """只有超级管理员能任免管理员（普通管理员之间不能互相提权）"""
    user = get_current_user(request)
    if not admin_auth.is_super(_token_of(request), user.id, db):
        raise HTTPException(status_code=403, detail="只有超级管理员可以设置管理员")
    return user


def _admin_ref(admin) -> str:
    """管理员手动调整的流水备注：有昵称就写「管理员 昵称」，没有就写「管理员手动调整」。
    旧实现拼的是 `管理员调整（#5）`，在 App 里等于给用户看了一个内部编号。"""
    name = getattr(admin, "nickname", None) or getattr(admin, "username", None) or ""
    return f"管理员 {name}" if name else "管理员手动调整"


class RoleIn(BaseModel):
    # 兼容老客户端只传 is_admin；新客户端传 role（user / admin / super）
    is_admin: bool | None = None
    role: str | None = None
    # 降级自己时，若系统将没有任何超级管理员，需要二次确认（force=true）
    force: bool = False


class StatusIn(BaseModel):
    status: str  # active / disabled


def _dict_from_row(row: dict, points: int = 0, exec_count: int = 0) -> dict:
    return {
        "id": row.get("id"),
        "email": row.get("email"),
        "nickname": row.get("nickname"),
        "username": row.get("username"),
        "is_admin": bool(row.get("is_admin")),
        "role": row.get("role") or ("admin" if row.get("is_admin") else "user"),
        "status": row.get("status") or "active",
        "email_verified": bool(row.get("email_verified")),
        "created_at": row.get("created_at"),
        "points": points,
        "exec_count": exec_count,
    }


def _dict_from_user(u: User, points: int | None = None, exec_count: int = 0) -> dict:
    return {
        "id": u.id,
        "email": u.email,
        "nickname": u.nickname,
        "username": None,
        "is_admin": bool(u.is_admin),
        "role": "admin" if u.is_admin else "user",
        "status": u.status,
        "email_verified": bool(u.email_verified),
        "created_at": bj_iso(u.created_at),
        "points": points if points is not None else 0,
        "exec_count": exec_count,
    }


@router.get("/api/admin/stats")
def admin_stats(request: Request, db: Session = Depends(get_db)):
    _require_admin(request, db)
    total_users = admin_users_count = None
    if d1.enabled():
        try:
            total_users = int(d1.scalar("SELECT COUNT(*) FROM users", None, 0) or 0)
            admin_users_count = int(d1.scalar("SELECT COUNT(*) FROM users WHERE is_admin = 1", None, 0) or 0)
        except Exception:
            total_users = admin_users_count = None
    if total_users is None:
        total_users = db.query(func.count(User.id)).scalar() or 0
        admin_users_count = db.query(func.count(User.id)).filter(User.is_admin.is_(True)).scalar() or 0

    total_exec = db.query(func.count(StepLog.id)).scalar() or 0
    today_start = day_start_utc()
    today_exec = db.query(func.count(StepLog.id)).filter(StepLog.created_at >= today_start).scalar() or 0
    success_exec = db.query(func.count(StepLog.id)).filter(StepLog.success.is_(True)).scalar() or 0
    today_success = db.query(func.count(StepLog.id)).filter(
        StepLog.success.is_(True), StepLog.created_at >= today_start
    ).scalar() or 0
    total_points = db.query(func.coalesce(func.sum(PointAccount.points), 0)).scalar() or 0
    return {
        "total_users": total_users,
        "admin_users": admin_users_count,
        "total_exec": total_exec,
        "today_exec": today_exec,
        "success_exec": success_exec,
        "today_success": today_success,
        "total_points": total_points,
    }


def _merge_local_counts(db: Session, uids: list[int]) -> tuple[dict, dict]:
    if not uids:
        return {}, {}
    pts = {
        r.user_id: r.points
        for r in db.query(PointAccount.user_id, PointAccount.points)
        .filter(PointAccount.user_id.in_(uids))
        .all()
    }
    exe = {
        r.user_id: r.c
        for r in db.query(StepLog.user_id, func.count(StepLog.id).label("c"))
        .filter(StepLog.user_id.in_(uids))
        .group_by(StepLog.user_id)
        .all()
    }
    return pts, exe


from app.routers.user_meta import load_user_meta as _load_user_meta, search_user_ids as _search_user_ids  # noqa: E402


@router.get("/api/admin/users")
def admin_users(
    request: Request,
    q: str = "",
    status: str = "",
    page: int = 1,
    page_size: int = 20,
    db: Session = Depends(get_db),
):
    _require_admin(request, db)

    # 首选 D1（真实账号数据）
    if d1.enabled():
        try:
            rows, total = d1.users_page(q=q, status=status, page=page, page_size=page_size)
            uids = [int(r["id"]) for r in rows if r.get("id") is not None]
            pts, exe = _merge_local_counts(db, uids)
            return {
                "items": [
                    _dict_from_row(r, pts.get(int(r["id"]), 0), exe.get(int(r["id"]), 0))
                    for r in rows
                ],
                "total": total,
                "page": page,
                "page_size": page_size,
            }
        except Exception:
            pass  # D1 不可用：退回本地表

    query = db.query(User)
    if q:
        like = f"%{q.strip()}%"
        query = query.filter(User.email.like(like) | User.nickname.like(like))
    if status:
        query = query.filter(User.status == status)
    total = query.count()
    users = query.order_by(User.id.desc()).offset((page - 1) * page_size).limit(page_size).all()
    pts, exe = _merge_local_counts(db, [u.id for u in users])
    return {
        "items": [_dict_from_user(u, pts.get(u.id), exe.get(u.id, 0)) for u in users],
        "total": total,
        "page": page,
        "page_size": page_size,
    }


def _d1_update_user(user_id: int, field: str, value) -> dict | None:
    if not d1.enabled():
        raise HTTPException(status_code=503, detail="账号服务未配置，无法修改")
    rows = d1.query(f"UPDATE users SET {field} = ? WHERE id = ? RETURNING id, email, username, nickname, is_admin, status, email_verified, created_at", [value, user_id])
    admin_auth.forget(user_id)
    return rows[0] if rows else None


@router.post("/api/admin/users/{user_id}/role")
def admin_user_role(user_id: int, body: RoleIn, request: Request, db: Session = Depends(get_db)):
    admin = _require_super(request, db)
    role = (body.role or "").strip().lower()
    if not role:
        if body.is_admin is None:
            raise HTTPException(status_code=400, detail="请指定 role（user / admin / super）")
        role = "admin" if body.is_admin else "user"
    if role not in ("user", "admin", "super"):
        raise HTTPException(status_code=400, detail="角色仅支持 user / admin / super")

    # 自己改自己：允许降级（方便验证普通管理员视角），但不允许自我提权/重复设超管；
    # 如果降级后系统里一个 super 都不剩，要客户端二次确认（force=true），避免误锁死后台。
    if user_id == admin.id:
        if role == "super":
            raise HTTPException(status_code=400, detail="你已经是超级管理员")
        if role in ("admin", "user"):
            supers = d1.query("SELECT COUNT(*) AS n FROM users WHERE role = 'super' AND status != 'disabled'") or []
            n = int(supers[0].get("n", 0)) if supers else 0
            if n <= 1 and not body.force:
                raise HTTPException(status_code=409, detail={
                    "code": "last_super",
                    "message": "你是当前唯一的超级管理员，降级后将没有人能修改平台角色。确认要继续吗？",
                    "need_confirm": True,
                })
    try:
        rows = d1.query(
            "UPDATE users SET role = ?, is_admin = ? WHERE id = ? "
            "RETURNING id, email, username, nickname, is_admin, role, status, email_verified, created_at",
            [role, 1 if role in ("admin", "super") else 0, user_id],
        )
        admin_auth.forget(user_id)
        row = rows[0] if rows else None
    except HTTPException:
        raise
    except Exception as e:
        raise HTTPException(status_code=502, detail=f"账号服务写入失败：{e}")
    if not row:
        raise HTTPException(status_code=404, detail="用户不存在")
    return _dict_from_row(row)


@router.post("/api/admin/users/{user_id}/status")
def admin_user_status(user_id: int, body: StatusIn, request: Request, db: Session = Depends(get_db)):
    admin = _require_admin(request, db)
    if user_id == admin.id:
        raise HTTPException(status_code=400, detail="不能禁用自己")
    if body.status not in ("active", "disabled"):
        raise HTTPException(status_code=400, detail="状态仅支持 active/disabled")
    try:
        row = _d1_update_user(user_id, "status", body.status)
    except HTTPException:
        raise
    except Exception as e:
        raise HTTPException(status_code=502, detail=f"账号服务写入失败：{e}")
    if not row:
        raise HTTPException(status_code=404, detail="用户不存在")
    return _dict_from_row(row)


# ---------- 管理员身份 / 用户档案 ----------

@router.get("/api/admin/whoami")
def admin_whoami(request: Request, db: Session = Depends(get_db)):
    """当前调用者是谁、什么角色（客户端据此决定是否显示「设置管理员」）"""
    user = _require_admin(request, db)
    return {"id": user.id, "role": admin_auth.role_of(_token_of(request), user.id, db)}


def _mask_email_key(key: str) -> str:
    """试用台账里的邮箱键 → 脱敏展示：ab***@qq.com"""
    k = (key or "").strip()
    if "@" not in k:
        return _mask(k, 2, 2)
    local, domain = k.split("@", 1)
    if len(local) <= 2:
        masked = local[:1] + "***"
    else:
        masked = local[:2] + "***"
    return f"{masked}@{domain}"


def _mask(text: str, head: int = 2, tail: int = 2) -> str:
    s = str(text or "")
    if len(s) <= head + tail:
        return s[:1] + "***" if s else ""
    return f"{s[:head]}***{s[-tail:]}"


def _bj(dt) -> str:
    return bj_iso(dt) if dt else ""


@router.get("/api/admin/users/{user_id}/overview")
def admin_user_overview(user_id: int, request: Request, db: Session = Depends(get_db)):
    """一个用户的全部档案：身份、积分、绑定账号、当日用量、自动化、执行记录、
    积分流水、充值订单、风控试用记录、快捷指令令牌。"""
    _require_admin(request, db)

    # 1) 身份：优先 D1
    user_row: dict | None = None
    d1_note = ""
    if d1.enabled():
        try:
            rows = d1.query(
                "SELECT id, email, username, nickname, is_admin, role, status, "
                "email_verified, created_at, (avatar IS NOT NULL AND avatar != '') AS has_avatar "
                "FROM users WHERE id = ?", [user_id])
            user_row = rows[0] if rows else None
        except Exception as exc:
            d1_note = f"D1 读取失败：{exc}"
    if user_row is None:
        u = db.query(User).filter(User.id == user_id).first()
        if u is None:
            raise HTTPException(status_code=404, detail="用户不存在")
        user_row = {
            "id": u.id, "email": u.email, "username": None, "nickname": u.nickname,
            "is_admin": bool(u.is_admin), "role": "admin" if u.is_admin else "user",
            "status": u.status, "email_verified": bool(u.email_verified),
            "created_at": bj_iso(u.created_at), "has_avatar": False,
        }

    # 2) 积分
    pa = db.query(PointAccount).filter(PointAccount.user_id == user_id).first()
    points = {
        "balance": pa.points if pa else 0,
        "total_recharged": pa.total_recharged if pa else 0,
        "trial_granted": bool(pa.trial_granted) if pa else False,
        "updated_at": _bj(pa.created_at) if pa else "",
    }

    # 3) 风控 / 试用台账
    tg = db.query(TrialGrant).filter(TrialGrant.user_id == user_id).first()
    trial = None
    if tg:
        trial = {
            "score": tg.score, "tier": tg.tier, "reasons": tg.reasons or "",
            "email": _mask_email_key(tg.email_key),
            "device": (tg.device_id or "")[:8],
            "ip": tg.ip_share or "",
            "zepp_fp": (tg.zepp_fp or "")[:8],
            "deferred_points": tg.deferred_points,
            "deferred_granted": bool(tg.deferred_granted),
            "created_at": _bj(tg.created_at),
        }

    # 4) 绑定的 Zepp 账号 + 当日用量 + 累计
    today = datetime.now().astimezone().strftime("%Y-%m-%d")  # 容器 TZ=Asia/Shanghai
    accounts = []
    for a in (db.query(ZeppAccount).filter(ZeppAccount.user_id == user_id)
              .order_by(ZeppAccount.id.asc()).all()):
        try:
            from app.security import decrypt_zepp_secret
            plain = decrypt_zepp_secret(a.zepp_user)
        except Exception:
            plain = "?"
        use = (db.query(AccountDailyUsage)
               .filter(AccountDailyUsage.account_id == a.id,
                       AccountDailyUsage.date == today).first())
        total = (db.query(func.count(StepLog.id))
                 .filter(StepLog.account_id == a.id, StepLog.success.is_(True)).scalar() or 0)
        accounts.append({
            "id": a.id, "note": a.note or "", "zepp": _mask(plain, 2, 2),
            "fp": (a.zepp_fp or "")[:8],
            "rand": f"{a.random_min}~{a.random_max}尺",
            "paid_days": a.paid_days,
            "created_at": _bj(a.created_at),
            "today_count": use.count if use else 0,
            "today_charged": bool(use.daily_charged) if use else False,
            "total_success": int(total),
        })

    # 5) 自动化规则
    rules = []
    for r in (db.query(AutomationRule).filter(AutomationRule.user_id == user_id)
              .order_by(AutomationRule.id.desc()).all()):
        rules.append({
            "id": r.id, "name": r.name or f"规则{r.id}", "enabled": bool(r.enabled),
            "at": f"{r.hour:02d}:{r.minute:02d}", "frequency": r.frequency,
            "accounts": r.account_ids or "全部",
            "steps": r.step_mode, "last_run": r.last_run_key or "",
        })

    # 6) 执行记录
    logs = []
    for l in (db.query(StepLog).filter(StepLog.user_id == user_id)
              .order_by(StepLog.id.desc()).limit(15).all()):
        logs.append({
            "id": l.id, "at": _bj(l.created_at),
            "account": l.account_name or l.account_label or "-",
            "steps": l.steps, "ok": bool(l.success), "source": l.source,
            "msg": (l.message or "")[:60],
        })

    # 7) 积分流水 / 充值订单
    plogs = [{
        "delta": p.delta, "reason": p.reason, "ref": (p.ref or "")[:40],
        "at": _bj(p.created_at),
    } for p in (db.query(PointLog).filter(PointLog.user_id == user_id)
                .order_by(PointLog.id.desc()).limit(20).all())]
    orders = [{
        "order_no": o.order_no, "amount": o.amount_cny, "points": o.points,
        "status": o.status, "platform": o.platform, "at": _bj(o.created_at),
    } for o in (db.query(RechargeOrder).filter(RechargeOrder.user_id == user_id)
                .order_by(RechargeOrder.id.desc()).limit(10).all())]

    # 8) 快捷指令令牌
    tokens = [{
        "label": t.label or "(未命名)", "revoked": bool(t.revoked),
        "created": _bj(t.created_at), "last_used": _bj(t.last_used_at),
    } for t in (db.query(ShortcutToken).filter(ShortcutToken.user_id == user_id)
                .order_by(ShortcutToken.id.desc()).limit(10).all())]

    # 9) 交流群口令与入群状态（后台惰性生成口令，便于管理员查看与标记）
    from app.routers.group import _generate_code
    invite = db.query(GroupInvite).filter(GroupInvite.user_id == user_id).first()
    if invite is None:
        invite = GroupInvite(user_id=user_id, join_code=_generate_code(db))
        db.add(invite)
        db.commit()
        db.refresh(invite)
    group = {
        "group_no": config.GROUP_CHAT_NO,
        "join_code": invite.join_code,
        "group_status": invite.group_status,
        "joined_at": _bj(invite.joined_at) if invite.joined_at else "",
        "joined_by": invite.joined_by,
    }

    return {
        "user": {
            "id": user_row.get("id"), "email": user_row.get("email"),
            "username": user_row.get("username"), "nickname": user_row.get("nickname"),
            "role": user_row.get("role") or ("admin" if user_row.get("is_admin") else "user"),
            "is_admin": bool(user_row.get("is_admin")),
            "status": user_row.get("status") or "active",
            "email_verified": bool(user_row.get("email_verified")),
            "created_at": user_row.get("created_at"),
        },
        "points": points,
        "trial": trial,
        "accounts": accounts,
        "rules": rules,
        "steps": logs,
        "point_logs": plogs,
        "orders": orders,
        "tokens": tokens,
        "group": group,
        "d1_note": d1_note,
    }


class GroupStatusIn(BaseModel):
    group_status: str  # pending / joined / rejected


@router.post("/api/admin/users/{user_id}/group")
def admin_user_group(user_id: int, body: GroupStatusIn, request: Request, db: Session = Depends(get_db)):
    """管理员标记某用户的交流群入群状态：pending 待审批 / joined 已入群 / rejected 已拒绝。"""
    admin = _require_admin(request, db)
    if body.group_status not in ("pending", "joined", "rejected"):
        raise HTTPException(status_code=400, detail="入群状态不合法")
    from app.routers.group import _generate_code
    invite = db.query(GroupInvite).filter(GroupInvite.user_id == user_id).first()
    if invite is None:
        invite = GroupInvite(user_id=user_id, join_code=_generate_code(db))
        db.add(invite)
    invite.group_status = body.group_status
    invite.joined_at = datetime.now() if body.group_status == "joined" else None
    invite.joined_by = admin.id if body.group_status == "joined" else None
    db.commit()
    return {"ok": True, "group_status": invite.group_status}


@router.post("/api/admin/users/{user_id}/reset-trial")
def admin_reset_trial(user_id: int, request: Request, db: Session = Depends(get_db)):
    """重置某账户的试用标记（客服处理误判用）：清 trial_granted 与试用台账"""
    admin = _require_admin(request, db)
    pa = db.query(PointAccount).filter(PointAccount.user_id == user_id).first()
    if pa:
        pa.trial_granted = False
    db.query(TrialGrant).filter(TrialGrant.user_id == user_id).delete()
    db.commit()
    admin_auth.forget(user_id)
    return {"ok": True, "message": "已重置试用标记，下次进入积分中心会重新判定"}


@router.get("/api/admin/records")
def admin_records(
    request: Request,
    page: int = 1,
    page_size: int = 30,
    q: str = "",
    user_id: int | None = None,
    success: str = "",
    source: str = "",
    db: Session = Depends(get_db),
):
    _require_admin(request, db)
    query = db.query(StepLog).order_by(StepLog.id.desc())

    if user_id:
        query = query.filter(StepLog.user_id == user_id)
    if success in ("true", "false"):
        query = query.filter(StepLog.success.is_(success == "true"))
    if source:
        query = query.filter(StepLog.source == source)
    hit_ids = _search_user_ids(db, q)
    if hit_ids is not None:
        if not hit_ids:
            return {"items": [], "total": 0, "page": page, "page_size": page_size}
        query = query.filter(StepLog.user_id.in_(hit_ids))

    total = query.count()
    logs = query.offset((page - 1) * page_size).limit(page_size).all()
    meta = _load_user_meta(db, [l.user_id for l in logs])

    return {
        "items": [
            {
                "id": l.id,
                "user_id": l.user_id,
                "email": meta.get(l.user_id, {}).get("email", ""),
                "username": meta.get(l.user_id, {}).get("username"),
                "nickname": meta.get(l.user_id, {}).get("nickname"),
                "account_label": l.account_label,
                "account_name": l.account_name,
                "steps": l.steps,
                "success": l.success,
                "source": l.source,
                "rule_name": l.rule_name,
                "message": l.message,
                "created_at": bj_iso(l.created_at),
            }
            for l in logs
        ],
        "total": total,
        "page": page,
        "page_size": page_size,
    }


class EmailIn(BaseModel):
    email: str


class PasswordIn(BaseModel):
    password: str


class PointsAdjustIn(BaseModel):
    delta: int
    note: str = ""


@router.post("/api/admin/users/{user_id}/email")
def admin_user_email(user_id: int, body: EmailIn, request: Request, db: Session = Depends(get_db)):
    """管理员换绑邮箱：只改 D1 里的真实邮箱，并把新邮箱标记为未验证。"""
    _require_admin(request, db)
    email = body.email.strip().lower()
    if "@" not in email or "." not in email.split("@")[-1] or len(email) < 6:
        raise HTTPException(status_code=400, detail="邮箱格式不正确")
    if not d1.enabled():
        raise HTTPException(status_code=503, detail="账号服务未配置，无法修改")
    dup = d1.query("SELECT id FROM users WHERE email = ? AND id != ?", [email, user_id])
    if dup:
        raise HTTPException(status_code=409, detail="该邮箱已被其他账户占用")
    rows = d1.query(
        "UPDATE users SET email = ?, email_verified = 0, email_changed_at = CURRENT_TIMESTAMP "
        "WHERE id = ? RETURNING id, email, username, nickname, is_admin, status, email_verified, created_at",
        [email, user_id],
    )
    if not rows:
        raise HTTPException(status_code=404, detail="用户不存在")
    admin_auth.forget(user_id)
    return rows[0]


@router.post("/api/admin/users/{user_id}/password")
def admin_user_password(user_id: int, body: PasswordIn, request: Request, db: Session = Depends(get_db)):
    """管理员重置密码：哈希格式与 Demu 账号 Worker 一致，用户可直接用新密码登录。"""
    _require_admin(request, db)
    pwd = body.password
    if len(pwd) < 6:
        raise HTTPException(status_code=400, detail="新密码至少 6 位")
    if not d1.enabled():
        raise HTTPException(status_code=503, detail="账号服务未配置，无法修改")
    rows = d1.query(
        "UPDATE users SET password_hash = ?, token_version = token_version + 1, "
        "status = CASE WHEN status = 'disabled' THEN status ELSE 'active' END "
        "WHERE id = ? RETURNING id, email",
        [_hash_password(pwd), user_id],
    )
    if not rows:
        raise HTTPException(status_code=404, detail="用户不存在")
    admin_auth.forget(user_id)
    return {"ok": True, "email": rows[0].get("email", "")}


@router.get("/api/admin/users/{user_id}/points")
def admin_user_points(user_id: int, request: Request, db: Session = Depends(get_db)):
    """单个用户的积分总览：余额 + 流水 + 兑换码 + 充值订单。"""
    _require_admin(request, db)
    acct = db.query(PointAccount).filter(PointAccount.user_id == user_id).first()
    logs = (
        db.query(PointLog)
        .filter(PointLog.user_id == user_id)
        .order_by(PointLog.id.desc())
        .limit(30)
        .all()
    )
    codes = (
        db.query(RedeemCode)
        .filter(RedeemCode.used_by == user_id)
        .order_by(RedeemCode.id.desc())
        .limit(20)
        .all()
    )
    orders = (
        db.query(RechargeOrder)
        .filter(RechargeOrder.user_id == user_id)
        .order_by(RechargeOrder.id.desc())
        .limit(20)
        .all()
    )
    return {
        "points": acct.points if acct else 0,
        "total_recharged": acct.total_recharged if acct else 0,
        "logs": [
            {
                "id": l.id,
                "delta": l.delta,
                "reason": l.reason,
                "ref": l.ref,
                "created_at": l.created_at.strftime("%m-%d %H:%M") if l.created_at else "",
            }
            for l in logs
        ],
        "codes": [
            {
                "code": c.code,
                "points": c.points,
                "note": c.note,
                "used_at": c.used_at.strftime("%m-%d %H:%M") if c.used_at else "",
            }
            for c in codes
        ],
        "orders": [
            {
                "order_no": o.order_no,
                "points": o.points,
                "status": o.status,
                "amount_cny": o.amount_cny,
                "created_at": o.created_at.strftime("%m-%d %H:%M") if o.created_at else "",
            }
            for o in orders
        ],
    }


@router.post("/api/admin/users/{user_id}/points")
def admin_adjust_points(user_id: int, body: PointsAdjustIn, request: Request, db: Session = Depends(get_db)):
    """管理员充值 / 撤销积分：正数入账，负数扣减，落一条 admin 流水。"""
    admin = _require_admin(request, db)
    if body.delta == 0:
        raise HTTPException(status_code=400, detail="调整数值不能为 0")
    acct = db.query(PointAccount).filter(PointAccount.user_id == user_id).first()
    if acct is None:
        acct = PointAccount(user_id=user_id, points=0, total_recharged=0)
        db.add(acct)
        db.flush()
    new_balance = acct.points + body.delta
    if new_balance < 0:
        raise HTTPException(status_code=400, detail=f"余额不足，当前只有 {acct.points} 积分")
    acct.points = new_balance
    if body.delta > 0:
        acct.total_recharged = acct.total_recharged + body.delta
    acct.updated_at = datetime.utcnow()
    db.add(
        PointLog(
            user_id=user_id,
            delta=body.delta,
            reason="admin",
            # 备注优先；没有备注就写「管理员手动调整」，不再暴露内部编号
            ref=(body.note.strip() or _admin_ref(admin)),
        )
    )
    db.commit()
    return {"points": new_balance, "delta": body.delta}


@router.post("/api/admin/points/rules")
def set_point_rules(body: RulesIn, request: Request, db: Session = Depends(get_db)):
    """保存积分规则文案（空字符串 = 恢复默认）"""
    _require_admin(request, db)
    from app.database import AppConfig

    text = (body.rules or "").strip()
    row = db.get(AppConfig, "points_rules")
    if row is None:
        row = AppConfig(key="points_rules", value=text)
        db.add(row)
    else:
        row.value = text
        row.updated_at = datetime.utcnow()
    if body.afdian_url is not None:
        url = body.afdian_url.strip()
        urow = db.get(AppConfig, "afdian_url")
        if urow is None:
            db.add(AppConfig(key="afdian_url", value=url))
        else:
            urow.value = url
            urow.updated_at = datetime.utcnow()
    db.commit()
    return {"ok": True, "rules": text}
