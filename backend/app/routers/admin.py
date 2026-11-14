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
from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel
from sqlalchemy import func
from sqlalchemy.orm import Session

import base64
import hashlib
import secrets

from app import admin_auth, d1
from app.database import PointAccount, PointLog, RechargeOrder, RedeemCode, StepLog
from app.deps import CurrentUser, get_current_user, get_db
from demu_auth.models import User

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


class RoleIn(BaseModel):
    is_admin: bool


class StatusIn(BaseModel):
    status: str  # active / disabled


def _dict_from_row(row: dict, points: int = 0, exec_count: int = 0) -> dict:
    return {
        "id": row.get("id"),
        "email": row.get("email"),
        "nickname": row.get("nickname"),
        "username": row.get("username"),
        "is_admin": bool(row.get("is_admin")),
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
        "status": u.status,
        "email_verified": bool(u.email_verified),
        "created_at": u.created_at.isoformat() if u.created_at else None,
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
    today_start = datetime.now().replace(hour=0, minute=0, second=0, microsecond=0)
    today_exec = db.query(func.count(StepLog.id)).filter(StepLog.created_at >= today_start).scalar() or 0
    success_exec = db.query(func.count(StepLog.id)).filter(StepLog.success.is_(True)).scalar() or 0
    total_points = db.query(func.coalesce(func.sum(PointAccount.points), 0)).scalar() or 0
    return {
        "total_users": total_users,
        "admin_users": admin_users_count,
        "total_exec": total_exec,
        "today_exec": today_exec,
        "success_exec": success_exec,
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
    admin = _require_admin(request, db)
    if user_id == admin.id:
        raise HTTPException(status_code=400, detail="不能修改自己的管理员身份")
    try:
        row = _d1_update_user(user_id, "is_admin", 1 if body.is_admin else 0)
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


@router.get("/api/admin/records")
def admin_records(
    request: Request,
    page: int = 1,
    page_size: int = 30,
    db: Session = Depends(get_db),
):
    _require_admin(request, db)
    query = db.query(StepLog).order_by(StepLog.id.desc())
    total = query.count()
    logs = query.offset((page - 1) * page_size).limit(page_size).all()
    uids = {l.user_id for l in logs}

    emails = {
        r.id: r.email
        for r in db.query(User.id, User.email).filter(User.id.in_(uids)).all()
    } if uids else {}

    # 本地没有的账号（D1 才是真相）：批量补邮箱/昵称
    if uids and d1.enabled():
        missing = [uid for uid in uids if not emails.get(uid)]
        if missing:
            try:
                rows = d1.query(
                    "SELECT id, email FROM users WHERE id IN (" + ",".join("?" * len(missing)) + ")",
                    missing,
                )
                for r in rows:
                    emails[int(r["id"])] = r.get("email") or ""
            except Exception:
                pass

    return {
        "items": [
            {
                "id": l.id,
                "user_id": l.user_id,
                "email": emails.get(l.user_id, ""),
                "account_label": l.account_label,
                "steps": l.steps,
                "success": l.success,
                "source": l.source,
                "rule_name": l.rule_name,
                "message": l.message,
                "created_at": l.created_at.isoformat() if l.created_at else None,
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
            ref=(body.note.strip() or f"管理员调整（#{admin.id}）"),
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
