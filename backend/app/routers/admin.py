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

from app import admin_auth, d1
from app.database import PointAccount, StepLog
from app.deps import CurrentUser, get_current_user, get_db
from demu_auth.models import User

router = APIRouter(tags=["admin"])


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
